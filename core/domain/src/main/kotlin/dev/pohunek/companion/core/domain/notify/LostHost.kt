package dev.pohunek.companion.core.domain.notify

import kotlin.time.Duration

/**
 * One followed host as background monitoring sees it, for the rule of [lostHostChanges].
 */
data class MonitoredHost(
    /** The host route, as `HostRoute.toString` writes it: the key a lost-host notification is remembered under. */
    val route: String,
    /** What the session list calls the host: its label, else its route. */
    val label: String,
    /** How long monitoring has not reached the host, or null while it is reachable or no longer followed. */
    val downFor: Duration?,
    /** True when the host answered since the app started; a host that was never reached is not a lost host. */
    val reached: Boolean,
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
 * What to post and cancel so that one notification stands for each host that monitoring could not reach for longer than [threshold].
 *
 * [told] holds the hosts the owner was told about in their current outage, including a notification the owner dismissed: nothing is
 * posted for them again. A host that is reachable again leaves that set, so a host that comes back and drops again posts again. A host
 * that has not answered since the app started is never posted, because its silence says nothing about a connection that was ever there.
 */
fun lostHostChanges(hosts: List<MonitoredHost>, told: Set<String>, threshold: Duration): List<LostHostAction> {
    val lost = hosts.filter { it.reached && it.downFor != null && it.downFor >= threshold }
    val lostRoutes = lost.mapTo(HashSet()) { it.route }
    return lost.filter { it.route !in told }.map { LostHostAction.Post(it) } +
        told.filter { it !in lostRoutes }.sorted().map { LostHostAction.Cancel(it) }
}

/** The hosts the owner was told about after [actions] were applied, to pass as [told] on the next pass. */
fun lostHostTold(told: Set<String>, actions: List<LostHostAction>): Set<String> {
    val next = told.toMutableSet()
    for (action in actions) {
        when (action) {
            is LostHostAction.Post -> next.add(action.host.route)
            is LostHostAction.Cancel -> next.remove(action.route)
        }
    }
    return next
}
