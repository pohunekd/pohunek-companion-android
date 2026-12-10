package dev.pohunek.companion.core.data.demo

import dev.pohunek.companion.protocol.AgentActivity
import dev.pohunek.companion.protocol.AgentErrorClass
import dev.pohunek.companion.protocol.SessionState
import dev.pohunek.companion.protocol.StateSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoSessionsTest {
    private val failedRow = "demo-bump-axum-0-8"

    @Test
    fun theFailedTurnRowCarriesTheReportedProviderError() {
        val failed = DemoSessions.find(DemoHosts.primary.route, failedRow)
        assertEquals(SessionState.Running, failed?.state)
        assertEquals(AgentActivity.Idle, failed?.activity)
        assertEquals(StateSource.OscProgress, failed?.stateSource)
        assertEquals(AgentErrorClass.RateLimit, failed?.agentError?.errorClass)
        assertEquals(1_793_523_780_000L, failed?.agentError?.atMs)
    }

    @Test
    fun onlyTheFailedRowCarriesAProviderError() {
        val carrying = DemoSessions.forHost(DemoHosts.primary.route)
            .filter { it.agentError != null }
            .map { it.id }
        assertEquals(listOf(failedRow), carrying)
    }

    @Test
    fun theFailedScreenSaysTheTurnFailed() {
        val screen = String(DemoScript.screen(DemoScreen.Failed), Charsets.UTF_8)
        assertTrue(screen, screen.startsWith("~ Showcase task failed (rate limit)"))
        assertTrue(screen, screen.endsWith("> \r\n"))
    }
}
