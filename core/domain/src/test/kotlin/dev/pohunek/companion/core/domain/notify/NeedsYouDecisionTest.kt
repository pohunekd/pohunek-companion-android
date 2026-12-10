package dev.pohunek.companion.core.domain.notify

import dev.pohunek.companion.core.domain.sessions.SessionKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class NeedsYouDecisionTest {
    private fun notice(
        sessionId: String,
        host: String = "a.example:1",
        waiting: String? = "2026-01-01T09:00:00Z",
        title: String = sessionId,
        channel: NeedsYouChannel? = NeedsYouChannel.Other,
    ) = NeedsYouNotice(
        key = SessionKey(host, sessionId),
        waitingSince = waiting?.let(OffsetDateTime::parse),
        title = title,
        text = "$title on $host needs you",
        channel = channel,
    )

    private val first = notice("one")
    private val second = notice("two")

    @Test
    fun `a wait whose kind changed moves to the other channel without reposting`() {
        val permission = notice("one", channel = NeedsYouChannel.Permission)
        val question = notice("one", channel = NeedsYouChannel.Question)
        assertEquals(
            listOf(NeedsYouAction.Move(question, NeedsYouChannel.Permission)),
            needsYouChanges(listed = listOf(question), posted = listOf(permission)),
        )
        // A notification of the old single channel moves too, so the upgrade migrates it silently.
        assertEquals(
            listOf(NeedsYouAction.Move(question, null)),
            needsYouChanges(listed = listOf(question), posted = listOf(permission.copy(channel = null))),
        )
    }

    @Test
    fun `a move alerts only towards a channel that is louder than the one left`() {
        val loudness = mapOf(NeedsYouChannel.Permission to 4, NeedsYouChannel.Question to 2)
        val importance: (NeedsYouChannel?) -> Int = { loudness[it] ?: 0 }
        fun move(from: NeedsYouChannel?, to: NeedsYouChannel) =
            NeedsYouAction.Move(notice("one", channel = to), from).alertsOnMove(importance)

        // The owner silenced questions, so a question that turns into a permission prompt rings once.
        assertTrue(move(NeedsYouChannel.Question, NeedsYouChannel.Permission))
        assertFalse(move(NeedsYouChannel.Permission, NeedsYouChannel.Question))
        assertFalse(move(NeedsYouChannel.Permission, NeedsYouChannel.Auth))
        // The migration of the single channel of #353 never rings, whatever the kind channels are set to.
        assertFalse(move(null, NeedsYouChannel.Permission))
    }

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
    }

    @Test
    fun `a dismissed notification is not posted again for the same wait`() {
        val told = needsYouTold(listed = listOf(first, second), active = listOf(second), told = listOf(first, second))
        assertEquals(setOf(first.key, second.key), told.mapTo(HashSet()) { it.key })
        assertEquals(emptyList<NeedsYouAction>(), needsYouChanges(listed = listOf(first, second), posted = told))
    }

    @Test
    fun `a dismissed notification comes back when its session waits anew or stops waiting`() {
        val later = notice("one", waiting = "2026-01-01T10:00:00Z")
        val renewed = needsYouTold(listed = listOf(later), active = emptyList(), told = listOf(first))
        assertEquals(emptyList<NeedsYouNotice>(), renewed)
        assertEquals(listOf(NeedsYouAction.Post(later)), needsYouChanges(listed = listOf(later), posted = renewed))
        // A session that is gone is forgotten, so it posts again when it starts waiting later.
        assertEquals(emptyList<NeedsYouNotice>(), needsYouTold(listed = emptyList(), active = emptyList(), told = listOf(first)))
    }

    @Test
    fun `a dismissed notification survives its host going away`() {
        val away = needsYouTold(listed = emptyList(), active = emptyList(), told = listOf(first), staleHosts = setOf(first.key.host))
        assertEquals(listOf(first), away)
        // The first seed after the reconnect finds the same wait, so the owner is not told again.
        val back = needsYouTold(listed = listOf(first), active = emptyList(), told = away)
        assertEquals(listOf(first), back)
        assertEquals(emptyList<NeedsYouAction>(), needsYouChanges(listed = listOf(first), posted = back))
        // A later wait of the session alerts again, and a wait that is over is forgotten.
        val later = notice("one", waiting = "2026-01-01T10:00:00Z")
        assertEquals(emptyList<NeedsYouNotice>(), needsYouTold(listed = listOf(later), active = emptyList(), told = back))
        assertEquals(emptyList<NeedsYouNotice>(), needsYouTold(listed = emptyList(), active = emptyList(), told = back))
    }

    @Test
    fun `a wait hidden by the open terminal comes back silently and only once`() {
        // Cancelling for the open terminal remembers the wait, so leaving it restores the notification without an alert.
        val hidden = needsYouHushed(listOf(first), listOf(NeedsYouAction.Cancel(first.key)), visible = setOf(first.key), active = listOf(first))
        assertEquals(setOf(first.key), hidden)
        assertEquals(listOf(NeedsYouAction.Restore(first)), needsYouChanges(listed = listOf(first), posted = emptyList(), hushed = hidden))
        assertEquals(
            emptySet<SessionKey>(),
            needsYouHushed(listOf(first), listOf(NeedsYouAction.Restore(first)), visible = emptySet(), active = emptyList(), hushed = hidden),
        )
        assertEquals(emptyList<NeedsYouAction>(), needsYouChanges(listed = listOf(first), posted = listOf(first), hushed = emptySet()))
    }

    @Test
    fun `a dismissed wait stays dismissed when the owner opens its terminal`() {
        // The notification is gone from the phone, so the cancel of a visible session has nothing to hide and nothing to restore.
        val remembered = needsYouTold(listed = listOf(first), active = emptyList(), told = listOf(first))
        val actions = needsYouChanges(listed = listOf(first), posted = remembered, visible = setOf(first.key))
        val after = needsYouRemembered(remembered, actions, visible = setOf(first.key), active = emptyList())
        assertEquals(listOf(first), after)
        assertEquals(emptySet<SessionKey>(), needsYouHushed(listOf(first), actions, visible = setOf(first.key), active = emptyList()))
        // The terminal closes: the wait is still told, so it is neither posted nor restored.
        assertEquals(emptyList<NeedsYouAction>(), needsYouChanges(listed = listOf(first), posted = after))
    }

    @Test
    fun `a hidden wait survives its host going away and comes back silently`() {
        val hidden = needsYouHushed(listOf(first), listOf(NeedsYouAction.Cancel(first.key)), visible = setOf(first.key), active = listOf(first))
        // The overlay drops while the terminal stays open: its facts are out of date, not the wait.
        val away =
            needsYouHushed(emptyList(), emptyList(), visible = setOf(first.key), active = emptyList(), staleHosts = setOf(first.key.host), hushed = hidden)
        assertEquals(setOf(first.key), away)
        assertEquals(listOf(NeedsYouAction.Restore(first)), needsYouChanges(listed = listOf(first), posted = emptyList(), hushed = away))
    }

    @Test
    fun `a hidden wait that stops waiting is forgotten`() {
        val hidden = needsYouHushed(listOf(first), listOf(NeedsYouAction.Cancel(first.key)), visible = setOf(first.key), active = listOf(first))
        assertEquals(
            emptySet<SessionKey>(),
            needsYouHushed(emptyList(), emptyList(), visible = emptySet(), active = emptyList(), hushed = hidden),
        )
        // A wait cancelled because the session stopped waiting is no hidden notification, so it posts with an alert next time.
        assertEquals(
            emptySet<SessionKey>(),
            needsYouHushed(listOf(first), listOf(NeedsYouAction.Cancel(first.key)), visible = emptySet(), active = listOf(first)),
        )
    }

    @Test
    fun `what was told about follows the applied actions`() {
        assertEquals(listOf(first), needsYouRemembered(emptyList(), listOf(NeedsYouAction.Post(first))))
        assertEquals(listOf(first), needsYouRemembered(emptyList(), listOf(NeedsYouAction.Restore(first))))
        assertEquals(listOf(second), needsYouRemembered(listOf(first, second), listOf(NeedsYouAction.Cancel(first.key))))
        val renamed = notice("one", title = "new name")
        assertEquals(listOf(renamed), needsYouRemembered(listOf(first), listOf(NeedsYouAction.Update(renamed))))
    }
}
