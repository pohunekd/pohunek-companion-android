package dev.pohunek.companion.core.domain.notify

import dev.pohunek.companion.core.domain.sessions.SessionKey
import java.time.OffsetDateTime

/**
 * One needs-you notification as the phone shows it: the session it stands for, the wait it was posted for, its channel and the texts.
 * [title] is the session's display name; [text] names the host and what the session waits for. Both are the notification's only version,
 * so the lock screen shows them too. [channel] is null only for a notification the app posted before the channels of #355 existed.
 */
data class NeedsYouNotice(
    val key: SessionKey,
    /** When the wait started, or null when the daemon sent no timestamp that parses. */
    val waitingSince: OffsetDateTime?,
    val title: String,
    val text: String,
    val channel: NeedsYouChannel? = null,
) {
    /** True when both describe the same wait, so the owner was already told about it. */
    fun sameWaitAs(other: NeedsYouNotice): Boolean = key == other.key && sameWait(waitingSince, other.waitingSince)

    /** True when the owner would see the same notification, so reposting it would only redraw it. */
    fun sameContentAs(other: NeedsYouNotice): Boolean = title == other.title && text == other.text
}

/** A wait whose start one side does not know counts as the same wait, so unknown timestamps never alert twice. */
private fun sameWait(one: OffsetDateTime?, other: OffsetDateTime?): Boolean = one == null || other == null || one == other

/** What the phone does with the notifications it posts for the sessions that need the owner. */
sealed interface NeedsYouAction {
    /** Nothing is posted for this session, or the session waits anew: posting alerts with sound and vibration. */
    data class Post(val notice: NeedsYouNotice) : NeedsYouAction

    /** The same wait is posted, but its texts changed: replace it silently. */
    data class Update(val notice: NeedsYouNotice) : NeedsYouAction

    /**
     * The kind of a waiting session changed, so its notification moves to another channel. The move stays silent unless the new channel is
     * more important; [from] is null only for the channel of #353, whose notifications migrate silently.
     */
    data class Move(val notice: NeedsYouNotice, val from: NeedsYouChannel?) : NeedsYouAction

    /** The owner was told about this wait and hid the notification by opening the terminal: post it again silently. */
    data class Restore(val notice: NeedsYouNotice) : NeedsYouAction

    /** The wait is over, the session or its host is gone, or the owner is looking at the terminal. */
    data class Cancel(val key: SessionKey) : NeedsYouAction
}

/**
 * Whether a wait that moved to another channel alerts again: never for one that left the single channel of #353 (the owner was told
 * about it already), and otherwise only when the channel it moves to alerts louder than the one it left, [importance] being how loudly a
 * channel alerts. Silencing a kind therefore quiets its waits, and a wait that becomes a kind the owner did turn up rings once.
 */
fun NeedsYouAction.Move.alertsOnMove(importance: (NeedsYouChannel?) -> Int): Boolean {
    val left = from ?: return false
    return importance(notice.channel) > importance(left)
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
 * A later wait of the same session posts, so it alerts again. A wait whose kind changed moves to another channel silently unless the new
 * channel is more important. A wait the owner hid by opening the terminal ([hushed], see
 * [needsYouHushed]) comes back silently once the terminal is closed.
 */
fun needsYouChanges(
    listed: List<NeedsYouNotice>,
    posted: List<NeedsYouNotice>,
    staleHosts: Set<String> = emptySet(),
    visible: Set<SessionKey> = emptySet(),
    hushed: Set<SessionKey> = emptySet(),
): List<NeedsYouAction> {
    val postedByKey = posted.associateBy { it.key }
    val listedKeys = listed.mapTo(HashSet()) { it.key }
    val actions = mutableListOf<NeedsYouAction>()
    for (notice in listed) {
        if (notice.key.host in staleHosts || notice.key in visible) continue
        val shown = postedByKey[notice.key]
        when {
            shown == null -> actions += if (notice.key in hushed) NeedsYouAction.Restore(notice) else NeedsYouAction.Post(notice)
            !shown.sameWaitAs(notice) -> actions += NeedsYouAction.Post(notice)
            shown.channel != notice.channel -> actions += NeedsYouAction.Move(notice, shown.channel)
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
 * every pass would post the same wait again and alert again; a session that waits anew or stops waiting drops out of it. A host that
 * is not connected ([staleHosts]) keeps its dismissed waits, because its listing is out of date, not their wait.
 */
fun needsYouTold(
    listed: List<NeedsYouNotice>,
    active: List<NeedsYouNotice>,
    told: List<NeedsYouNotice>,
    staleHosts: Set<String> = emptySet(),
): List<NeedsYouNotice> {
    val shown = active.associateBy { it.key }
    val dismissed = told.filter { old ->
        old.key !in shown && (old.key.host in staleHosts || listed.any { it.key == old.key && it.sameWaitAs(old) })
    }
    return shown.values + dismissed
}

/**
 * What the owner was told about after [actions] were applied, to pass as [needsYouTold]'s `told` on the next pass.
 * A cancel caused by the open terminal ([visible]) forgets a notification the phone showed, because [needsYouHushed] brings it back
 * silently, but keeps one the owner had dismissed: their terminal visit says nothing about that wait, which stays dismissed.
 */
fun needsYouRemembered(
    told: List<NeedsYouNotice>,
    actions: List<NeedsYouAction>,
    visible: Set<SessionKey> = emptySet(),
    active: List<NeedsYouNotice> = emptyList(),
): List<NeedsYouNotice> {
    val onScreen = active.mapTo(HashSet()) { it.key }
    val next = told.associateBy { it.key }.toMutableMap()
    for (action in actions) {
        when (action) {
            is NeedsYouAction.Post -> next[action.notice.key] = action.notice
            is NeedsYouAction.Update -> next[action.notice.key] = action.notice
            is NeedsYouAction.Move -> next[action.notice.key] = action.notice
            is NeedsYouAction.Restore -> next[action.notice.key] = action.notice
            is NeedsYouAction.Cancel -> if (action.key !in visible || action.key in onScreen) next.remove(action.key)
        }
    }
    return next.values.toList()
}

/**
 * The waits the owner hid by opening their terminal: a notification that was on screen ([active]) and cancelled because its session is
 * [visible] comes back silently once that session's terminal is closed, because the owner was already told about the wait it stands
 * for. A dismissed wait is no hidden notification, so it is not recorded here. A wait that is posted, restored or no longer listed
 * leaves the set, so it cannot linger for a session that stopped waiting; the wait of a host that is not connected ([staleHosts]) is
 * kept, because its facts are out of date, not the wait.
 */
fun needsYouHushed(
    listed: List<NeedsYouNotice>,
    actions: List<NeedsYouAction>,
    visible: Set<SessionKey>,
    active: List<NeedsYouNotice>,
    staleHosts: Set<String> = emptySet(),
    hushed: Set<SessionKey> = emptySet(),
): Set<SessionKey> {
    val onScreen = active.mapTo(HashSet()) { it.key }
    val next = hushed.toMutableSet()
    for (action in actions) {
        when (action) {
            is NeedsYouAction.Post -> next.remove(action.notice.key)
            is NeedsYouAction.Update -> next.remove(action.notice.key)
            is NeedsYouAction.Move -> next.remove(action.notice.key)
            is NeedsYouAction.Restore -> next.remove(action.notice.key)
            is NeedsYouAction.Cancel -> if (action.key in visible && action.key in onScreen) next.add(action.key) else next.remove(action.key)
        }
    }
    val listedKeys = listed.mapTo(HashSet()) { it.key }
    next.retainAll { it in listedKeys || it.host in staleHosts }
    return next
}
