package dev.pohunek.companion.core.domain.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLoopsTest {
    @Test
    fun `a visible app runs the loops whatever the switch says`() {
        assertEquals(LiveMode.Foreground, liveLoopsMode(appVisible = true, monitoringOn = false, configAccepted = true))
        assertEquals(LiveMode.Foreground, liveLoopsMode(appVisible = true, monitoringOn = true, configAccepted = true))
    }

    @Test
    fun `a hidden app runs the loops only while monitoring is on`() {
        assertEquals(LiveMode.Background, liveLoopsMode(appVisible = false, monitoringOn = true, configAccepted = true))
        assertNull(liveLoopsMode(appVisible = false, monitoringOn = false, configAccepted = true))
    }

    @Test
    fun `the loops wait for an accepted configuration`() {
        for (visible in listOf(true, false)) {
            for (monitoring in listOf(true, false)) {
                assertNull(
                    "visible=$visible monitoring=$monitoring",
                    liveLoopsMode(appVisible = visible, monitoringOn = monitoring, configAccepted = false),
                )
            }
        }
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

    @Test
    fun `the real and the demo loops never run together`() {
        for (visible in listOf(true, false)) {
            for (combination in combinations()) {
                val (monitoring, inDemo, accepted) = combination
                val real = liveLoopsMode(visible && !inDemo, monitoring && !inDemo, accepted) != null
                val demo = demoLoopsRun(visible, inDemo, accepted)
                assertFalse("visible=$visible monitoring=$monitoring inDemo=$inDemo accepted=$accepted", real && demo)
            }
        }
    }

    private fun combinations(): List<Triple<Boolean, Boolean, Boolean>> = buildList {
        for (monitoring in listOf(true, false)) {
            for (inDemo in listOf(true, false)) {
                for (accepted in listOf(true, false)) add(Triple(monitoring, inDemo, accepted))
            }
        }
    }
}
