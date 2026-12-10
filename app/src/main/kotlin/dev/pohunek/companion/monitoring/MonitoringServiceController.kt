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
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.warn
import dev.pohunek.companion.demo.DemoMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
 * A start the system refuses records a pause and keeps the switch on, because the switch is the owner's intent; Settings then shows
 * monitoring as paused by the system with the reason. The refusal is only retried once the app was hidden and visible again, so a start
 * the system refuses right away cannot loop. The refusal is logged, never thrown. A missing notification permission does not stop the
 * service: the platform only hides its notifications, and Settings says they are off.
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
    private val notifier by lazy { MonitoringNotifier(context) }

    private var started = false

    /** Starts following the switch, the demo, the app's visibility and the system's pause. Calling it again does nothing. */
    fun start() {
        if (started) return
        started = true
        val visible = lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }
        val accepted = runtime.state.map { it is ConfigState.Valid }
        scope.launch {
            combine(monitoring.on, demo.active, visible, accepted) { on, inDemo, appVisible, configAccepted ->
                Start(wanted = on && !inDemo && configAccepted, appVisible = appVisible)
            }.distinctUntilChanged().collect { (want, appVisible) ->
                when {
                    // Nothing wants monitoring: the switch is off, the demo runs or no configuration is accepted. A pause the system
                    // recorded would only leave a line in Settings nothing acts on, so it goes with the notification.
                    !want -> {
                        run.resume()
                        notifier.clearPaused()
                        stopService()
                    }
                    // Visible: the system refilled the limit, so the pause is over and the service starts again. A start the system
                    // refuses records the pause in refused(), and the unchanged inputs keep it from being retried until the app is
                    // hidden and visible again.
                    appVisible -> {
                        run.resume()
                        notifier.clearPaused()
                        startService()
                    }
                    // Monitoring stays on with the app hidden: the running service keeps the live loops alive.
                    else -> Unit
                }
            }
        }
    }

    /** Records a start the system refused, [reason] naming it, as a pause: the switch stays on and Settings says the system paused it. */
    fun refused(reason: String) {
        log.warn("monitoring.start_refused", listOf(LogField.errorCode(reason)))
        run.pause(MonitoringPauseReason.START_REFUSED)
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

    /** Whether the service should run at all, and whether the app is visible enough for its start to be allowed. */
    private data class Start(val wanted: Boolean, val appVisible: Boolean)

    companion object {
        private const val TAG = "Pohunek"
    }
}
