package dev.pohunek.companion.core.data.live

import kotlin.time.Duration

/**
 * Which check keeps one subscription honest. A host that advertises `subscribe_heartbeat` sends a `heartbeat` whenever the stream was
 * quiet for the interval the client asked for, so a silence longer than the interval plus the probe timeout means the socket died
 * without a FIN or RST even though new connections still work ([silenceBound]). A host without the capability sends nothing while
 * nothing changes, so only the `daemon.health` probe and the failing re-seed can tell ([probe]).
 *
 * [heartbeat] is the interval the daemon accepted after clamping, not the one the client asked for.
 */
class SubscriptionLiveness(val heartbeat: Duration?, val liveness: Liveness) {
    init {
        require(heartbeat == null || heartbeat.isPositive()) { "heartbeat must be positive" }
    }

    /** The longest silence the subscription may show before it counts as dead; null when the stream is not expected to say anything. */
    val silenceBound: Duration? = heartbeat?.plus(liveness.timeout)

    /** True when a `daemon.health` probe checks the connection; a subscription with a heartbeat needs none. */
    val probe: Boolean = heartbeat == null
}
