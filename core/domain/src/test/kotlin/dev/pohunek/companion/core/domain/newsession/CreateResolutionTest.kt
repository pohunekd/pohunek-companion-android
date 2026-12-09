package dev.pohunek.companion.core.domain.newsession

import org.junit.Assert.assertEquals
import org.junit.Test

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
}
