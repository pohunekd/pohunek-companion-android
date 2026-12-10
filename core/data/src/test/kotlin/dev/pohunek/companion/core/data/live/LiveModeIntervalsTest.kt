package dev.pohunek.companion.core.data.live

import dev.pohunek.companion.core.domain.live.LiveMode
import dev.pohunek.companion.protocol.HeartbeatRange
import dev.pohunek.companion.protocol.HostFeatureFlags
import dev.pohunek.companion.protocol.heartbeatToRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class LiveModeIntervalsTest {
    private val foreground = LiveIntervals(reseed = 60.seconds, probe = 10.seconds, heartbeat = 10.seconds)
    private val background = LiveIntervals(reseed = 15.minutes, probe = 2.minutes, heartbeat = 30.seconds)

    private val config = LiveConfig(
        intervals = foreground,
        background = background,
        reconnectInitial = 500.milliseconds,
        reconnectMax = 30.seconds,
        backoffReset = 5.seconds,
        liveness = Liveness(timeout = 5.seconds, failures = 2, retry = 2.seconds),
        idleThreshold = 300.seconds,
        notificationPageSize = 200,
        listPaging = ListPaging(pageSize = 200, maxItems = 100_000, maxBytes = 64L * 1024 * 1024),
    )

    @Test
    fun `the foreground intervals are the ones the file spells out`() {
        assertEquals(foreground, config.intervalsFor(LiveMode.Foreground))
    }

    @Test
    fun `the background intervals are the background ones`() {
        assertEquals(background, config.intervalsFor(LiveMode.Background))
    }

    @Test
    fun `the background loop keeps every value that is not a periodic interval`() {
        val loop = config.forMode(LiveMode.Background)
        assertEquals(15.minutes, loop.intervals.reseed)
        assertEquals(2.minutes, loop.intervals.probe)
        assertEquals(30.seconds, loop.intervals.heartbeat)
        assertEquals(config.reconnectInitial, loop.reconnectInitial)
        assertEquals(config.reconnectMax, loop.reconnectMax)
        assertEquals(config.backoffReset, loop.backoffReset)
        assertEquals(config.liveness.timeout, loop.liveness.timeout)
        assertEquals(config.liveness.failures, loop.liveness.failures)
        assertEquals(config.liveness.retry, loop.liveness.retry)
        assertEquals(config.idleThreshold, loop.idleThreshold)
        assertEquals(config.notificationPageSize, loop.notificationPageSize)
        assertEquals(config.listPaging, loop.listPaging)
    }

    @Test
    fun `the foreground loop is unchanged`() {
        val loop = config.forMode(LiveMode.Foreground)
        assertEquals(60.seconds, loop.intervals.reseed)
        assertEquals(10.seconds, loop.intervals.probe)
        assertEquals(10.seconds, loop.intervals.heartbeat)
        assertTrue(loop.intervals === foreground && loop.background === background)
    }

    @Test
    fun `a host that advertises heartbeats is checked by the background heartbeat and never probed`() {
        val loop = config.forMode(LiveMode.Background)
        val requested = heartbeatHost(minMs = 1_000, maxMs = 90_000).heartbeatToRequest(loop.intervals.heartbeat)
        val liveness = SubscriptionLiveness(requested, loop.liveness)

        assertEquals(30.seconds, requested)
        assertFalse(liveness.probe)
        assertEquals(30.seconds + loop.liveness.timeout, liveness.silenceBound)
    }

    @Test
    fun `the background heartbeat is clamped into the range the host advertises`() {
        val loop = config.forMode(LiveMode.Background)
        val slowestAccepted = heartbeatHost(minMs = 1_000, maxMs = 20_000).heartbeatToRequest(loop.intervals.heartbeat)
        assertEquals(20.seconds, slowestAccepted)
        val fastestAccepted = heartbeatHost(minMs = 45_000, maxMs = 90_000).heartbeatToRequest(loop.intervals.heartbeat)
        assertEquals(45.seconds, fastestAccepted)
    }

    @Test
    fun `a host without the capability keeps the probe on the background interval`() {
        val loop = config.forMode(LiveMode.Background)
        val requested = HostFeatureFlags().heartbeatToRequest(loop.intervals.heartbeat)
        val liveness = SubscriptionLiveness(requested, loop.liveness)

        assertNull(requested)
        assertTrue(liveness.probe)
        assertNull(liveness.silenceBound)
        assertEquals(2.minutes, loop.intervals.probe)
    }

    @Test
    fun `a range the daemon could not honour falls back to the probe`() {
        val loop = config.forMode(LiveMode.Background)
        for (range in listOf(HeartbeatRange(minMs = 0, maxMs = 10_000), HeartbeatRange(minMs = 10_000, maxMs = 1_000))) {
            val requested = HostFeatureFlags(subscribeHeartbeat = range).heartbeatToRequest(loop.intervals.heartbeat)
            assertTrue(SubscriptionLiveness(requested, loop.liveness).probe)
        }
        assertTrue(SubscriptionLiveness(heartbeatHost(minMs = 1, maxMs = 90_000).heartbeatToRequest(loop.intervals.heartbeat), loop.liveness).probe.not())
    }

    @Test
    fun `an interval below one millisecond and a non-positive background interval are refused`() {
        assertEquals(
            "reseed must be positive",
            runCatching { LiveIntervals(reseed = Duration.ZERO, probe = 1.seconds, heartbeat = 1.seconds) }.exceptionOrNull()?.message,
        )
        assertEquals(
            "heartbeat must be positive",
            runCatching { LiveIntervals(reseed = 1.hours, probe = 1.seconds, heartbeat = Duration.ZERO) }.exceptionOrNull()?.message,
        )
    }

    private fun heartbeatHost(minMs: Long, maxMs: Long) = HostFeatureFlags(subscribeHeartbeat = HeartbeatRange(minMs, maxMs))
}
