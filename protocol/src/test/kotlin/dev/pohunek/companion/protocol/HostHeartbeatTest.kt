package dev.pohunek.companion.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class HostHeartbeatTest {
    private val range = HeartbeatRange(minMs = 1_000, maxMs = 90_000)

    @Test
    fun `a host that advertises a range gets the asked interval clamped into it`() {
        assertEquals(10.seconds, heartbeatFlags(range).heartbeatToRequest(10.seconds))
        assertEquals(1.seconds, heartbeatFlags(range).heartbeatToRequest(500.milliseconds))
        assertEquals(90.seconds, heartbeatFlags(range).heartbeatToRequest(10.minutes))
    }

    @Test
    fun `a host without the capability is asked for no heartbeat`() {
        assertNull(heartbeatFlags(null).heartbeatToRequest(10.seconds))
    }

    @Test
    fun `no heartbeat is asked for when the caller wants none`() {
        assertNull(heartbeatFlags(range).heartbeatToRequest(null))
        assertNull(heartbeatFlags(null).heartbeatToRequest(null))
    }

    private fun heartbeatFlags(range: HeartbeatRange?) = HostFeatureFlags(subscribeHeartbeat = range)
}
