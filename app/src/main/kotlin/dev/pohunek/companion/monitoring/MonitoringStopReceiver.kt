package dev.pohunek.companion.monitoring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.pohunek.companion.core.data.settings.MonitoringStoreException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/**
 * The Stop action of the monitoring notification: it stops the service and turns the switch off, which also stops the live loops. The
 * switch is the state every screen shows, so the notification and Settings agree after a stop; the receiver keeps its process alive
 * with [goAsync] until the switch is stored.
 */
class MonitoringStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STOP) return
        context.stopService(Intent(context, SessionMonitorService::class.java))
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                KoinPlatform.getKoin().get<MonitoringSetting>().set(false)
            } catch (failure: MonitoringStoreException) {
                Log.w(TAG, "cannot store the monitoring switch: ${failure.message}")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_STOP: String = "dev.pohunek.companion.monitoring.STOP"

        private const val TAG = "Pohunek"
    }
}
