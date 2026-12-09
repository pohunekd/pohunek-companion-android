package dev.pohunek.companion.core.domain.newsession

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class CreateResolutionTest {
    @Test
    fun `a found launch key reports the session it created`() {
        assertEquals(CreateResolution.Created("s-7"), resolveCreate(LaunchLookup.Found("s-7")))
    }

    @Test
    fun `an absent launch key reports that nothing was created`() {
        assertEquals(CreateResolution.NotCreated, resolveCreate(LaunchLookup.Absent))
    }

    @Test
    fun `a failed lookup leaves the outcome unknown with the cleaned text`() {
        assertEquals(CreateResolution.Unknown("the host is unreachable"), resolveCreate(LaunchLookup.Failed("the host is unreachable")))
    }

    @Test
    fun `only a lookup that found nothing reopens the form`() {
        assertTrue(CreateResolution.NotCreated.reopensForm)
        assertFalse(CreateResolution.Created("s-7").reopensForm)
        assertFalse(CreateResolution.Unknown("the host is unreachable").reopensForm)
    }

    @Test
    fun `a lookup inside the window asks again one interval later`() {
        assertEquals(1.seconds, nextLookup(Duration.ZERO, Duration.ZERO, 10.seconds, 1.seconds))
        assertEquals(5.seconds, nextLookup(4.seconds, 4.seconds, 10.seconds, 1.seconds))
    }

    @Test
    fun `the deadline attempt asks on the deadline instead of one interval early`() {
        assertEquals(10.seconds, nextLookup(9500.milliseconds, 9500.milliseconds, 10.seconds, 1.seconds))
        assertEquals(10.seconds, nextLookup(9.seconds, 9.seconds, 10.seconds, 4.seconds))
    }

    @Test
    fun `an attempt that ran past its next slot jumps to the deadline attempt`() {
        assertEquals(10.seconds, nextLookup(Duration.ZERO, 12.seconds, 10.seconds, 1.seconds))
    }

    @Test
    fun `a spent window does not ask again`() {
        assertNull(nextLookup(10.seconds, 10.seconds, 10.seconds, 1.seconds))
        assertNull(nextLookup(20.seconds, 20.seconds, 10.seconds, 1.seconds))
    }

    @Test
    fun `the schedule ends with a lookup on the deadline`() {
        val starts = mutableListOf<Duration>()
        var at = Duration.ZERO
        while (true) {
            starts += at
            at = nextLookup(at, at, 10.seconds, 3.seconds) ?: break
        }
        assertEquals(listOf(Duration.ZERO, 3.seconds, 6.seconds, 9.seconds, 10.seconds), starts)
    }
}
