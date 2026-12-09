package dev.pohunek.companion.core.data.hosts

import dev.pohunek.companion.core.domain.hosts.ConfiguredHost
import dev.pohunek.companion.protocol.HostRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostsCodecTest {
    private fun loaded(text: String): HostsLoad.Loaded = HostsCodec.decode(text) as? HostsLoad.Loaded ?: error("unreadable: ${HostsCodec.decode(text)}")

    private fun host(route: String) = ConfiguredHost(HostRoute.parse(route), null)

    /** A removal marker survives the write, so the next load still knows the route was removed. */
    @Test
    fun `the removed routes are written with the hosts and read back`() {
        val text = HostsCodec.encode(listOf(host("127.0.0.1:1")), setOf("127.0.0.1:2"))
        val load = loaded(text)
        assertEquals(listOf(host("127.0.0.1:1")), load.hosts)
        assertEquals(setOf("127.0.0.1:2"), load.removed)
    }

    /** Adding the route again clears its marker in the same write that configures it. */
    @Test
    fun `a configured route is never a removed one`() {
        val text = """{"version":2,"hosts":[{"route":"127.0.0.1:1"}],"removed":["127.0.0.1:1"]}"""
        assertEquals(emptySet<String>(), loaded(text).removed)
    }

    /** The common case keeps the shape a build without the removal list reads. */
    @Test
    fun `a file without removals carries no removal list`() {
        val text = HostsCodec.encode(listOf(host("127.0.0.1:1")), emptySet())
        assertTrue("removed" !in text)
        assertEquals(emptySet<String>(), loaded(text).removed)
    }

    @Test
    fun `a version 1 file lists hosts and marks nothing removed`() {
        val load = loaded("""{"version":1,"hosts":[{"route":"127.0.0.1:1","label":"Work"}]}""")
        assertEquals(listOf(ConfiguredHost(HostRoute.parse("127.0.0.1:1"), "Work")), load.hosts)
        assertEquals(emptySet<String>(), load.removed)
    }

    @Test
    fun `a version 1 file that carries a removal list is unreadable`() {
        assertTrue(HostsCodec.decode("""{"version":1,"hosts":[],"removed":["127.0.0.1:1"]}""") is HostsLoad.Unreadable)
    }

    /** The list is a set, so a repeated entry cannot mark two things or confuse a later write. */
    @Test
    fun `a repeated removal marker is one removed route`() {
        val text = """{"version":2,"hosts":[],"removed":["127.0.0.1:1","127.0.0.1:1"]}"""
        assertEquals(setOf("127.0.0.1:1"), loaded(text).removed)
    }

    @Test
    fun `a file of another version is unreadable`() {
        assertTrue(HostsCodec.decode("""{"version":3,"hosts":[]}""") is HostsLoad.Unreadable)
        assertTrue(HostsCodec.decode("""{"version":0,"hosts":[]}""") is HostsLoad.Unreadable)
    }

    @Test
    fun `a broken removal route or a broken host rule is unreadable`() {
        assertTrue(HostsCodec.decode("""{"version":2,"hosts":[],"removed":["not a route"]}""") is HostsLoad.Unreadable)
        assertTrue(HostsCodec.decode("""{"version":2,"hosts":[{"route":"127.0.0.1:1"},{"route":"127.0.0.1:1"}]}""") is HostsLoad.Unreadable)
    }
}
