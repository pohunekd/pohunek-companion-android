package dev.pohunek.companion.monitoring

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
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

    /** The routes the phone shows a lost-host notification for now, by the title it shows: what a restarted service takes as told. */
    fun posted(): Map<String, String> = manager.activeNotifications.orEmpty().mapNotNull { shown ->
        val extras = shown.notification.extras
        val route = extras.getString(EXTRA_ROUTE) ?: return@mapNotNull null
        route to extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
    }.toMap()

    /** Posts the notification of [notice]; a post for a route already on screen replaces it without a sound. False when it was dropped. */
    fun post(notice: LostHostNotice): Boolean {
        // Nothing shows while the owner has the channel off or has not let the app notify, and a post that shows nothing must not count as
        // one the owner was told about: the next pass after the channel or the permission is on posts what is still down.
        if (!enabled() || !MonitoringNotifier.allowed(context)) return false
        return try {
            NotificationManagerCompat.from(context).notify(tag(notice.route), NOTICE_ID, notification(notice))
            true
        } catch (denied: SecurityException) {
            Log.w(TAG, "cannot show the lost-host notification: ${denied.message}")
            false
        }
    }

    /** Removes the notification of [route]: its host is reachable again, or is not followed any more. */
    fun cancel(route: String) {
        NotificationManagerCompat.from(context).cancel(tag(route), NOTICE_ID)
    }

    /** Removes every lost-host notification, so nothing is left when monitoring stops. */
    fun clear() {
        val manager = NotificationManagerCompat.from(context)
        posted().keys.forEach { manager.cancel(tag(it), NOTICE_ID) }
    }

    // The check is [MonitoringNotifier.allowed], which lint does not follow into this method; [post] catches a SecurityException too.
    @SuppressLint("MissingPermission")
    private fun notification(notice: LostHostNotice): Notification = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_monitoring)
        .setContentTitle(notice.title)
        .setContentText(notice.text)
        // The route is read back from the post notification, so a restarted service knows which hosts the owner was told about.
        .addExtras(Bundle().apply { putString(EXTRA_ROUTE, notice.route) })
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
        private const val EXTRA_ROUTE = "dev.pohunek.companion.lost_host.route"
        private const val NOTICE_ID = 5
        private const val TAG = "Pohunek"
    }
}
