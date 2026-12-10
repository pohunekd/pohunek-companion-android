// The per-session notification, its channel and its tag are adapted from opencode-mobile's
// AndroidMonitorNotifier (MIT), see THIRD_PARTY_NOTICES.md.
package dev.pohunek.companion.monitoring

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.pohunek.companion.R
import dev.pohunek.companion.core.domain.notify.NeedsYouAction
import dev.pohunek.companion.core.domain.notify.NeedsYouChannel
import dev.pohunek.companion.core.domain.notify.NeedsYouNotice
import dev.pohunek.companion.core.domain.notify.alertsOnMove
import dev.pohunek.companion.core.domain.sessions.SessionKey
import java.time.OffsetDateTime

/**
 * Posts the needs-you notifications: one notification per session that waits for the owner, in one group whose summary counts them.
 * Each notification is public, so the lock screen shows the session's name, its host and what it waits for; Android shows a public
 * notification in full even where the device hides sensitive content, while its other lock-screen controls still apply.
 * Tapping a session's notification opens its terminal, tapping the summary the list (see [NotificationTap]).
 *
 * What is posted is read back from the notification manager, so a restarted service knows which waits the owner was already told
 * about and never alerts for them again.
 */
class NeedsYouNotifier(private val context: Context) {
    private val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)
    private val channels = NeedsYouChannels(context)

    /** Creates the channel group and the channel of every kind. A channel lives as long as the install, so only the first call has an effect. */
    fun createChannels() {
        channels.create()
    }

    /** The needs-you notifications that are on screen now, newest last; what the owner dismissed is not among them. */
    fun posted(): List<NeedsYouNotice> = manager.activeNotifications.orEmpty().mapNotNull { shown ->
        val tag = shown.tag ?: return@mapNotNull null
        if (!tag.startsWith(TAG_PREFIX)) return@mapNotNull null
        val extras = shown.notification.extras
        val host = extras.getString(EXTRA_HOST) ?: return@mapNotNull null
        val sessionId = extras.getString(EXTRA_SESSION_ID) ?: return@mapNotNull null
        NeedsYouNotice(
            key = SessionKey(host, sessionId),
            waitingSince = extras.getString(EXTRA_WAITING_SINCE)?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() },
            title = shown.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            text = shown.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
            // Null for a notification of the old single channel (or one a newer build posted), which moves it on the next pass.
            channel = NeedsYouChannel.fromId(shown.notification.channelId),
        )
    }

    /**
     * Applies what the decision returned and keeps the summary in step with it, [waiting] being the sessions that need the owner now.
     * Without the notification permission nothing is shown and nothing throws, and the next pass after it is granted posts the waits:
     * [false] tells the caller that nothing was shown, so nothing counts as told.
     */
    fun apply(actions: List<NeedsYouAction>, waiting: List<NeedsYouNotice>): Boolean {
        if (!MonitoringNotifier.allowed(context)) return false
        try {
            for (action in actions) {
                when (action) {
                    is NeedsYouAction.Post -> show(action.notice, alert = true, replace = true)
                    is NeedsYouAction.Update -> show(action.notice, alert = false)
                    is NeedsYouAction.Move -> show(action.notice, alert = action.alertsOnMove(channels::importance), replace = true)
                    is NeedsYouAction.Restore -> show(action.notice, alert = false)
                    is NeedsYouAction.Cancel -> NotificationManagerCompat.from(context).cancel(tag(action.key), NOTICE_ID)
                }
            }
            showSummary(waiting)
            channels.deleteLegacyWhenEmpty()
        } catch (denied: SecurityException) {
            Log.w(TAG, "cannot show the needs-you notifications: ${denied.message}")
            return false
        }
        return true
    }

    /**
     * Marks every needs-you notification that is on screen as possibly out of date, which is what they are once the system paused
     * monitoring: nothing watches the waits until the owner opens the app. The waiting time and the tap stay those of the wait. The
     * next pass of the monitor re-renders the text, so the mark disappears on its own.
     */
    fun markStale() {
        try {
            posted().forEach { notice -> show(notice, alert = false, stale = true) }
        } catch (denied: SecurityException) {
            // The permission can be revoked between the check and the post; the marks are lost, the pause is not.
            Log.w(TAG, "cannot mark the needs-you notifications as out of date: ${denied.message}")
        }
    }

    /** Removes every needs-you notification and the summary, so nothing is left when monitoring stops. */
    fun clear() {
        val manager = NotificationManagerCompat.from(context)
        posted().forEach { manager.cancel(tag(it.key), NOTICE_ID) }
        manager.cancel(SUMMARY_TAG, SUMMARY_ID)
        channels.deleteLegacyWhenEmpty()
    }

    // The check is [MonitoringNotifier.allowed], which lint does not follow into this method; [apply] catches a SecurityException too.
    @SuppressLint("MissingPermission")
    private fun show(notice: NeedsYouNotice, alert: Boolean, stale: Boolean = false, replace: Boolean = false) {
        if (!MonitoringNotifier.allowed(context)) return
        val manager = NotificationManagerCompat.from(context)
        // The flag below silences a repost of the same tag, so a wait that must alert and a move to another channel drop the standing
        // notification first.
        if (alert || replace) manager.cancel(tag(notice.key), NOTICE_ID)
        manager.notify(tag(notice.key), NOTICE_ID, notification(notice, alert, stale))
    }

    /** The group summary counts the waiting sessions and stays silent: the per-session notification already alerted. One alone needs no summary. */
    @SuppressLint("MissingPermission")
    private fun showSummary(waiting: List<NeedsYouNotice>) {
        val manager = NotificationManagerCompat.from(context)
        if (waiting.size < 2 || !MonitoringNotifier.allowed(context)) {
            manager.cancel(SUMMARY_TAG, SUMMARY_ID)
            return
        }
        val title = context.resources.getQuantityString(R.plurals.needs_you_notification_summary_title, waiting.size, waiting.size)
        // The summary counts waits of several kinds, so it lives on the loudest channel among them: it is never the thing that alerts (the
        // per-session notifications do that), but silencing one kind must not hide the count while a louder kind waits.
        val channel = waiting.maxByOrNull { channels.importance(it.channel) }?.channel
        val summary = base(title, channel)
            .setContentIntent(NotificationTap.list(context))
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        manager.notify(SUMMARY_TAG, SUMMARY_ID, summary)
    }

    private fun notification(notice: NeedsYouNotice, alert: Boolean, stale: Boolean): Notification = base(notice.title, notice.channel)
        .setContentText(if (stale) context.getString(R.string.needs_you_notification_stale, notice.text) else notice.text)
        // One tap opens this session's terminal; the intent carries its host and id only.
        .setContentIntent(NotificationTap.session(context, notice.key))
        .setGroup(GROUP)
        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
        .setOnlyAlertOnce(true)
        .setSilent(!alert)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setWhen(notice.waitingSince?.toInstant()?.toEpochMilli() ?: System.currentTimeMillis())
        .setShowWhen(true)
        .setExtras(
            Bundle().apply {
                putString(EXTRA_HOST, notice.key.host)
                putString(EXTRA_SESSION_ID, notice.key.sessionId)
                putString(EXTRA_WAITING_SINCE, notice.waitingSince?.toString())
            },
        )
        .build()

    /** What every notification of this kind shares: the icon and the channel; every one sets its own content intent. */
    private fun base(title: String, channel: NeedsYouChannel?): NotificationCompat.Builder = NotificationCompat.Builder(
        context,
        (channel ?: NeedsYouChannel.Other).id,
    )
        .setSmallIcon(R.drawable.ic_monitoring)
        .setContentTitle(title)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(true)

    private fun tag(key: SessionKey): String = "$TAG_PREFIX${key.host}/${key.sessionId}"

    companion object {
        /** The group the per-session notifications belong to; the summary carries the same. */
        private const val GROUP = "needs_you"

        private const val TAG_PREFIX = "needs_you:"
        private const val SUMMARY_TAG = "needs_you:summary"
        private const val NOTICE_ID = 2
        private const val SUMMARY_ID = 3

        /** The notification's own extras, which [posted] reads back; the tap's intent carries the same two values under these names. */
        private const val EXTRA_HOST = "pohunek.needs_you.host"
        private const val EXTRA_SESSION_ID = "pohunek.needs_you.session"
        private const val EXTRA_WAITING_SINCE = "pohunek.needs_you.since"
        private const val TAG = "Pohunek"
    }
}
