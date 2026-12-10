package dev.pohunek.companion.monitoring

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.pohunek.companion.R
import dev.pohunek.companion.core.domain.notify.LostHostNotice

/**
 * The channel and the notifications about the hosts background monitoring cannot reach: one per host and outage, in the "Sessions"
 * group, removed when the host is reachable again. The channel is created at importance NONE, so nothing shows until the owner turns it
 * on in the system's channel settings; its id never changes after a release. A channel keeps the importance it was created with, so a
 * later start of the service changes nothing the owner set.
 */
class LostHostNotifier(private val context: Context) {
    private val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    /** Creates the channel. A channel lives as long as the install, so only the first call of an install has an effect. */
    fun createChannel() {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.lost_host_channel_name), NotificationManager.IMPORTANCE_NONE)
        channel.description = context.getString(R.string.lost_host_channel_description)
        channel.group = NeedsYouChannels.GROUP_ID
        channel.setShowBadge(false)
        channel.setSound(null, null)
        channel.enableVibration(false)
        manager.createNotificationChannel(channel)
    }

    /** True while the owner lets the channel through: a channel created off stays off until the owner turns it on. */
    fun enabled(): Boolean = (manager.getNotificationChannel(CHANNEL)?.importance ?: NotificationManager.IMPORTANCE_NONE) > NotificationManager.IMPORTANCE_NONE

    /** The routes the phone shows a lost-host notification for now, which a restarted service takes as what the owner was told. */
    fun posted(): Set<String> = manager.activeNotifications.orEmpty().mapNotNullTo(HashSet()) { shown ->
        shown.tag?.takeIf { it.startsWith(TAG_PREFIX) }?.removePrefix(TAG_PREFIX)
    }

    /** Posts the notification of [notice]. Without the notification permission nothing is shown and nothing throws. */
    fun post(notice: LostHostNotice) {
        if (!MonitoringNotifier.allowed(context)) return
        try {
            NotificationManagerCompat.from(context).notify(tag(notice.route), NOTICE_ID, notification(notice))
        } catch (denied: SecurityException) {
            Log.w(TAG, "cannot show the lost-host notification: ${denied.message}")
        }
    }

    /** Removes the notification of [route]: its host is reachable again, or is not followed any more. */
    fun cancel(route: String) {
        NotificationManagerCompat.from(context).cancel(tag(route), NOTICE_ID)
    }

    /** Removes every lost-host notification, so nothing is left when monitoring stops. */
    fun clear() {
        val manager = NotificationManagerCompat.from(context)
        posted().forEach { manager.cancel(tag(it), NOTICE_ID) }
    }

    // The check is [MonitoringNotifier.allowed], which lint does not follow into this method; [post] catches a SecurityException too.
    @SuppressLint("MissingPermission")
    private fun notification(notice: LostHostNotice): Notification = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_monitoring)
        .setContentTitle(notice.title)
        .setContentText(notice.text)
        // A tap opens the app: the list names the host that is unreachable and the Hosts screen says why.
        .setContentIntent(NotificationTap.list(context))
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setAutoCancel(true)
        .build()

    private fun tag(route: String): String = "$TAG_PREFIX$route"

    companion object {
        /** The channel the lost-host notifications post on, off by default; it never changes after a release. */
        const val CHANNEL: String = "lost_host"

        private const val TAG_PREFIX = "lost_host:"
        private const val NOTICE_ID = 5
        private const val TAG = "Pohunek"
    }
}
