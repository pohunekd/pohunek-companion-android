package dev.pohunek.companion.core.domain.notify

import dev.pohunek.companion.core.domain.sessions.OwnerSession
import dev.pohunek.companion.core.domain.sessions.OwnerState
import dev.pohunek.companion.protocol.AgentActivity
import dev.pohunek.companion.protocol.BlockedKind
import dev.pohunek.companion.protocol.NotificationKind
import dev.pohunek.companion.protocol.SessionCapabilities
import dev.pohunek.companion.protocol.SessionInfo
import dev.pohunek.companion.protocol.SessionState
import dev.pohunek.companion.protocol.StateSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NeedsYouChannelTest {
    private fun session(kind: BlockedKind? = null, kinds: Set<NotificationKind> = emptySet()) = OwnerSession(
        info = SessionInfo(
            id = "s-1",
            capabilities = SessionCapabilities(resume = false, fork = false),
            agent = "claude",
            agentBase = "claude",
            cwd = "/work",
            pid = 1,
            cols = 80,
            rows = 24,
            state = SessionState.Running,
            stateSource = StateSource.Report,
            activity = if (kind == null) AgentActivity.Idle else AgentActivity.Blocked,
            blockedKind = kind,
            createdAt = "2026-01-01T09:00:00Z",
            updatedAt = "2026-01-01T10:00:00Z",
        ),
        ownerState = OwnerState.NeedsOwner,
        waitingSince = null,
        attentionKinds = kinds,
    )

    @Test
    fun `every kind maps to its own channel`() {
        assertEquals(NeedsYouChannel.Permission, needsYouChannel(session(BlockedKind.Permission)))
        assertEquals(NeedsYouChannel.Question, needsYouChannel(session(BlockedKind.Question)))
        assertEquals(NeedsYouChannel.Auth, needsYouChannel(session(BlockedKind.Auth)))
        assertEquals(NeedsYouChannel.Other, needsYouChannel(session(BlockedKind.Unspecified)))
    }

    @Test
    fun `a kind this build does not know maps to other`() {
        assertEquals(NeedsYouChannel.Other, needsYouChannel(session(BlockedKind.Unknown)))
    }

    @Test
    fun `an approval_required record maps to permission even without a kind`() {
        assertEquals(
            NeedsYouChannel.Permission,
            needsYouChannel(session(kinds = setOf(NotificationKind.ApprovalRequired))),
        )
    }

    @Test
    fun `a wait without a kind or a permission record maps to other`() {
        assertEquals(NeedsYouChannel.Other, needsYouChannel(session()))
        assertEquals(NeedsYouChannel.Other, needsYouChannel(session(kinds = setOf(NotificationKind.AgentBlocked))))
    }

    @Test
    fun `channel ids are stable and distinct`() {
        val ids = NeedsYouChannel.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(NeedsYouChannel.entries, ids.mapNotNull { NeedsYouChannel.fromId(it) })
        assertNull(NeedsYouChannel.fromId("needs_you"))
        assertNull(NeedsYouChannel.fromId(null))
    }
}
