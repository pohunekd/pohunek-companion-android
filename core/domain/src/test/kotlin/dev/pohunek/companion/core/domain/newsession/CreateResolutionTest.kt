package dev.pohunek.companion.core.domain.newsession

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun `a lookup inside the window waits the interval before it asks again`() {
        assertEquals(1.seconds, lookupWait(Duration.ZERO, 10.seconds, 1.seconds))
        assertEquals(1.seconds, lookupWait(4.seconds, 10.seconds, 1.seconds))
    }

    @Test
    fun `the last lookup of the window lands on the deadline instead of one interval early`() {
        assertEquals(500.milliseconds, lookupWait(9500.milliseconds, 10.seconds, 1.seconds))
        assertEquals(1.seconds, lookupWait(9.seconds, 10.seconds, 1.seconds))
    }

    @Test
    fun `a spent window does not wait again`() {
        assertNull(lookupWait(10.seconds, 10.seconds, 1.seconds))
        assertNull(lookupWait(20.seconds, 10.seconds, 1.seconds))
    }
}
