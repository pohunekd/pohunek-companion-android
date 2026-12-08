package dev.pohunek.companion.core.domain.sessions

import dev.pohunek.companion.protocol.DaemonEvent
import dev.pohunek.companion.protocol.SessionCapabilities
import dev.pohunek.companion.protocol.SessionInfo
import dev.pohunek.companion.protocol.SessionState
import dev.pohunek.companion.protocol.StateSource
import dev.pohunek.companion.protocol.SubscriptionChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class SessionStoreTest {
    private val store = SessionStore("host-a", TestTimeSource(), 300.seconds)

    private fun session(
        id: String,
        updatedAt: String = "2026-01-01T10:00:00Z",
        name: String? = null,
        projectId: String? = null,
        projectLabel: String? = null,
        agent: String = "shell",
        agentDisplayName: String? = null,
    ) = SessionInfo(
        id = id,
        capabilities = SessionCapabilities(resume = false, fork = false),
        name = name,
        agent = agent,
        agentDisplayName = agentDisplayName,
        agentBase = "shell",
        cwd = "/work",
        pid = 1,
        cols = 80,
        rows = 24,
        state = SessionState.Running,
        stateSource = StateSource.Process,
        projectId = projectId,
        projectLabel = projectLabel,
        createdAt = "2026-01-01T09:00:00Z",
        updatedAt = updatedAt,
    )

    private fun names() = store.sessions().values.map { it.name }

    @Test
    fun `an event keeps the stored profile label of the same agent and a live label wins`() {
        store.applySeed(listOf(session("s-1", agent = "reviewer", agentDisplayName = "PR reviewer")), emptyList())
        store.applyEvent(DaemonEvent.SessionUpdated(session("s-1", "2026-01-01T10:00:05Z", agent = "reviewer")))
        assertEquals("PR reviewer", store.session("s-1")?.agentDisplayName)

        store.applyEvent(DaemonEvent.SessionUpdated(session("s-1", "2026-01-01T10:00:06Z", agent = "reviewer", agentDisplayName = "Reviewer 2")))
        assertEquals("Reviewer 2", store.session("s-1")?.agentDisplayName)

        store.applyEvent(DaemonEvent.SessionUpdated(session("s-1", "2026-01-01T10:00:07Z", agent = "other")))
        assertNull(store.session("s-1")?.agentDisplayName)
    }

    @Test
    fun `seed then create update and remove`() {
        val change = store.applySeed(listOf(session("s-1", name = "one")), emptyList())
        assertEquals(SeedChange(added = 1), change)

        assertEquals(EventOutcome.Applied, store.applyEvent(DaemonEvent.SessionCreated(session("s-2", name = "two"))))
        assertEquals(listOf<String?>("one", "two"), names())

        store.applyEvent(DaemonEvent.SessionUpdated(session("s-1", "2026-01-01T10:00:05Z", name = "renamed")))
        assertEquals("renamed", store.session("s-1")?.name)

        assertEquals(EventOutcome.Applied, store.applyEvent(DaemonEvent.SessionRemoved(session("s-2"))))
        assertEquals(listOf<String?>("renamed"), names())
        assertEquals(
            EventOutcome.Ignored(IgnoreReason.UnknownSession),
            store.applyEvent(DaemonEvent.SessionRemoved(session("s-2"))),
        )

        val report = store.takeReport()
        assertEquals(1, report.seeds)
        assertEquals(mapOf("session_created" to 1, "session_updated" to 1, "session_removed" to 1), report.applied)
        assertEquals(mapOf(("session_removed" to IgnoreReason.UnknownSession) to 1), report.ignored)
        assertEquals(ReconcileReport(), store.report())
    }

    @Test
    fun `an older snapshot is ignored and an equal or newer one applied`() {
        store.applySeed(listOf(session("s-1", "2026-01-01T10:00:10Z", name = "current")), emptyList())

        val stale = store.applyEvent(DaemonEvent.SessionUpdated(session("s-1", "2026-01-01T10:00:09.999999999Z", name = "stale")))
        assertEquals(EventOutcome.Ignored(IgnoreReason.StaleSnapshot), stale)
        assertEquals("current", store.session("s-1")?.name)

        store.applyEvent(DaemonEvent.SessionStopped(session("s-1", "2026-01-01T10:00:10Z", name = "same-time")))
        assertEquals("same-time", store.session("s-1")?.name)
        // The offset is part of the instant: 12:00:20+02:00 is 10:00:20Z.
        store.applyEvent(DaemonEvent.SessionUpdated(session("s-1", "2026-01-01T12:00:20+02:00", name = "offset")))
        assertEquals("offset", store.session("s-1")?.name)
    }

    @Test
    fun `an unparseable timestamp is applied and counted`() {
        store.applySeed(listOf(session("s-1", "2026-01-01T10:00:10Z", name = "current")), emptyList())
        store.applyEvent(DaemonEvent.SessionUpdated(session("s-1", "garbage", name = "unordered")))
        assertEquals("unordered", store.session("s-1")?.name)
        assertEquals(1, store.report().unorderedSnapshots)
    }

    @Test
    fun `an update for a session the store does not hold is ignored`() {
        store.applySeed(emptyList(), emptyList())
        assertEquals(
            EventOutcome.Ignored(IgnoreReason.UnknownSession),
            store.applyEvent(DaemonEvent.SessionRuntimeLost(session("s-9"))),
        )
        assertEquals(EventOutcome.Ignored(IgnoreReason.NotModelled), store.applyEvent(DaemonEvent.Unknown("session_future_thing")))
        assertEquals(
            EventOutcome.Ignored(IgnoreReason.MalformedPayload),
            store.applyEvent(DaemonEvent.Malformed("session_updated", "no session")),
        )
        assertEquals(emptyMap<SessionKey, SessionInfo>(), store.sessions())
    }

    @Test
    fun `a heartbeat and a lag notice are modelled events that change nothing`() {
        store.applySeed(listOf(session("s-1", name = "one")), emptyList())
        assertEquals(EventOutcome.Ignored(IgnoreReason.NoStoreState), store.applyEvent(DaemonEvent.Heartbeat))
        assertEquals(
            EventOutcome.Ignored(IgnoreReason.NoStoreState),
            store.applyEvent(DaemonEvent.SubscriptionLagged(SubscriptionChannel.Session, 7)),
        )
        assertEquals(listOf<String?>("one"), names())
        assertEquals(mapOf(("heartbeat" to IgnoreReason.NoStoreState) to 1, ("subscription_lagged" to IgnoreReason.NoStoreState) to 1), store.report().ignored)
    }

    @Test
    fun `a re-seed that drops a session reports it removed`() {
        store.applySeed(listOf(session("s-1"), session("s-2"), session("s-3", name = "old")), emptyList())
        val change = store.applySeed(listOf(session("s-1"), session("s-3", name = "new"), session("s-4")), emptyList())
        assertEquals(SeedChange(added = 1, removed = 1, changed = 1), change)
        assertNull(store.session("s-2"))
        assertEquals(setOf("s-1", "s-3", "s-4"), store.sessions().keys.map { it.sessionId }.toSet())
    }

    @Test
    fun `a re-seed that differs only in activity timestamps and state source reports nothing`() {
        store.applySeed(listOf(session("s-1")), emptyList())
        val noisy = session("s-1", "2026-01-01T10:05:00Z").copy(nativeLastActivityAt = "2026-01-01T10:04:00Z", stateSource = StateSource.Screen)
        assertEquals(SeedChange(), store.applySeed(listOf(noisy), emptyList()))
        assertEquals("2026-01-01T10:05:00Z", store.session("s-1")?.updatedAt)
    }

    @Test
    fun `the project label survives an update without one`() {
        store.applySeed(listOf(session("s-1", projectId = "p-1", projectLabel = "proj")), emptyList())
        store.applyEvent(DaemonEvent.SessionUpdated(session("s-1", "2026-01-01T10:00:05Z", projectId = "p-1")))
        assertEquals("proj", store.session("s-1")?.projectLabel)
        assertEquals("proj", store.projectLabel("p-1"))

        // The seed carries the label while events omit it, so that difference alone is not a change.
        assertEquals(SeedChange(), store.applySeed(listOf(session("s-1", "2026-01-01T10:00:05Z", projectId = "p-1", projectLabel = "proj")), emptyList()))
        val relabelled = session("s-1", "2026-01-01T10:00:05Z", projectId = "p-1", projectLabel = "other")
        assertEquals(SeedChange(changed = 1), store.applySeed(listOf(relabelled), emptyList()))
    }

    @Test
    fun `a session created in a seeded project gets its label and one in an unseeded project asks for a seed`() {
        store.applySeed(listOf(session("s-1", projectId = "p-1", projectLabel = "proj"), session("s-2", projectId = "p-3")), emptyList())
        store.applyEvent(DaemonEvent.SessionCreated(session("s-4", "2026-01-01T10:00:05Z", projectId = "p-1")))
        assertEquals("proj", store.session("s-4")?.projectLabel)
        assertFalse(store.hasUnseededProject())

        store.applyEvent(DaemonEvent.SessionCreated(session("s-5", "2026-01-01T10:00:06Z", projectId = "p-new")))
        assertNull(store.session("s-5")?.projectLabel)
        assertTrue(store.hasUnseededProject())

        store.applySeed(listOf(session("s-5", projectId = "p-new", projectLabel = "fresh")), emptyList())
        assertFalse(store.hasUnseededProject())
    }

    @Test
    fun `sessions of different hosts have different keys`() {
        val other = SessionStore("host-b", TestTimeSource(), 300.seconds)
        store.applySeed(listOf(session("s-1")), emptyList())
        other.applySeed(listOf(session("s-1")), emptyList())
        assertEquals(setOf(SessionKey("host-a", "s-1")), store.sessions().keys)
        assertEquals(setOf(SessionKey("host-b", "s-1")), other.sessions().keys)
    }
}
