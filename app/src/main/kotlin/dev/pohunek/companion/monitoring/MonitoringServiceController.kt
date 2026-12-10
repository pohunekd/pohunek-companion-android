// Adapted from opencode-mobile's SessionMonitor (MIT), see THIRD_PARTY_NOTICES.md.
package dev.pohunek.companion.monitoring

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import dev.pohunek.companion.config.ConfigState
import dev.pohunek.companion.config.RuntimeConfig
import dev.pohunek.companion.core.data.settings.MonitoringStoreException
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.warn
import dev.pohunek.companion.demo.DemoMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Starts and stops [SessionMonitorService] with the switch: the service runs from the first moment the app is visible with the switch
 * on (a process start, or the switch turning on), and is never stopped because the app went hidden. It stops the moment the switch
 * turns off, the demo starts or the configuration stops being accepted. A start is only made while the app is visible, so no
 * background-start exemption is needed.
 *
 * Android ends a `dataSync` foreground service at its daily time limit and refills the limit when the app comes to the foreground, so a
 * pause the service recorded ends as soon as the app is visible again: the pause is cleared and the service started, which is what
 * opening the app after the limit did.
 *
 * A refused start turns the switch off, so every screen shows monitoring as not running: it is logged, never thrown. A missing
 * notification permission does not stop the service: the platform only hides its notifications, and Settings says they are off.
 */
class MonitoringServiceController(
    private val context: Context,
    private val monitoring: MonitoringSetting,
    private val run: MonitoringRun,
    private val demo: DemoMode,
    private val runtime: RuntimeConfig,
    private val lifecycle: Lifecycle,
    private val log: AppLog,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var started = false

    /** Starts following the switch, the demo, the app's visibility and the system's pause. Calling it again does nothing. */
    fun start() {
        if (started) return
        started = true
        val visible = lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }
        val accepted = runtime.state.map { it is ConfigState.Valid }
        scope.launch {
            combine(monitoring.on, demo.active, visible, accepted, run.paused) { on, inDemo, appVisible, configAccepted, paused ->
                Start(wanted = on && !inDemo && configAccepted, appVisible = appVisible, paused = paused != null)
            }.collect { (want, appVisible, paused) ->
                when {
                    // Visible again: the system refilled the limit, so the pause is over and the service may start again.
                    paused -> if (appVisible) run.resume() else stopService()
                    !want -> stopService()
                    appVisible -> startService()
                }
            }
        }
    }

    /** Records a start the system refused, [reason] naming it, and turns the switch off; the switch then stops the service. */
    fun refused(reason: String) {
        log.warn("monitoring.start_refused", listOf(LogField.errorCode(reason)))
        scope.launch {
            try {
                monitoring.set(false)
            } catch (failure: MonitoringStoreException) {
                Log.w(TAG, "cannot store the monitoring switch: ${failure.message}")
            }
        }
    }

    private fun startService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, SessionMonitorService::class.java))
        } catch (denied: ForegroundServiceStartNotAllowedException) {
            Log.w(TAG, "the system refused the monitoring service: ${denied.message}")
            refused("not_allowed")
        }
    }

    private fun stopService() {
        context.stopService(Intent(context, SessionMonitorService::class.java))
    }

    /** Whether the service should run at all, whether the app is visible enough for its start to be allowed, and whether the system paused it. */
    private data class Start(val wanted: Boolean, val appVisible: Boolean, val paused: Boolean)

    companion object {
        private const val TAG = "Pohunek"
    }
}
