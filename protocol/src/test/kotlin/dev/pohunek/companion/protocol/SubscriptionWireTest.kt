package dev.pohunek.companion.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

class SubscriptionWireTest {
    @Test
    fun `subscribe request has null params`() {
        assertEquals(
            """{"v":{"minimum":5,"maximum":5},"id":"android-subscribe","method":"subscribe","params":null}""",
            Requests.subscribe("android-subscribe").toLine(),
        )
    }

    @Test
    fun `subscribe request carries heartbeat_ms when one is asked for`() {
        assertEquals(
            """{"v":{"minimum":5,"maximum":5},"id":"android-subscribe","method":"subscribe","params":{"heartbeat_ms":10000}}""",
            Requests.subscribe("android-subscribe", heartbeatMs = 10_000).toLine(),
        )
    }

    @Test
    fun `a heartbeat interval is clamped to the advertised range`() {
        val range = HeartbeatRange(minMs = 1_000, maxMs = 60_000)
        assertEquals(1_000.milliseconds, range.clamp(500.milliseconds))
        assertEquals(10_000.milliseconds, range.clamp(10_000.milliseconds))
        assertEquals(60_000.milliseconds, range.clamp(600_000.milliseconds))
    }

    @Test
    fun `host inspect flags without subscribe heartbeat leave the interval null`() {
        val flags = Wire.json.decodeFromString(HostFeatureFlags.serializer(), """{"session_attention_isolation_supported":true}""")
        assertEquals(true, flags.sessionAttentionIsolationSupported)
        assertNull(flags.subscribeHeartbeat)
    }

    @Test
    fun `host inspect flags carry the advertised heartbeat range`() {
        val flags = Wire.json.decodeFromString(
            HostFeatureFlags.serializer(),
            """{"session_attention_isolation_supported":false,"subscribe_heartbeat":{"min_ms":1000,"max_ms":60000}}""",
        )
        assertEquals(HeartbeatRange(minMs = 1_000, maxMs = 60_000), flags.subscribeHeartbeat)
    }

    @Test
    fun `lines that share a read with the acknowledgement stay queued in order`() {
        val queue = LineQueue()
        val chunk = (
            """{"v":5,"id":"android-subscribe","ok":{"subscribed":true}}""" + "\n" +
                """{"v":5,"event":"session_removed","session":"""
            ).toByteArray()
        queue.feed(chunk, chunk.size)
        assertEquals("""{"v":5,"id":"android-subscribe","ok":{"subscribed":true}}""", queue.poll())
        assertNull(queue.poll())
        val rest = "{}}\n".toByteArray()
        queue.feed(rest, rest.size)
        assertEquals("""{"v":5,"event":"session_removed","session":{}}""", queue.poll())
    }
}
