package dev.pohunek.companion.core.data.layout

import dev.pohunek.companion.core.domain.layout.Edit
import dev.pohunek.companion.core.domain.layout.GroupFact
import dev.pohunek.companion.core.domain.layout.GroupOrigin
import dev.pohunek.companion.core.domain.layout.GroupValue
import dev.pohunek.companion.core.domain.layout.INBOX_ID
import dev.pohunek.companion.core.domain.layout.Item
import dev.pohunek.companion.core.domain.layout.Layout
import dev.pohunek.companion.core.domain.layout.LayoutView
import dev.pohunek.companion.core.domain.layout.Placement
import dev.pohunek.companion.core.domain.layout.StoredFilter
import dev.pohunek.companion.core.domain.sessions.SessionKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutCodecTest {
    private companion object {
        const val MAX_NAME = 64
    }

    private fun loaded(text: String): LayoutRead.Loaded = decoded(text) as? LayoutRead.Loaded ?: error("unreadable: ${decoded(text)}")

    private fun decoded(text: String) = LayoutCodec.decode(text)

    private fun <V, E> Edit<V, E>.layout(): Layout = (this as? Edit.Done)?.layout ?: error("refused: $this")

    private fun sample(): Layout {
        val seeded = Layout.default().reconcile("127.0.0.1:1", listOf("a", "b", "c").map { SessionKey("127.0.0.1:1", it) }).layout
        val grouped = seeded.createGroup("Builds", MAX_NAME).layout()
        return grouped
            .moveSession(SessionKey("127.0.0.1:1", "b"), "g1", Placement.End, manual = true).layout()
            .setGroupCollapsed(INBOX_ID, true).layout()
            .moveSession(SessionKey("127.0.0.1:1", "c"), "g1", Placement.End, manual = true).layout()
            .withMigrated("127.0.0.1:1")
            .withView(LayoutView.BY_STATE)
            .setCollapsed("working", true).layout()
            .withFilter(
                LayoutView.BY_STATE,
                StoredFilter(states = listOf("working", "runtime-problem"), projectLabel = "p", host = "127.0.0.1:1", unfolded = true),
            )
    }

    @Test
    fun `a layout survives a round trip with groups order collapse and manual flags`() {
        val layout = sample()
        val read = loaded(LayoutCodec.encode(layout))
        assertEquals(layout, read.layout)
        assertFalse(read.repaired)
    }

    @Test
    fun `only a learned group stores its origin and a file without it reads as created`() {
        val synced = Layout.default().reconcile("h", listOf(SessionKey("h", "a"))).layout
            .createGroup("Mine", MAX_NAME).layout()
            .applyGroupValues(listOf(GroupFact(SessionKey("h", "a"), GroupValue.Present("Night shift"), external = false)), false).layout
        val text = LayoutCodec.encode(synced)
        assertEquals(1, Regex("\"origin\":\"learned\"").findAll(text).count())
        assertFalse(text.contains("\"created\""))
        val read = loaded(text).layout
        assertEquals(synced, read)
        assertEquals(listOf(GroupOrigin.Created, GroupOrigin.Created, GroupOrigin.Learned), read.orderedGroups().map { it.origin })
        assertTrue(decoded("{\"version\":1,\"groups\":[{\"id\":\"inbox\",\"name\":\"Inbox\",\"order\":\"n\",\"origin\":\"bogus\"}]}") is LayoutRead.Unreadable)
    }

    @Test
    fun `the file uses the schema field names and leaves out defaults`() {
        val text = LayoutCodec.encode(sample())
        val names = listOf(
            "\"version\":2",
            "\"migrated_hosts\":[\"127.0.0.1:1\"]",
            "\"session_id\":\"a\"",
            "\"project_label\"",
            "\"collapsed\":true",
            "\"collapsed_sections\":{\"by-state\":[\"working\"]}",
            "\"manual\":true",
        )
        for (name in names) {
            assertTrue(name, name in text)
        }
        assertFalse("\"no_project\"" in text)
        assertFalse("\"manual\":false" in text)
    }

    @Test
    fun `a file that is not valid is unreadable with a reason`() {
        val inbox = """{"id":"inbox","name":"Inbox","order":"n"}"""
        val invalid = listOf(
            "",
            "not json",
            """{"version":1,"unknown":true}""",
            """{"version":3}""",
            """{"version":0}""",
            """{"version":1,"groups":[$inbox,$inbox]}""",
            """{"version":1,"groups":[$inbox],"items":[{"host":"h","session_id":"s","group":"nope","order":"n"}]}""",
        )
        for (text in invalid) assertTrue(text, decoded(text) is LayoutRead.Unreadable)
    }

    @Test
    fun `a local placement stored in the file still wins over the key after a reload`() {
        val seeded = Layout.default().reconcile("h", listOf(SessionKey("h", "s"))).layout
        val grouped = seeded.createGroup("Later", MAX_NAME).layout()
        val local = grouped.moveSession(SessionKey("h", "s"), "g1", Placement.End, manual = true).layout()
        val read = loaded(LayoutCodec.encode(local)).layout
        assertTrue(read.items.single().manual)

        val sync = read.applyGroupValues(listOf(GroupFact(SessionKey("h", "s"), GroupValue.Present("Reviews"), external = false)), true)
        assertEquals(local.items, sync.layout.items)
        assertEquals(listOf(SessionKey("h", "s")), sync.keptLocal)
        assertTrue(sync.layout.groups.none { it.name == "Reviews" })
    }

    @Test
    fun `a version 1 file loads with no migrated host and is written back as version 2`() {
        val read = loaded(
            """{"version":1,"groups":[{"id":"g1","name":"Work","order":"n","collapsed":true}],""" +
                """"items":[{"host":"h","session_id":"s","group":"g1","order":"n","manual":true}]}""",
        )
        assertTrue(read.layout.migratedHosts.isEmpty())
        assertEquals(listOf(Item(SessionKey("h", "s"), "g1", "n", manual = true)), read.layout.items)
        val text = LayoutCodec.encode(read.layout)
        assertTrue("\"version\":2" in text)
        assertFalse("migrated_hosts\":[\"" in text)
        assertEquals(read.layout, loaded(text).layout)
    }

    @Test
    fun `migrated hosts are stored once each`() {
        val layout = Layout.default().withMigrated("h1").withMigrated("h2").withMigrated("h1")
        assertEquals(listOf("h1", "h2"), layout.migratedHosts)
        val read = loaded(LayoutCodec.encode(layout)).layout
        assertEquals(listOf("h1", "h2"), read.migratedHosts)
    }

    @Test
    fun `a file without Inbox is repaired and then needs saving`() {
        val read = loaded("""{"version":1,"groups":[{"id":"g1","name":"Work","order":"n"}]}""")
        assertTrue(read.repaired)
        assertEquals(listOf(INBOX_ID, "g1"), read.layout.orderedGroups().map { it.id })
    }
}
