package dev.pohunek.companion.monitoring

import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.content.Context
import dev.pohunek.companion.R
import dev.pohunek.companion.core.domain.notify.NeedsYouAction
import dev.pohunek.companion.core.domain.notify.NeedsYouChannel

/**
 * The notification channels of the needs-you notifications: one per kind of wait, in one group "Sessions", all high importance with
 * sound. A channel lives as long as the install and carries the owner's per-channel settings, so its id never changes after a release.
 * This type also retires the single channel of #353, whose notifications the notifier moves to the kind channels.
 */
internal class NeedsYouChannels(private val context: Context) {
    private val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    /** Creates the group and every channel; only the first call of an install has an effect, so a later call keeps the owner's settings. */
    fun create() {
        manager.createNotificationChannelGroup(NotificationChannelGroup(GROUP_ID, context.getString(R.string.needs_you_channel_group)))
        for (channel in NeedsYouChannel.entries) {
            val created = NotificationChannel(channel.id, context.getString(channel.name()), NotificationManager.IMPORTANCE_HIGH)
            created.description = context.getString(channel.description())
            created.group = GROUP_ID
            manager.createNotificationChannel(created)
        }
    }

    /**
     * Deletes the single channel of #353 once no notification of it is left: the first pass moves every standing notification to its kind
     * channel, so the old one stops appearing in the system settings and no notification is lost with it.
     */
    fun deleteLegacyWhenEmpty() {
        if (manager.activeNotifications.any { it.notification.channelId == LEGACY_CHANNEL }) return
        manager.deleteNotificationChannel(LEGACY_CHANNEL)
    }

    /** How loudly a channel alerts, 0 for a channel the system does not hold (the legacy one, or a kind a newer build posts). */
    fun importance(channel: NeedsYouChannel?): Int = channel?.let { manager.getNotificationChannel(it.id)?.importance } ?: 0

    /** A wait that moved alerts only when its new channel is more important; a wait of the single channel of #353 migrates silently. */
    fun alertsOnMove(move: NeedsYouAction.Move): Boolean = importance(move.notice.channel) > importance(move.from)

    companion object {
        /** The channel group the kind channels belong to; the monitoring service's own channel stays outside it. */
        const val GROUP_ID: String = "sessions"

        /** The channel of #353, deleted after its notifications moved to the channels of [NeedsYouChannel]. */
        const val LEGACY_CHANNEL: String = "needs_you"
    }
}

/** The display name of a kind's channel; the group is "Sessions". */
internal fun NeedsYouChannel.name(): Int = when (this) {
    NeedsYouChannel.Permission -> R.string.needs_you_channel_permission_name
    NeedsYouChannel.Question -> R.string.needs_you_channel_question_name
    NeedsYouChannel.Auth -> R.string.needs_you_channel_auth_name
    NeedsYouChannel.Other -> R.string.needs_you_channel_other_name
}

/** The description the system shows under a kind's channel. */
internal fun NeedsYouChannel.description(): Int = when (this) {
    NeedsYouChannel.Permission -> R.string.needs_you_channel_permission_description
    NeedsYouChannel.Question -> R.string.needs_you_channel_question_description
    NeedsYouChannel.Auth -> R.string.needs_you_channel_auth_description
    NeedsYouChannel.Other -> R.string.needs_you_channel_other_description
}
