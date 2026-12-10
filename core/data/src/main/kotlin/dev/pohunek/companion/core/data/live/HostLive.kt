// Ported to Kotlin from pohunek-companion `crates/core/src/live.rs` (run_live, cycle_inner, reseed, backoff) and `connect.rs` (fetch_seed);
// the liveness probe and the failing re-seed are additions. Repository: https://github.com/pohunekd/pohunek-companion, MIT, Copyright (c) 2026 pohunekd.
// See THIRD_PARTY_NOTICES.md.
package dev.pohunek.companion.core.data.live

import dev.pohunek.companion.core.data.log.logCode
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.info
import dev.pohunek.companion.core.domain.log.warn
import dev.pohunek.companion.core.domain.sessions.EventOutcome
import dev.pohunek.companion.core.domain.sessions.OwnerSession
import dev.pohunek.companion.core.domain.sessions.SessionStore
import dev.pohunek.companion.protocol.DaemonEvent
import dev.pohunek.companion.protocol.HostRoute
import dev.pohunek.companion.protocol.ProtocolClientException
import dev.pohunek.companion.protocol.ProtocolError
import dev.pohunek.companion.protocol.gap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** Wait before reconnect number [failures] (1-based): the initial wait doubled per earlier failure, capped at the maximum. */
internal fun backoffDelay(config: LiveConfig, failures: Int): Duration {
    val shift = (failures - 1).coerceIn(0, MAX_BACKOFF_SHIFT)
    val initial = config.reconnectInitial.inWholeMilliseconds
    val scaled = if (initial > Long.MAX_VALUE shr shift) Long.MAX_VALUE else initial shl shift
    return minOf(scaled, config.reconnectMax.inWholeMilliseconds).milliseconds
}

/** Larger shifts only overflow; the cap is reached long before. */
private const val MAX_BACKOFF_SHIFT = 32

private sealed interface StreamMessage {
    data class Event(val event: DaemonEvent) : StreamMessage

    data class Failed(val error: ProtocolClientException) : StreamMessage
}

private sealed interface Wake {
    data class Message(val message: StreamMessage) : Wake

    data object Refresh : Wake

    data object Timer : Wake
}

/** What ended a wait between two connection attempts. */
private enum class WaitEnd { Elapsed, Refresh, Network }

/**
 * What one host's loop keeps across its connections and restarts: the session store and the last list handed to the collector. A seed
 * on a new connection reconciles into this store, so idle clocks survive and an unchanged list is not published again.
 */
class LiveState(val store: SessionStore) {
    internal var shown: List<OwnerSession>? = null

    constructor(route: HostRoute, timeSource: TimeSource.WithComparableMarks, idleThreshold: Duration) :
        this(SessionStore(route.toString(), timeSource, idleThreshold))
}

/**
 * Keeps one daemon's sessions current: subscribe first so no event is lost, seed on a second connection, apply the events that arrived
 * meanwhile, then stream. Every [LiveIntervals.reseed] of the mode the loop runs in the seed is taken again the same way. A broken stream
 * ends the connection at once; so do [Liveness.failures] failed re-seeds or health probes in a row, and a re-seed that finds a change no
 * buffered event explains when no event follows within [Liveness.retry] (a dead subscription the probes cannot see). On a host that
 * advertises `subscribe_heartbeat` the stream carries a heartbeat instead: a silence longer than the accepted interval plus
 * [Liveness.timeout] ends the connection, the probe is not run, and the re-seed suspicion is no longer needed. The loop then reconnects
 * with a growing wait. Collecting [updates] runs the loop until the collector is cancelled; each collection starts with a fresh failure
 * count and reconciles into [state].
 */
