package dev.pohunek.companion.core.data.live

import dev.pohunek.companion.core.domain.sessions.HostLink
import kotlin.time.Duration

/** What the monitoring notification says about the hosts the live loops follow, and how many sessions wait for the owner. */
data class MonitoringSummary(val hosts: Int, val connected: Int, val waiting: Int = 0) {
    /** The followed hosts that are not reachable, which is all of them while the overlay is down. */
    val unreachable: Int get() = hosts - connected

    /** True while no followed host is reachable: what a down overlay looks like. */
    val overlayDown: Boolean get() = hosts > 0 && connected == 0
}

/**
 * Counts the hosts of one registry snapshot the way the session list shows them: a host that lost its connection is reachable while
 * [link] gives [HostLink.Grace], so the reconnect of a loop restarted by an app switch is not reported as an outage. A host discovery
 * no longer reports is not monitored.
 */
fun Collection<HostFeed>.monitoringSummary(grace: Duration): MonitoringSummary = MonitoringSummary(
    hosts = count { it.connection != HostConnection.NotReported },
    connected = count { it.link(grace) in reachable },
)

/** The links that count as a reachable host: a connection held, or one lost for less than the grace. */
private val reachable = setOf(HostLink.Connected, HostLink.Grace)
