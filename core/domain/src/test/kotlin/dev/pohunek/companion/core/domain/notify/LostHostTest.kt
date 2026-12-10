package dev.pohunek.companion.core.domain.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class LostHostTest {
    private val clock = TestTimeSource()
    private val threshold = 5.minutes

    /** A host monitoring stopped reaching [duration] ago, measured on the virtual clock. */
    private fun lostFor(route: String, duration: Duration): MonitoredHost {
        val downSince = clock.markNow()
        clock += duration
        return MonitoredHost(route, "host $route", HostReach.Unreachable(downSince.elapsedNow()))
    }

    private fun reachable(route: String): MonitoredHost = MonitoredHost(route, "host $route", HostReach.Reachable)

    private fun unknown(route: String): MonitoredHost = MonitoredHost(route, "host $route", HostReach.Unknown)

    private fun toldOf(vararg hosts: MonitoredHost): Map<String, String> = hosts.associate { it.route to it.title }

    @Test
    fun `a host posts once it stays unreachable for the threshold`() {
        val short = lostFor("a", threshold - 1.seconds)
        assertTrue(lostHostChanges(listOf(short), emptyMap(), threshold).isEmpty())

        val due = lostFor("a", threshold)
        assertEquals(listOf(LostHostAction.Post(due)), lostHostChanges(listOf(due), emptyMap(), threshold))
    }

    @Test
    fun `a host the owner was told about posts nothing while it stays down`() {
        val due = lostFor("a", threshold + 1.minutes)
        assertTrue(lostHostChanges(listOf(due), toldOf(due), threshold).isEmpty())

        // Below the threshold the notification stays too: the owner was told, and the host is not back.
        val told = toldOf(due)
        val short = MonitoredHost("a", due.title, HostReach.Unreachable(threshold - 1.seconds))
        assertTrue(lostHostChanges(listOf(short), told, threshold).isEmpty())
    }

    @Test
    fun `a host the session list calls something else posts once more`() {
        val due = lostFor("a", threshold + 1.minutes)
        val renamed = due.copy(title = "host b")
        assertEquals(listOf(LostHostAction.Post(renamed)), lostHostChanges(listOf(renamed), toldOf(due), threshold))
    }

    @Test
    fun `a host that comes back and drops again posts again`() {
        val down = lostFor("a", threshold)
        val back = reachable("a")
        assertEquals(listOf(LostHostAction.Cancel("a")), lostHostChanges(listOf(back), toldOf(down), threshold))
        assertEquals(emptyMap<String, String>(), lostHostTold(toldOf(down), lostHostChanges(listOf(back), toldOf(down), threshold)))

        val again = lostFor("a", threshold)
        assertEquals(listOf(LostHostAction.Post(again)), lostHostChanges(listOf(again), emptyMap(), threshold))
    }

    @Test
    fun `a host the app did not reach since it started posts nothing and keeps what was told`() {
        val due = lostFor("a", threshold)
        assertTrue(lostHostChanges(listOf(unknown("a")), emptyMap(), threshold).isEmpty())
        assertTrue(lostHostChanges(listOf(unknown("a")), toldOf(due), threshold).isEmpty())
    }

    @Test
    fun `a host monitoring no longer follows loses its notification`() {
        val due = lostFor("a", threshold)
        assertEquals(listOf(LostHostAction.Cancel("a")), lostHostChanges(emptyList(), toldOf(due), threshold))
    }

    @Test
    fun `what the owner was told follows the actions of a pass`() {
        val first = lostFor("a", threshold)
        val second = lostFor("b", threshold)
        val posted = lostHostChanges(listOf(first, second), emptyMap(), threshold)
        assertEquals(toldOf(first, second), lostHostTold(emptyMap(), posted))

        val back = reachable("b")
        val next = lostHostChanges(listOf(first, back), toldOf(first, second), threshold)
        assertEquals(listOf(LostHostAction.Cancel("b")), next)
        assertEquals(toldOf(first), lostHostTold(toldOf(first, second), next))
    }
}
