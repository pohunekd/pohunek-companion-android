// The monitoring channel and notification are adapted from opencode-mobile's AndroidMonitorNotifier (MIT), see THIRD_PARTY_NOTICES.md.
package dev.pohunek.companion.monitoring

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.pohunek.companion.MainActivity
import dev.pohunek.companion.R
import dev.pohunek.companion.core.data.live.HostConnection
import dev.pohunek.companion.core.data.live.HostFeed

/** What the monitoring notification says about the hosts the live loops follow, and how many sessions wait for the owner. */
data class MonitoringSummary(val hosts: Int, val connected: Int, val waiting: Int = 0) {
    /** The followed hosts that are not connected, which is all of them while the overlay is down. */
    val unreachable: Int get() = hosts - connected

    /** True while no followed host is reachable: what a down overlay looks like. */
    val overlayDown: Boolean get() = hosts > 0 && connected == 0
}

/** Counts the hosts of one registry snapshot; a host discovery no longer reports is not monitored. */
fun Collection<HostFeed>.monitoringSummary(): MonitoringSummary = MonitoringSummary(
    hosts = count { it.connection != HostConnection.NotReported },
    connected = count { it.connection == HostConnection.Connected },
)

/**
 * The low-importance channel and the one notification that show background monitoring: how many hosts it monitors, how many of them
 * are reachable, and the Stop action that turns the switch off. The owner may swipe the notification away on Android 14 and later; the
 * service keeps running and the Settings switch still shows the state.
 */
class MonitoringNotifier(private val context: Context) {
    /** Creates the channel. A channel lives as long as the install, so only the first call has an effect. */
    fun createChannel() {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.monitoring_channel_name), NotificationManager.IMPORTANCE_LOW)
        channel.description = context.getString(R.string.monitoring_channel_description)
        channel.setShowBadge(false)
        channel.setSound(null, null)
        channel.enableVibration(false)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** Posts the state. Without the notification permission nothing is shown and the service keeps running; it never throws. */
    fun show(summary: MonitoringSummary) {
        if (!allowed(context)) return
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification(summary))
        } catch (denied: SecurityException) {
            Log.w(TAG, "cannot update the monitoring notification: ${denied.message}")
        }
    }

    /** The notification the service shows from the moment it is in the foreground, before it first reads the registry. */
    fun notification(summary: MonitoringSummary): Notification = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_monitoring)
        .setContentTitle(title(summary))
        .setContentText(text(summary))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(open())
        .addAction(R.drawable.ic_close, context.getString(R.string.monitoring_notification_stop), stop())
        .build()

    /**
     * Posts the reason monitoring stopped: Android ended the service at its daily time limit. The service notifies once per pause, and
     * the notification stays until monitoring runs again, so the owner learns why nothing watches the sessions any more.
     */
    fun showPaused() {
        if (!allowed(context)) return
        try {
            NotificationManagerCompat.from(context).notify(PAUSED_NOTIFICATION_ID, pausedNotification())
        } catch (denied: SecurityException) {
            Log.w(TAG, "cannot show the monitoring paused notification: ${denied.message}")
        }
    }

    /** Removes the pause: monitoring runs again, so the notification would lie. */
    fun clearPaused() {
        NotificationManagerCompat.from(context).cancel(PAUSED_NOTIFICATION_ID)
    }

    /** The notification that says the system paused monitoring and how to resume it; it is not ongoing, so the owner may dismiss it. */
    private fun pausedNotification(): Notification = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_monitoring)
        .setContentTitle(context.getString(R.string.monitoring_paused_title))
        .setContentText(context.getString(R.string.monitoring_paused_text))
        .setAutoCancel(true)
        .setShowWhen(false)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(open())
        .build()

    /** The sessions that wait for the owner come first: the title counts them, and the host lines stay in the text. */
    private fun title(summary: MonitoringSummary): String = if (summary.waiting > 0) {
        context.resources.getQuantityString(R.plurals.needs_you_notification_summary_title, summary.waiting, summary.waiting)
    } else {
        context.resources.getQuantityString(R.plurals.monitoring_notification_title, summary.hosts, summary.hosts)
    }

    private fun text(summary: MonitoringSummary): String = when {
        summary.hosts == 0 -> context.getString(R.string.monitoring_notification_starting)
        summary.overlayDown -> context.getString(R.string.monitoring_notification_unreachable)
        else -> context.getString(R.string.monitoring_notification_hosts, summary.connected, summary.unreachable)
    }

    /** Tapping the notification opens the app: the session list shows what the service keeps live. */
    private fun open(): PendingIntent =
        PendingIntent.getActivity(context, REQUEST_OPEN, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    /** The Stop action turns the switch off, which stops the service and the live loops. */
    private fun stop(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_STOP,
        Intent(context, MonitoringStopReceiver::class.java).setAction(MonitoringStopReceiver.ACTION_STOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        /** The one notification the app posts: it shows whether monitoring runs. */
        const val NOTIFICATION_ID: Int = 1

        /** The notification that says the system paused monitoring; it is never the service's own. */
        private const val PAUSED_NOTIFICATION_ID: Int = 4

        /** True while the app may post notifications: Android 13 and later gate even a foreground service's notification on it. */
        fun allowed(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        private const val CHANNEL = "monitoring"
        private const val REQUEST_OPEN = 0
        private const val REQUEST_STOP = 1
        private const val TAG = "Pohunek"
    }
}
