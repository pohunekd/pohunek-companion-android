package dev.pohunek.companion.core.data.live

import dev.pohunek.companion.core.domain.live.LiveMode
import kotlin.time.Duration

/** Tunables of the checks that decide a connection is dead; every value is positive. */
class Liveness(
    /** Interval of the `daemon.health` probe on a connection that is otherwise quiet. */
    val interval: Duration,
    /** Time one probe, connecting included, may take before it counts as failed. */
    val timeout: Duration,
    /** Consecutive failed probes or re-seeds that declare the connection dead. */
    val failures: Int,
    /** Wait before the next probe or re-seed after a failed one. */
    val retry: Duration,
) {
    init {
        require(interval.isPositive()) { "interval must be positive" }
        require(timeout.isPositive()) { "timeout must be positive" }
        require(failures >= 1) { "failures must be at least 1" }
        require(retry.isPositive()) { "retry must be positive" }
    }
}

/** How one reading of a host pages the lists it asks for: the records per page and the bound of one walk; every value is positive. */
class ListPaging(
    /** Records requested per page; a page the daemon reports as too large is halved, down to one record. */
    val pageSize: Int,
    /** The records one walk collects before it fails. */
    val maxItems: Long,
    /** The bytes one walk collects before it fails, encoded as they arrive. */
    val maxBytes: Long,
) {
    init {
        require(pageSize >= 1) { "pageSize must be at least 1" }
        require(maxItems >= 1) { "maxItems must be at least 1" }
        require(maxBytes >= 1) { "maxBytes must be at least 1" }
    }
}

/** Tunables of the periodic work of one host's live loop that differ between the foreground and the background; every value is positive. */
data class LiveIntervals(
    /** Interval of the periodic re-seed that corrects what the event stream missed. */
    val reseed: Duration,
    /** Interval of the `daemon.health` probe on a connection that is otherwise quiet. */
    val probe: Duration,
    /** How often a host that advertises `subscribe_heartbeat` is asked for a `heartbeat` on the subscription. */
    val heartbeat: Duration,
) {
    init {
        require(reseed.isPositive()) { "reseed must be positive" }
        require(probe.isPositive()) { "probe must be positive" }
        require(heartbeat.isPositive()) { "heartbeat must be positive" }
    }
}

/** Tunables of one host's live loop; every value is positive and the reconnect delays are ordered. */
class LiveConfig(
    /** Interval of the periodic re-seed that corrects what the event stream missed. */
    val reseedInterval: Duration,
    /** Wait before the first reconnect; doubles per consecutive failure. */
    val reconnectInitial: Duration,
    /** Longest wait between reconnects. */
    val reconnectMax: Duration,
    /** How long a connection that was seeded must hold before the failure count resets, so the next drop starts at [reconnectInitial]. */
    val backoffReset: Duration,
    /** The health probe and the failures that end a connection. */
    val liveness: Liveness,
    /** How often a host that advertises `subscribe_heartbeat` is asked for a `heartbeat` on the subscription; a host with a range clamps it. */
    val subscribeHeartbeat: Duration,
    /** How long a session must stay idle, with no subagent or background work, before it is shown as Idle. */
    val idleThreshold: Duration,
    /** Records requested per `notification.list` page; the page is halved while the daemon reports it as too large. */
    val notificationPageSize: Int,
    /** How the seed fetch pages `session.list` and `project.list`. */
    val listPaging: ListPaging,
    /** The re-seed, probe and heartbeat intervals of a loop that runs while no screen is visible. */
    val background: LiveIntervals,
) {
    init {
        require(reseedInterval.isPositive()) { "reseedInterval must be positive" }
        require(reconnectInitial.isPositive()) { "reconnectInitial must be positive" }
        require(reconnectMax >= reconnectInitial) { "reconnectMax must be at least reconnectInitial" }
        require(backoffReset.isPositive()) { "backoffReset must be positive" }
        require(subscribeHeartbeat.isPositive()) { "subscribeHeartbeat must be positive" }
        require(idleThreshold.isPositive()) { "idleThreshold must be positive" }
        require(notificationPageSize >= 1) { "notificationPageSize must be at least 1" }
    }

    /** The re-seed, probe and heartbeat intervals in force in [mode]; every other value is the same in both modes. */
    fun intervalsFor(mode: LiveMode): LiveIntervals = when (mode) {
        LiveMode.Foreground -> LiveIntervals(reseedInterval, liveness.interval, subscribeHeartbeat)
        LiveMode.Background -> background
    }

    /**
     * This configuration as a loop of [mode] runs it: in the background the three periodic intervals become the background ones, so the
     * loop re-seeds rarely, probes rarely (or not at all when the host sends a heartbeat) and asks for a longer heartbeat.
     */
    fun forMode(mode: LiveMode): LiveConfig {
        val intervals = intervalsFor(mode)
        return LiveConfig(
            reseedInterval = intervals.reseed,
            reconnectInitial = reconnectInitial,
            reconnectMax = reconnectMax,
            backoffReset = backoffReset,
            liveness = Liveness(intervals.probe, liveness.timeout, liveness.failures, liveness.retry),
            subscribeHeartbeat = intervals.heartbeat,
            idleThreshold = idleThreshold,
            notificationPageSize = notificationPageSize,
            listPaging = listPaging,
            background = background,
        )
    }
}
