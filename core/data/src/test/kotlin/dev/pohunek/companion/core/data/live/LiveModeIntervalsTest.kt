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
    private val foreground = LiveIntervals(reseed = 60.seconds, discovery = 60.seconds, probe = 10.seconds, heartbeat = 10.seconds)
    private val background = LiveIntervals(reseed = 15.minutes, discovery = 15.minutes, probe = 2.minutes, heartbeat = 30.seconds)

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
    fun `a loop with a screen visible runs the foreground intervals the file spells out`() {
        val intervals = config.intervalsFor(LiveMode.Foreground)
        assertTrue(intervals === foreground)
        assertEquals(60.seconds, intervals.reseed)
        assertEquals(60.seconds, intervals.discovery)
        assertEquals(10.seconds, intervals.probe)
        assertEquals(10.seconds, intervals.heartbeat)
    }

    @Test
    fun `a loop of the background runs the background intervals`() {
        val intervals = config.intervalsFor(LiveMode.Background)
        assertTrue(intervals === background)
        assertEquals(15.minutes, intervals.reseed)
        assertEquals(15.minutes, intervals.discovery)
        assertEquals(2.minutes, intervals.probe)
        assertEquals(30.seconds, intervals.heartbeat)
    }

    @Test
    fun `a host that advertises heartbeats is checked by the background heartbeat and never probed`() {
        val intervals = config.intervalsFor(LiveMode.Background)
        val requested = heartbeatHost(minMs = 1_000, maxMs = 90_000).heartbeatToRequest(intervals.heartbeat)
        val liveness = SubscriptionLiveness(requested, config.liveness)

        assertEquals(30.seconds, requested)
        assertFalse(liveness.probe)
        assertEquals(30.seconds + config.liveness.timeout, liveness.silenceBound)
    }

    @Test
    fun `the background heartbeat is clamped into the range the host advertises`() {
        val intervals = config.intervalsFor(LiveMode.Background)
        val slowestAccepted = heartbeatHost(minMs = 1_000, maxMs = 20_000).heartbeatToRequest(intervals.heartbeat)
        assertEquals(20.seconds, slowestAccepted)
        val fastestAccepted = heartbeatHost(minMs = 45_000, maxMs = 90_000).heartbeatToRequest(intervals.heartbeat)
        assertEquals(45.seconds, fastestAccepted)
    }

    @Test
    fun `a host without the capability keeps the probe on the background interval`() {
        val intervals = config.intervalsFor(LiveMode.Background)
        val requested = HostFeatureFlags().heartbeatToRequest(intervals.heartbeat)
        val liveness = SubscriptionLiveness(requested, config.liveness)

        assertNull(requested)
        assertTrue(liveness.probe)
        assertNull(liveness.silenceBound)
    }

    @Test
    fun `a range the daemon could not honour falls back to the probe`() {
        val intervals = config.intervalsFor(LiveMode.Background)
        for (range in listOf(HeartbeatRange(minMs = 0, maxMs = 10_000), HeartbeatRange(minMs = 10_000, maxMs = 1_000))) {
            val requested = HostFeatureFlags(subscribeHeartbeat = range).heartbeatToRequest(intervals.heartbeat)
            assertTrue(SubscriptionLiveness(requested, config.liveness).probe)
        }
        val honoured = heartbeatHost(minMs = 1, maxMs = 90_000).heartbeatToRequest(intervals.heartbeat)
        assertFalse(SubscriptionLiveness(honoured, config.liveness).probe)
    }

    @Test
    fun `a non-positive interval is refused`() {
        assertEquals(
            "reseed must be positive",
            runCatching {
                LiveIntervals(reseed = Duration.ZERO, discovery = 1.seconds, probe = 1.seconds, heartbeat = 1.seconds)
            }.exceptionOrNull()?.message,
        )
        assertEquals(
            "discovery must be positive",
            runCatching {
                LiveIntervals(reseed = 1.hours, discovery = Duration.ZERO, probe = 1.seconds, heartbeat = 1.seconds)
            }.exceptionOrNull()?.message,
        )
        assertEquals(
            "heartbeat must be positive",
            runCatching {
                LiveIntervals(reseed = 1.hours, discovery = 1.seconds, probe = 1.seconds, heartbeat = Duration.ZERO)
            }.exceptionOrNull()?.message,
        )
    }

    private fun heartbeatHost(minMs: Long, maxMs: Long) = HostFeatureFlags(subscribeHeartbeat = HeartbeatRange(minMs, maxMs))
}
