// Adapted from opencode-mobile's SessionMonitorService (MIT), see THIRD_PARTY_NOTICES.md.
package dev.pohunek.companion.monitoring

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import dev.pohunek.companion.config.ConfigState
import dev.pohunek.companion.config.RuntimeConfig
import dev.pohunek.companion.core.data.live.HostRegistry
import dev.pohunek.companion.core.data.live.MonitoringSummary
import dev.pohunek.companion.core.data.live.graceRemaining
import dev.pohunek.companion.core.data.live.monitoringSummary
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.warn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/**
 * Keeps the process in the foreground while background monitoring is on, so the application-scoped live loops keep their connections
 * open with the app not visible. The loops themselves are run by `LiveLoops` from the same switch, not here: this service is the
 * reason the process is not stopped. It is START_STICKY, so the system starts it again after it had to stop the process.
 */
class SessionMonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifier by lazy { MonitoringNotifier(this) }
    private val koin by lazy { KoinPlatform.getKoin() }
    private val runtime by lazy { koin.get<RuntimeConfig>() }
    private val needsYou by lazy { koin.get<NeedsYouMonitor>() }
    private val needsYouNotifier by lazy { koin.get<NeedsYouNotifier>() }
    private val lostHost by lazy { koin.get<LostHostMonitor>() }
    private val lostHostNotifier by lazy { koin.get<LostHostNotifier>() }
    private var watched: Job? = null
    private var needsYouStarted: Job? = null
    private var lostHostStarted: Job? = null

    /** True while [onTimeout] stops the service: that stop keeps the needs-you notifications, marked as possibly out of date. */
    private var timedOut = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A sticky start of a process whose settings cannot be read: the loops wait for an accepted configuration, so the service holds
        // nothing in the foreground until the owner discarded the overrides and the controller starts it again.
        if (koin.get<RuntimeConfig>().state.value !is ConfigState.Valid) {
            stopSelf()
            return START_NOT_STICKY
        }
        notifier.createChannel()
        needsYouNotifier.createChannels()
        lostHostNotifier.createChannel()
        val registry = koin.get<HostRegistry>()
        // The waiting count is part of the title from the first frame, so a restart does not show a title without it.
        val summary = registry.state.value.values.monitoringSummary(runtime.current().display.unreachableGrace)
            .copy(waiting = needsYou.waiting.value)
        try {
            ServiceCompat.startForeground(
                this,
                MonitoringNotifier.NOTIFICATION_ID,
                notifier.notification(summary),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } catch (refused: ForegroundServiceStartNotAllowedException) {
            Log.w(TAG, "the system refused the monitoring service: ${refused.message}")
            KoinPlatform.getKoin().get<MonitoringServiceController>().refused("not_allowed")
            stopSelf()
            return START_NOT_STICKY
        }
        watch(registry)
        if (needsYouStarted == null) needsYouStarted = scope.launch { needsYou.run() }
        if (lostHostStarted == null) lostHostStarted = scope.launch { lostHost.run() }
        // The service runs, so the system did not pause monitoring: clear what a sticky start of an older process left behind.
        koin.get<MonitoringRun>().resume()
        notifier.clearPaused()
        return START_STICKY
    }

    /**
     * Android ends a `dataSync` foreground service at its daily time limit (Android 15) and gives it a few seconds to stop itself;
     * without this the process is killed with a `RemoteServiceException` and the app looks crashed. The pause is recorded and the owner
     * told before the stop, and the live loops stop with it, closing the connections cleanly.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.i(TAG, "the system ended background monitoring at its daily time limit (type $fgsType)")
        try {
            // Posted once per pause, so a sticky start that reaches the limit again only alerts when it really paused again.
            if (koin.get<MonitoringRun>().pause(MonitoringPauseReason.DAILY_LIMIT)) notifier.showPaused()
            koin.get<AppLog>().warn("monitoring.paused", listOf(LogField.errorCode("daily_limit")))
            // What the owner was told still stands, but nothing watches the waits until the app opens again.
            needsYouNotifier.markStale()
        } finally {
            // Android kills the process with a `RemoteServiceException` when the service outlives the seconds it allows, so the stop
            // must happen even when telling the owner failed.
            timedOut = true
            stopSelf(startId)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        // A notification for a wait would lie once nothing watches it; the next start reconciles what it finds. The system's pause keeps
        // them, marked as possibly out of date, because the app may not be opened again for hours.
        if (!timedOut) needsYouNotifier.clear()
        // Nothing watches the hosts once monitoring stops, so a notification about one would lie. The system's pause clears them too: a host
        // can recover unobserved while the service waits for the next day, and the next start posts what still holds.
        lostHostNotifier.clear()
        super.onDestroy()
    }

    /**
     * Follows the registry and the waiting sessions, so the notification counts the reachable hosts and the sessions that need the
     * owner. Only a changed summary is posted again.
     */
    private fun watch(registry: HostRegistry) {
        if (watched != null) return
        watched = scope.launch {
            combine(reachable(registry), needsYou.waiting) { summary, waiting -> summary.copy(waiting = waiting) }
                .distinctUntilChanged().collect { notifier.show(it) }
        }
    }

    /**
     * The registry's summary, emitted again when a host's grace period ends, since nothing else changes at that moment: the host keeps
     * its unreachable state and only the notification text has to follow. The remaining grace is read before the summary is taken, so a
     * host whose grace ends in between is already counted as unreachable and the loop cannot end on a summary that still counts it.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun reachable(registry: HostRegistry): Flow<MonitoringSummary> =
        combine(registry.state, runtime.configs.map { it.display.unreachableGrace }.distinctUntilChanged(), ::Pair)
            .flatMapLatest { (feeds, grace) ->
                flow {
                    while (true) {
                        val nextExpiry = feeds.values.mapNotNull { it.graceRemaining(grace) }.minOrNull()
                        emit(feeds.values.monitoringSummary(grace))
                        if (nextExpiry == null) break
                        delay(nextExpiry)
                    }
                }
            }

    companion object {
        private const val TAG = "Pohunek"
    }
}
