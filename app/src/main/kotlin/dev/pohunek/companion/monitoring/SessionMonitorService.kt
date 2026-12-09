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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
    private val needsYou by lazy { koin.get<NeedsYouMonitor>() }
    private val needsYouNotifier by lazy { koin.get<NeedsYouNotifier>() }
    private var watched: Job? = null
    private var needsYouStarted: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A sticky start of a process whose settings cannot be read: the loops wait for an accepted configuration, so the service holds
        // nothing in the foreground until the owner discarded the overrides and the controller starts it again.
        if (koin.get<RuntimeConfig>().state.value !is ConfigState.Valid) {
            stopSelf()
            return START_NOT_STICKY
        }
        notifier.createChannel()
        needsYouNotifier.createChannel()
        val registry = koin.get<HostRegistry>()
        // The waiting count is part of the title from the first frame, so a restart does not show a title without it.
        val summary = registry.state.value.values.monitoringSummary().copy(waiting = needsYou.waiting.value)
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
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        // A notification for a wait would lie once nothing watches it; the next start reconciles what it finds.
        needsYouNotifier.clear()
        super.onDestroy()
    }

    /**
     * Follows the registry and the waiting sessions, so the notification counts the reachable hosts and the sessions that need the
     * owner. Only a changed summary is posted again.
     */
    private fun watch(registry: HostRegistry) {
        if (watched != null) return
        watched = scope.launch {
            combine(registry.state.map { it.values.monitoringSummary() }, needsYou.waiting) { summary, waiting ->
                summary.copy(waiting = waiting)
            }.distinctUntilChanged().collect { notifier.show(it) }
        }
    }

    companion object {
        private const val TAG = "Pohunek"
    }
}
