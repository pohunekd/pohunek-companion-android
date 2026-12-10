package dev.pohunek.companion.core.data.live

import dev.pohunek.companion.core.domain.sessions.OwnerSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class MonitoringSummaryTest {
    private val clock = TestTimeSource()
    private val grace = 10.seconds
    private val list = emptyList<OwnerSession>()

    private fun reconnecting(code: String? = null) = HostConnection.Reconnecting(attempt = 1, reason = "lost", code = code)

    private fun feed(connection: HostConnection, sessions: List<OwnerSession>? = list) =
        HostFeed(connection, sessions, downSince = if (connection == HostConnection.Connected) null else clock.markNow())

    @Test
    fun `a host reconnecting inside the grace counts as connected`() {
        val lost = feed(reconnecting())
        clock += 9.seconds
        val inGrace = listOf(lost).monitoringSummary(grace)
        assertEquals(1, inGrace.hosts)
        assertEquals(1, inGrace.connected)
        assertEquals(0, inGrace.unreachable)
        assertFalse(inGrace.overlayDown)

        clock += 1.seconds
        val pastGrace = listOf(lost).monitoringSummary(grace)
        assertEquals(1, pastGrace.hosts)
        assertEquals(0, pastGrace.connected)
        assertEquals(1, pastGrace.unreachable)
        assertTrue(pastGrace.overlayDown)
    }

    @Test
    fun `a connected host and one in grace are both reachable`() {
        val summary = listOf(feed(HostConnection.Connected), feed(reconnecting())).monitoringSummary(grace)
        assertEquals(2, summary.hosts)
        assertEquals(2, summary.connected)
        assertEquals(0, summary.unreachable)
        assertFalse(summary.overlayDown)
    }

    @Test
    fun `a refusal and a host discovery dropped are not reachable`() {
        val refused = listOf(feed(reconnecting(code = "version_mismatch"))).monitoringSummary(grace)
        assertEquals(0, refused.connected)
        assertEquals(1, refused.unreachable)
        assertTrue(refused.overlayDown)

        val dropped = listOf(feed(HostConnection.Connected), feed(HostConnection.NotReported)).monitoringSummary(grace)
        assertEquals(1, dropped.hosts)
        assertEquals(1, dropped.connected)
    }
}
