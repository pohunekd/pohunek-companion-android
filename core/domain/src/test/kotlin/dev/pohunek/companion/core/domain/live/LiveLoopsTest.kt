package dev.pohunek.companion.core.domain.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLoopsTest {
    @Test
    fun `the loops stop only when the app is hidden and monitoring is off`() {
        assertFalse(liveLoopsRun(appVisible = false, monitoringOn = false))
    }

    @Test
    fun `a visible app runs the loops whatever the switch says`() {
        assertTrue(liveLoopsRun(appVisible = true, monitoringOn = false))
        assertTrue(liveLoopsRun(appVisible = true, monitoringOn = true))
    }

    @Test
    fun `monitoring runs the loops with the app hidden`() {
        assertTrue(liveLoopsRun(appVisible = false, monitoringOn = true))
    }
}
