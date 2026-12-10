package dev.pohunek.companion.core.domain.notify

import dev.pohunek.companion.protocol.BlockedKind
import dev.pohunek.companion.protocol.NotificationKind
import dev.pohunek.companion.protocol.SessionInfo

/**
 * The channel a needs-you notification posts on: one per kind of wait, all in one channel group. [id] is the wire identity the system
 * stores the owner's per-channel settings under, so it must never change after a release; [id] also names the channel in the app's
 * notification settings.
 */
enum class NeedsYouChannel(val id: String) {
    /** A blocked agent waits for a permission prompt, including every `approval_required` record. */
    Permission("needs_you_permission"),

    /** A blocked agent waits for an answer to a question. */
    Question("needs_you_question"),

    /** A blocked agent waits for a sign-in. */
    Auth("needs_you_auth"),

    /** A wait this build cannot tell apart, or a kind a newer daemon defines. */
    Other("needs_you_other"),
    ;

    companion object {
        /** The channel with [id], or null for a channel this build does not know (the channel of #353 or a newer one). */
        fun fromId(id: String?): NeedsYouChannel? = entries.firstOrNull { it.id == id }
    }
}

/**
 * The channel for one wait. The session's [SessionInfo.blockedKind] names what the agent waits for; an `approval_required` record always
 * stands for a permission prompt, so it maps like [BlockedKind.Permission] even before a snapshot carries the kind. A kind this build
 * does not model and a wait the daemon reported no kind for are [NeedsYouChannel.Other].
 */
fun needsYouChannel(info: SessionInfo, attentionKinds: Set<NotificationKind> = emptySet()): NeedsYouChannel = when {
    info.blockedKind == BlockedKind.Permission -> NeedsYouChannel.Permission
    NotificationKind.ApprovalRequired in attentionKinds -> NeedsYouChannel.Permission
    info.blockedKind == BlockedKind.Question -> NeedsYouChannel.Question
    info.blockedKind == BlockedKind.Auth -> NeedsYouChannel.Auth
    else -> NeedsYouChannel.Other
}