@Suppress("TooManyFunctions") // The loop and its helpers share the wake channels and the connection state.
class HostLive internal constructor(
    route: HostRoute,
    private val transport: HostTransport,
    private val config: LiveConfig,
    private val timeSource: TimeSource.WithComparableMarks,
    private val log: AppLog,
    private val state: LiveState = LiveState(route, timeSource, config.idleThreshold),
    /**
     * The intervals of the mode this loop runs in; the other values of [config] are the same in every mode. A loop is created by the
     * factory, which resolves them from the mode, so the default only serves the tests of this module.
     */
    private val intervals: LiveIntervals = config.intervals,
) {
    private val hostKey = log.hostKeyField(route)
    private val refresh = Channel<Unit>(Channel.CONFLATED)

    private val network = Channel<Unit>(Channel.CONFLATED)

    /** True only while the loop waits between two attempts; a network event at any other time has nothing to cut short. */
    @Volatile
    private var waiting = false

    /** Asks the running loop to re-seed now, or to stop waiting for the next reconnect. */
    fun requestReseed() {
        refresh.trySend(Unit)
    }

    /** Ends the wait before the next reconnect, once per call; a loop that is connected or mid-attempt ignores it, and the failure count stays. */
    fun networkAvailable() {
        if (waiting) network.trySend(Unit)
    }

    fun updates(): Flow<LiveUpdate> = flow {
        var failures = 0
        var early = false
        state.store.idleThreshold = config.idleThreshold
        while (true) {
            val connection = Connection(state.store, this)
            val attemptFields = listOf(hostKey, LogField.number("attempt", failures + 1L))
            log.info("live.connecting", if (early) attemptFields + LogField.number("early", 1) else attemptFields)
            val error = try {
                connect(connection)
            } catch (e: ProtocolClientException) {
                e
            }
            val held = connection.establishedAt
            if (held != null && held.elapsedNow() >= config.backoffReset) failures = 0
            failures++
            val delay = backoffDelay(config, failures)
            logEnded(connection.store, held != null, error, failures, delay)
            emit(LiveUpdate.Reconnecting(failures, error.message.orEmpty(), error.protocolCode(), (error as? ProtocolClientException.VersionMismatch)?.gap))
            early = waitForNextAttempt(delay) == WaitEnd.Network
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun waitForNextAttempt(delay: Duration): WaitEnd {
        network.tryReceive()
        waiting = true
        try {
            return select {
                refresh.onReceive { WaitEnd.Refresh }
                network.onReceive { WaitEnd.Network }
                onTimeout(delay) { WaitEnd.Elapsed }
            }
        } finally {
            waiting = false
        }
    }

    /** State of one connection attempt; only the loop coroutine touches it. */
    private inner class Connection(val store: SessionStore, val out: FlowCollector<LiveUpdate>) {
        val inbox = Channel<StreamMessage>(Channel.UNLIMITED)
        var establishedAt: ComparableTimeMark? = null
        var reseedDue: ComparableTimeMark = timeSource.markNow()
        var probeDue: ComparableTimeMark = timeSource.markNow()

        /** Probes and re-seeds that failed in a row since the last one that succeeded. */
        var failedChecks = 0

        /** Which signal keeps this subscription honest: a heartbeat the host sends, or the health probe; set once the stream is open. */
        var liveness: SubscriptionLiveness? = null

        /**
         * Deadline for the next line of the event stream: a heartbeat is due by then, so a socket that carries nothing past it is dead.
         * Only a subscription with a heartbeat has one; every event pushes it out.
         */
        var silenceDue: ComparableTimeMark? = null

        /**
         * Set by a re-seed that changed the store although no event was waiting to explain it: the time by which an event must arrive
         * (one still in flight on a healthy stream), else the subscription is taken as dead.
         */
        var suspectDue: ComparableTimeMark? = null

        /**
         * Set by a lag notice and cleared by the seed that covers it: the difference that seed finds is explained by the events the
         * daemon dropped, and a lag noticed while a seed's events drain asks for another seed at once.
         */
        var gapExplained = false

        /**
         * Records a failed probe or re-seed and returns after logging it as [event], or throws [error] once [Liveness.failures]
         * checks failed in a row.
         */
        fun checkFailed(event: String, error: ProtocolClientException) {
            failedChecks++
            if (failedChecks >= config.liveness.failures) throw error
            log.warn(event, listOf(hostKey, LogField.errorCode(error.logCode()), LogField.number("failures", failedChecks.toLong())))
        }

        /**
         * Reconciles the store with a fresh seed, then applies the events that arrived while it was fetched. A re-seed that cannot be
         * fetched counts as a failed check and is retried after [Liveness.retry]; the initial seed fails the connection.
         */
        suspend fun seed(initial: Boolean): Boolean {
            val seed = if (initial) {
                transport.fetchSeed()
            } else {
                try {
                    transport.fetchSeed()
                } catch (e: ProtocolClientException) {
                    checkFailed("live.reseed_failed", e)
                    reseedDue = timeSource.markNow() + config.liveness.retry
                    return false
                }
            }
            failedChecks = 0
            // A lag noticed before this fetch explains the difference it finds; one noticed as the events drain asks for another seed.
            val gapBefore = gapExplained
            gapExplained = false
            val change = store.applySeed(seed.sessions, seed.notifications, seed.attentionIsolationSupported)
            val buffered = drain()
            val counts = listOf(
                hostKey,
                LogField.number("sessions", seed.sessions.size.toLong()),
                LogField.number("attention", seed.notifications.size.toLong()),
                LogField.number("added", change.added.toLong()),
                LogField.number("removed", change.removed.toLong()),
                LogField.number("changed", change.changed.toLong()),
                LogField.number("attention_changed", change.attention.toLong()),
                LogField.number("buffered", buffered.toLong()),
            )
            // Events that arrived while the seed was fetched explain a difference; only an unexplained one is a missed event.
            when {
                initial -> log.info("live.seeded", counts)
                change.isEmpty || buffered > 0 || gapBefore -> log.info("live.reseeded", counts)
                else -> {
                    log.warn("live.reseed_corrected", counts)
                    // A heartbeat is authoritative: it notices a dead socket within its bound, so a quiet-but-alive stream is not suspected.
                    if (liveness?.probe != false) suspectDue = timeSource.markNow() + config.liveness.retry
                }
            }
            val now = timeSource.markNow()
            // A session that arrived while the seed was fetched may sit in a project that seed did not list.
            reseedDue = if (store.hasUnseededProject() || gapExplained) now else now + intervals.reseed
            probeDue = now + intervals.probe
            return true
        }

        /** Time until the next session turns Idle; unbounded while none is waiting on the idle threshold. */
        fun untilIdleDeadline(): Duration = store.nextIdleDeadline()?.let { until(it) } ?: Duration.INFINITE

        /** Time until the next health probe; unbounded while the heartbeat checks the subscription instead. */
        fun untilProbeDue(): Duration = if (liveness?.probe == false) Duration.INFINITE else until(probeDue)

        /** Whether a health probe is due now; never while the heartbeat checks the subscription. */
        fun probeDuePassed(): Boolean = liveness?.probe != false && probeDue.hasPassedNow()

        /**
         * Applies the synchronously buffered messages and returns how many there were. A message that is already queued is read here, not
         * after the seed: finishing the seed and waiting for a new message must not leave a queued one behind, which would let a stale
         * event clear a silence that has already expired.
         */
        fun drain(): Int {
            var count = 0
            while (true) {
                apply(inbox.tryReceive().getOrNull() ?: return count)
                count++
            }
        }

        /** Returns whether the store changed. */
        fun apply(message: StreamMessage): Boolean = when (message) {
            is StreamMessage.Failed -> throw message.error
            is StreamMessage.Event -> {
                suspectDue = null
                // Every forwarded event, a heartbeat included, restarts the quiet interval the daemon measures.
                silenceDue = liveness?.silenceBound?.let { timeSource.markNow() + it }
                if (message.event is DaemonEvent.SubscriptionLagged) lagged(message.event)
                val applied = store.applyEvent(message.event) == EventOutcome.Applied
                // Events carry no project label; a session in a project no seed has listed is labelled by an immediate re-seed.
                if (applied && failedChecks == 0 && store.hasUnseededProject()) reseedDue = timeSource.markNow()
                applied
            }
        }

        /**
         * The daemon dropped events this client read too slowly, so only a seed restores them and the difference it finds is no sign of
         * a dead stream.
         */
        private fun lagged(event: DaemonEvent.SubscriptionLagged) {
            gapExplained = true
            reseedDue = timeSource.markNow()
            log.info("live.subscription_lagged", listOf(hostKey, LogField.number("skipped", event.skipped)))
        }

        /** Time until a suspected dead subscription is given up on; unbounded while none is suspected. */
        fun untilSuspectDue(): Duration = suspectDue?.let { until(it) } ?: Duration.INFINITE

        /** Time until the stream must have delivered a heartbeat; unbounded when the host sends none. */
        fun untilSilenceDue(): Duration = silenceDue?.let { until(it) } ?: Duration.INFINITE

        /** The subscription was quiet for longer than its heartbeat interval plus the probe timeout, so it is dead though the host is up. */
        fun failIfSilenceExpired() {
            if (silenceDue?.hasPassedNow() == true) {
                throw ProtocolClientException.ConnectionLost("the heartbeat did not arrive within the interval and the probe timeout")
            }
        }

        /** The subscription is the only way events reach the store, and the seed and probe connections cannot tell that it is dead. */
        fun failIfSuspectExpired() {
            if (suspectDue?.hasPassedNow() == true) {
                throw ProtocolClientException.ConnectionLost("the re-seed found a change the event stream never delivered")
            }
        }

        suspend fun probe() {
            // A subscription with a heartbeat notices its own death; a probe connection would only add a second socket per host.
            if (liveness?.probe == false) return
            val error = try {
                withTimeoutOrNull(config.liveness.timeout) { transport.probe() }
                    ?: ProtocolClientException.RequestTimeout(config.liveness.timeout.inWholeMilliseconds)
            } catch (e: ProtocolClientException) {
                e
            }
            if (error is ProtocolClientException) {
                checkFailed("live.probe_failed", error)
                probeDue = timeSource.markNow() + config.liveness.retry
            } else {
                failedChecks = 0
                probeDue = timeSource.markNow() + intervals.probe
            }
        }

        /** Emits the sessions when they, their owner state or their waiting time differ from the last list emitted. */
        suspend fun publish() {
            val current = store.ownerSessions().sortedBy { it.info.id }
            val previous = state.shown
            if (current == previous) return
            if (previous != null) logOwnerStateChanges(previous, current)
            out.emit(LiveUpdate.Sessions(current))
            // Recorded only after the collector took it, so a cancelled emit is published again by the next loop.
            state.shown = current
        }
    }

    private suspend fun connect(connection: Connection): Nothing {
        val stream = transport.subscribe()
        connection.liveness = SubscriptionLiveness(stream.heartbeat, config.liveness)
        connection.silenceDue = connection.liveness?.silenceBound?.let { timeSource.markNow() + it }
        try {
            coroutineScope<Nothing> {
                launch { readEvents(stream, connection.inbox) }
                connection.seed(initial = true)
                connection.establishedAt = timeSource.markNow()
                refresh.tryReceive()
                connection.out.emit(LiveUpdate.Connected)
                connection.publish()
                follow(connection)
            }
        } finally {
            stream.close()
        }
    }

    private suspend fun follow(connection: Connection): Nothing {
        while (true) step(connection)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun step(connection: Connection) {
        val wake = select {
            connection.inbox.onReceive { Wake.Message(it) }
            refresh.onReceive { Wake.Refresh }
            val timeout = minOf(
                until(connection.reseedDue),
                connection.untilProbeDue(),
                connection.untilIdleDeadline(),
                connection.untilSuspectDue(),
                connection.untilSilenceDue(),
            )
            onTimeout(timeout) { Wake.Timer }
        }
        when {
            wake is Wake.Message -> if (connection.apply(wake.message)) connection.publish()
            wake == Wake.Timer && connection.suspectDue?.hasPassedNow() == true -> connection.failIfSuspectExpired()
            // Before the re-seed branch: a refresh queued at the deadline must not fetch a seed on a stream that is already silent.
            connection.silenceDue?.hasPassedNow() == true -> connection.failIfSilenceExpired()
            wake == Wake.Refresh || connection.reseedDue.hasPassedNow() -> reseed(connection)
            connection.probeDuePassed() -> {
                connection.probe()
                // The probe can outlast an idle deadline, which then no longer wakes the loop.
                connection.publish()
            }
            else -> connection.publish()
        }
    }

    private suspend fun reseed(connection: Connection) {
        if (!connection.seed(initial = false)) return
        connection.publish()
        connection.out.emit(LiveUpdate.Reseeded)
    }

    private fun logOwnerStateChanges(previous: List<OwnerSession>, current: List<OwnerSession>) {
        val before = previous.associate { it.info.id to it.ownerState }
        for (session in current) {
            val was = before[session.info.id] ?: continue
            if (was != session.ownerState) {
                val fields = listOf(hostKey, LogField.sessionId(session.info.id), LogField.previousState(was.name), LogField.state(session.ownerState.name))
                log.info("live.owner_state", fields)
            }
        }
    }

    private fun until(due: ComparableTimeMark): Duration = (-due.elapsedNow()).coerceAtLeast(Duration.ZERO)

    private suspend fun readEvents(stream: EventStream, inbox: SendChannel<StreamMessage>) {
        try {
            stream.events.collect { inbox.send(StreamMessage.Event(it)) }
            inbox.send(StreamMessage.Failed(ProtocolClientException.ConnectionLost("the event stream ended")))
        } catch (e: ProtocolClientException) {
            inbox.send(StreamMessage.Failed(e))
        }
    }

    private fun logEnded(store: SessionStore, established: Boolean, error: ProtocolClientException, failures: Int, delay: Duration) {
        val report = store.takeReport()
        val fields = listOf(
            hostKey,
            LogField.errorCode(error.logCode()),
            LogField.number("attempt", failures.toLong()),
            LogField.number("delay_ms", delay.inWholeMilliseconds),
            LogField.number("events_applied", report.applied.values.sum().toLong()),
            LogField.number("events_ignored", report.ignored.values.sum().toLong()),
        )
        log.warn(if (established) "live.disconnected" else "live.connect_failed", fields)
    }
}

/** Error code a daemon answers in-flight requests with while it stops or upgrades; the host comes back by itself. */
internal const val DAEMON_SHUTTING_DOWN_CODE = "daemon_shutting_down"

/**
 * The code that names why a connection was refused: the daemon's protocol error code, or the local network denial the app measured
 * itself. A daemon that is stopping has refused nothing.
 */
internal fun ProtocolClientException.protocolCode(): String? = when (this) {
    is ProtocolClientException.Daemon -> error.code.takeUnless { it == DAEMON_SHUTTING_DOWN_CODE }
    is ProtocolClientException.VersionMismatch -> ProtocolError.VERSION_MISMATCH_CODE
    is ProtocolClientException.LocalNetworkBlocked -> ProtocolClientException.LocalNetworkBlocked.CODE
    else -> null
}
