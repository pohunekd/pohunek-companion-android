package dev.pohunek.companion.core.domain.notify

import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO

/** What monitoring knows about one followed host. */
sealed interface HostReach {
    /** The host answers, or it was away for so short a while that the session list still shows it as connected. */
    data object Reachable : HostReach

    /** Monitoring has not reached the host for [downFor]; [seen] is false for a host that never answered since the app started. */
    data class Unreachable(val downFor: Duration, val seen: Boolean) : HostReach

    /** Nothing yet: the host is followed but its loop has not reported how it stands, as in a process that just started. */
    data object Unknown : HostReach
}

/**
 * One followed host as background monitoring sees it, for the rule of [lostHostChanges].
 */
data class MonitoredHost(
    /** The host route, as `HostRoute.toString` writes it: the key a lost-host notification is remembered under. */
    val route: String,
    /** What the session list calls the host: its label, else its route, cut to the notification's length. The notification's title. */
    val title: String,
    val reach: HostReach,
)

/** One lost-host notification as the phone shows it: the host it stands for and what it says. */
data class LostHostNotice(val route: String, val title: String, val text: String)

/** What monitoring does with the notifications about the hosts it cannot reach. */
sealed interface LostHostAction {
    /** The host stayed unreachable for longer than the threshold and the owner was not told about this outage yet. */
    data class Post(val host: MonitoredHost) : LostHostAction

    /** The host is reachable again, or is not followed any more: its notification goes. */
    data class Cancel(val route: String) : LostHostAction
}

/**
 * What to post and cancel so that one notification stands for each followed host that monitoring could not reach for longer than
 * [threshold].
 *
 * [told] holds the title the owner was told about for each host in its current outage, including a notification the owner dismissed:
 * nothing is posted for it again, but a host the session list now calls something else is posted once more, replacing the same
 * notification without a sound. A host that is reachable again leaves that set, so a host that comes back and drops again posts again.
 * A host that never answered since the app started is not posted, because its silence says nothing about a connection that was ever
 * there, and neither is one whose state is not known yet, which keeps whatever the owner was told.
 */
fun lostHostChanges(hosts: List<MonitoredHost>, told: Map<String, String>, threshold: Duration): List<LostHostAction> {
    val lost = hosts.filter { host ->
        val reach = host.reach as? HostReach.Unreachable
        reach != null && reach.seen && reach.downFor >= threshold
    }
    return lost.filter { told[it.route] != it.title }.map { LostHostAction.Post(it) } +
        told.keys.filter { route -> hosts.none { it.route == route && it.reach != HostReach.Reachable } }.sorted()
            .map { LostHostAction.Cancel(it) }
}

/** What the owner was told after [actions] were applied, to pass as [told] on the next pass. */
fun lostHostTold(told: Map<String, String>, actions: List<LostHostAction>): Map<String, String> {
    val next = told.toMutableMap()
    for (action in actions) {
        when (action) {
            is LostHostAction.Post -> next[action.host.route] = action.host.title
            is LostHostAction.Cancel -> next.remove(action.route)
        }
    }
    return next
}

/** How long monitoring has been away from the host, or [ZERO] while it was never away or is not known yet. */
val MonitoredHost.downFor: Duration
    get() = (reach as? HostReach.Unreachable)?.downFor ?: ZERO
