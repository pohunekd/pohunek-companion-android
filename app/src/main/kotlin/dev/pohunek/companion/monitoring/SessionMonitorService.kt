// Adapted from opencode-mobile's SessionMonitorService (MIT), see THIRD_PARTY_NOTICES.md.
package dev.pohunek.companion.monitoring

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import dev.pohunek.companion.core.data.live.HostRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
    private var watched: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        notifier.createChannel()
        val registry = KoinPlatform.getKoin().get<HostRegistry>()
        try {
            ServiceCompat.startForeground(
                this,
                MonitoringNotifier.NOTIFICATION_ID,
                notifier.notification(registry.state.value.values.monitoringSummary()),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } catch (refused: ForegroundServiceStartNotAllowedException) {
            Log.w(TAG, "the system refused the monitoring service: ${refused.message}")
            KoinPlatform.getKoin().get<MonitoringServiceController>().refused("not_allowed")
            stopSelf()
            return START_NOT_STICKY
        }
        watch(registry)
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** Follows the registry so the notification says how many hosts are reachable; only a changed summary is posted again. */
    private fun watch(registry: HostRegistry) {
        if (watched != null) return
        watched = scope.launch {
            registry.state.map { it.values.monitoringSummary() }.distinctUntilChanged().collect { notifier.show(it) }
        }
    }

    companion object {
        private const val TAG = "Pohunek"
    }
}
