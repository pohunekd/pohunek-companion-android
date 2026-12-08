package dev.pohunek.companion.core.domain.notify

import dev.pohunek.companion.core.domain.sessions.SessionKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class NeedsYouDecisionTest {
    private fun notice(
        sessionId: String,
        host: String = "a.example:1",
        waiting: String? = "2026-01-01T09:00:00Z",
        title: String = sessionId,
    ) = NeedsYouNotice(
        key = SessionKey(host, sessionId),
        waitingSince = waiting?.let(OffsetDateTime::parse),
        title = title,
        text = "$title on $host needs you",
        publicText = "A session needs you",
    )

    private val first = notice("one")
    private val second = notice("two")

    @Test
    fun `a session entering Needs you posts once`() {
        assertEquals(listOf(NeedsYouAction.Post(first)), needsYouChanges(listed = listOf(first), posted = emptyList()))
        assertEquals(emptyList<NeedsYouAction>(), needsYouChanges(listed = listOf(first), posted = listOf(first)))
    }

    @Test
    fun `a re-seed of the same wait neither alerts nor redraws`() {
        assertEquals(emptyList<NeedsYouAction>(), needsYouChanges(listed = listOf(first, second), posted = listOf(first, second)))
        // An unknown waiting time on either side is the same wait, because the owner was already told.
        assertEquals(emptyList<NeedsYouAction>(), needsYouChanges(listed = listOf(notice("one", waiting = null)), posted = listOf(first)))
        assertEquals(emptyList<NeedsYouAction>(), needsYouChanges(listed = listOf(first), posted = listOf(notice("one", waiting = null))))
    }

    @Test
    fun `a session leaving Needs you while its host is connected cancels`() {
        assertEquals(listOf(NeedsYouAction.Cancel(first.key)), needsYouChanges(listed = emptyList(), posted = listOf(first)))
        assertEquals(
            listOf(NeedsYouAction.Post(second), NeedsYouAction.Cancel(first.key)),
            needsYouChanges(listed = listOf(second), posted = listOf(first)),
        )
    }

    @Test
    fun `a host that is not connected keeps its posted notifications`() {
        val stale = needsYouChanges(listed = emptyList(), posted = listOf(first), staleHosts = setOf(first.key.host))
        assertEquals(emptyList<NeedsYouAction>(), stale)
        // The first seed after the reconnect cancels a wait that is over.
        assertEquals(
            listOf(NeedsYouAction.Cancel(first.key)),
            needsYouChanges(listed = emptyList(), posted = listOf(first), staleHosts = emptySet()),
        )
    }

    @Test
    fun `a host that is not connected posts nothing`() {
        assertEquals(
            emptyList<NeedsYouAction>(),
            needsYouChanges(listed = listOf(first), posted = emptyList(), staleHosts = setOf(first.key.host)),
        )
    }

    @Test
    fun `a new wait of the same session alerts again`() {
        val later = notice("one", waiting = "2026-01-01T10:00:00Z")
        assertEquals(listOf(NeedsYouAction.Post(later)), needsYouChanges(listed = listOf(later), posted = listOf(first)))
    }

    @Test
    fun `a changed name of the same wait updates silently`() {
        val renamed = notice("one", title = "new name")
        assertEquals(listOf(NeedsYouAction.Update(renamed)), needsYouChanges(listed = listOf(renamed), posted = listOf(first)))
    }

    @Test
    fun `a session whose terminal is open and visible is not posted and loses its notification`() {
        assertEquals(
            emptyList<NeedsYouAction>(),
            needsYouChanges(listed = listOf(first), posted = emptyList(), visible = setOf(first.key)),
        )
        assertEquals(
            listOf(NeedsYouAction.Cancel(first.key)),
            needsYouChanges(listed = listOf(first), posted = listOf(first), visible = setOf(first.key)),
        )
    }

    @Test
    fun `two daemons holding the same session id get one notification each`() {
        val otherHost = notice("one", host = "b.example:1")
        val actions = needsYouChanges(listed = listOf(first, otherHost), posted = listOf(first))
        assertEquals(listOf(NeedsYouAction.Post(otherHost)), actions)
        assertTrue(actions.single() is NeedsYouAction.Post)
    }
}
