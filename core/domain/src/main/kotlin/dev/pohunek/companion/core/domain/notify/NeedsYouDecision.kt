package dev.pohunek.companion.core.domain.notify

import dev.pohunek.companion.core.domain.sessions.SessionKey
import java.time.OffsetDateTime

/**
 * One needs-you notification as the phone shows it: the session it stands for, the wait it was posted for, and the texts. [title] is
 * the session's display name; [text] names the host and what the session waits for, so it belongs to the private version only;
 * [publicText] says that a session needs the owner and nothing else, so the lock screen may show it.
 */
data class NeedsYouNotice(
    val key: SessionKey,
    /** When the wait started, or null when the daemon sent no timestamp that parses. */
    val waitingSince: OffsetDateTime?,
    val title: String,
    val text: String,
    val publicText: String,
) {
    /** True when both describe the same wait, so the owner was already told about it. */
    fun sameWaitAs(other: NeedsYouNotice): Boolean = key == other.key && sameWait(waitingSince, other.waitingSince)

    /** True when the owner would see the same notification, so reposting it would only redraw it. */
    fun sameContentAs(other: NeedsYouNotice): Boolean = title == other.title && text == other.text && publicText == other.publicText
}

/** A wait whose start one side does not know counts as the same wait, so unknown timestamps never alert twice. */
private fun sameWait(one: OffsetDateTime?, other: OffsetDateTime?): Boolean = one == null || other == null || one == other

/** What the phone does with the notifications it posts for the sessions that need the owner. */
sealed interface NeedsYouAction {
    /** Nothing is posted for this session, or the session waits anew: posting alerts with sound and vibration. */
    data class Post(val notice: NeedsYouNotice) : NeedsYouAction

    /** The same wait is posted, but its texts changed: replace it silently. */
    data class Update(val notice: NeedsYouNotice) : NeedsYouAction

    /** The wait is over, the session or its host is gone, or the owner is looking at the terminal. */
    data class Cancel(val key: SessionKey) : NeedsYouAction
}

/**
 * What to post, update and cancel so that one notification stands for each session that needs the owner.
 *
 * [listed] is the rendered current Needs-you listing (`partitionNeedsYou(...).needsYou`) in listing order; [posted] is what the
 * phone shows now; [staleHosts] holds the routes of the hosts whose facts are out of date because they are not connected. Their
 * posted notifications are kept as they are, silently, and nothing is posted for them: the first seed after the reconnect decides.
 * [visible] holds the sessions whose terminal is open and in front of the owner, which are not posted and lose their notification.
 *
 * A session that enters the listing posts once. A re-seed, a reconnect, a restarted service or a host that was away never alerts
 * again for a wait the owner was already told about: the posted wait is the same session key and the same [NeedsYouNotice.waitingSince].
 * A later wait of the same session posts, so it alerts again.
 */
fun needsYouChanges(
    listed: List<NeedsYouNotice>,
    posted: List<NeedsYouNotice>,
    staleHosts: Set<String> = emptySet(),
    visible: Set<SessionKey> = emptySet(),
): List<NeedsYouAction> {
    val postedByKey = posted.associateBy { it.key }
    val listedKeys = listed.mapTo(HashSet()) { it.key }
    val actions = mutableListOf<NeedsYouAction>()
    for (notice in listed) {
        if (notice.key.host in staleHosts || notice.key in visible) continue
        val shown = postedByKey[notice.key]
        when {
            shown == null -> actions += NeedsYouAction.Post(notice)
            !shown.sameWaitAs(notice) -> actions += NeedsYouAction.Post(notice)
            !shown.sameContentAs(notice) -> actions += NeedsYouAction.Update(notice)
        }
    }
    for (shown in posted) {
        val kept = shown.key.host in staleHosts || (shown.key in listedKeys && shown.key !in visible)
        if (!kept) actions += NeedsYouAction.Cancel(shown.key)
    }
    return actions
}

/**
 * What the owner was already told about: the notifications the phone shows now ([active]) plus those of [told] the owner dismissed,
 * as long as their session still waits for the same wait. A dismissed notification is on no screen any more, so without this memory
 * every pass would post the same wait again and alert again; a session that waits anew or stops waiting drops out of it.
 */
fun needsYouTold(listed: List<NeedsYouNotice>, active: List<NeedsYouNotice>, told: List<NeedsYouNotice>): List<NeedsYouNotice> {
    val shown = active.associateBy { it.key }
    val dismissed = told.filter { old -> old.key !in shown && listed.any { it.key == old.key && it.sameWaitAs(old) } }
    return shown.values + dismissed
}

/** What the owner was told about after [actions] were applied, to pass as [needsYouTold]'s `told` on the next pass. */
fun needsYouRemembered(told: List<NeedsYouNotice>, actions: List<NeedsYouAction>): List<NeedsYouNotice> {
    val next = told.associateBy { it.key }.toMutableMap()
    for (action in actions) {
        when (action) {
            is NeedsYouAction.Post -> next[action.notice.key] = action.notice
            is NeedsYouAction.Update -> next[action.notice.key] = action.notice
            is NeedsYouAction.Cancel -> next.remove(action.key)
        }
    }
    return next.values.toList()
}
