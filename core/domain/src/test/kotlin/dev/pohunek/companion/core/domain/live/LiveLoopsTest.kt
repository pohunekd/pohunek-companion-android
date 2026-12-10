package dev.pohunek.companion.core.domain.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLoopsTest {
    @Test
    fun `the loops stop only when the app is hidden and monitoring is off`() {
        assertFalse(liveLoopsRun(appVisible = false, monitoringOn = false, configAccepted = true))
    }

    @Test
    fun `a visible app runs the loops whatever the switch says`() {
        assertTrue(liveLoopsRun(appVisible = true, monitoringOn = false, configAccepted = true))
        assertTrue(liveLoopsRun(appVisible = true, monitoringOn = true, configAccepted = true))
    }

    @Test
    fun `monitoring runs the loops with the app hidden`() {
        assertTrue(liveLoopsRun(appVisible = false, monitoringOn = true, configAccepted = true))
    }

    @Test
    fun `the loops wait for an accepted configuration`() {
        assertFalse(liveLoopsRun(appVisible = true, monitoringOn = false, configAccepted = false))
        assertFalse(liveLoopsRun(appVisible = false, monitoringOn = true, configAccepted = false))
        assertFalse(liveLoopsRun(appVisible = true, monitoringOn = true, configAccepted = false))
    }

    @Test
    fun `the demo loops run only while the demo is active and the app is visible`() {
        assertTrue(demoLoopsRun(appVisible = true, inDemo = true, configAccepted = true))
        assertFalse(demoLoopsRun(appVisible = false, inDemo = true, configAccepted = true))
        assertFalse(demoLoopsRun(appVisible = true, inDemo = false, configAccepted = true))
        assertFalse(demoLoopsRun(appVisible = false, inDemo = false, configAccepted = true))
    }

    @Test
    fun `the demo loops wait for an accepted configuration`() {
        assertFalse(demoLoopsRun(appVisible = true, inDemo = true, configAccepted = false))
    }
}
