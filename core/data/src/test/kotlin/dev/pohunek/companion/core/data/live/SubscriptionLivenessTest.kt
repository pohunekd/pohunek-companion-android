package dev.pohunek.companion.core.data.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class SubscriptionLivenessTest {
    private val liveness = Liveness(interval = 10.seconds, timeout = 5.seconds, failures = 2, retry = 2.seconds)

    @Test
    fun `a heartbeat checks the subscription and bounds its silence`() {
        val checked = SubscriptionLiveness(15.seconds, liveness)
        assertEquals(20.seconds, checked.silenceBound)
        assertEquals(false, checked.probe)
    }

    @Test
    fun `a host without a heartbeat is left to the probe`() {
        val probed = SubscriptionLiveness(null, liveness)
        assertNull(probed.silenceBound)
        assertEquals(true, probed.probe)
    }
}
