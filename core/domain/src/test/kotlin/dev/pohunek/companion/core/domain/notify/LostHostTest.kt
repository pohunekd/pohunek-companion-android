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
    private fun lostFor(route: String, duration: Duration, reached: Boolean = true): MonitoredHost {
        val downSince = clock.markNow()
        clock += duration
        return MonitoredHost(route, "host $route", downSince.elapsedNow(), reached)
    }

    @Test
    fun `a host posts once it stays unreachable for the threshold`() {
        val short = lostFor("a", threshold - 1.seconds)
        assertTrue(lostHostChanges(listOf(short), emptySet(), threshold).isEmpty())

        val due = lostFor("a", threshold)
        assertEquals(listOf(LostHostAction.Post(due)), lostHostChanges(listOf(due), emptySet(), threshold))
    }

    @Test
    fun `a host the owner was told about posts nothing while it stays down`() {
        val due = lostFor("a", threshold + 1.minutes)
        assertTrue(lostHostChanges(listOf(due), setOf("a"), threshold).isEmpty())
    }

    @Test
    fun `a host that comes back and drops again posts again`() {
        val down = lostFor("a", threshold)
        val back = down.copy(downFor = null)
        assertEquals(listOf(LostHostAction.Cancel("a")), lostHostChanges(listOf(back), setOf("a"), threshold))
        assertEquals(emptySet<String>(), lostHostTold(setOf("a"), lostHostChanges(listOf(back), setOf("a"), threshold)))

        val again = lostFor("a", threshold)
        assertEquals(listOf(LostHostAction.Post(again)), lostHostChanges(listOf(again), emptySet(), threshold))
    }

    @Test
    fun `a host that was never reached posts nothing`() {
        val never = lostFor("a", threshold + 1.minutes, reached = false)
        assertTrue(lostHostChanges(listOf(never), emptySet(), threshold).isEmpty())
    }

    @Test
    fun `a host monitoring no longer follows loses its notification`() {
        assertEquals(listOf(LostHostAction.Cancel("a")), lostHostChanges(emptyList(), setOf("a"), threshold))
    }

    @Test
    fun `what the owner was told follows the actions of a pass`() {
        val first = lostFor("a", threshold)
        val second = lostFor("b", threshold)
        val posted = lostHostChanges(listOf(first, second), emptySet(), threshold)
        assertEquals(setOf("a", "b"), lostHostTold(emptySet(), posted))

        val back = second.copy(downFor = null)
        val next = lostHostChanges(listOf(first, back), setOf("a", "b"), threshold)
        assertEquals(listOf(LostHostAction.Cancel("b")), next)
        assertEquals(setOf("a"), lostHostTold(setOf("a", "b"), next))
    }
}
