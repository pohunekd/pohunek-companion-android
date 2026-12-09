package dev.pohunek.companion.core.domain.notify

import dev.pohunek.companion.protocol.HostRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationTargetTest {
    private val host = HostRoute("127.0.0.1", 7523)
    private val known = listOf(host)

    @Test
    fun `a session of a known host is opened`() {
        assertEquals(
            NotificationTarget.Session(host, "s-01M710FW4KGAJ2W6K7S489ZR8V"),
            NotificationTarget.parse("127.0.0.1:7523", "s-01M710FW4KGAJ2W6K7S489ZR8V", known),
        )
    }

    @Test
    fun `an unknown host opens the list`() {
        assertEquals(NotificationTarget.SessionList, NotificationTarget.parse("127.0.0.1:7524", "s-1", known))
    }

    @Test
    fun `a route that does not parse opens the list`() {
        assertEquals(NotificationTarget.SessionList, NotificationTarget.parse("not a route", "s-1", known))
        assertEquals(NotificationTarget.SessionList, NotificationTarget.parse("127.0.0.1", "s-1", known))
        assertEquals(NotificationTarget.SessionList, NotificationTarget.parse(null, "s-1", known))
    }

    @Test
    fun `a host the app does not know yet opens the list`() {
        assertEquals(NotificationTarget.SessionList, NotificationTarget.parse("127.0.0.1:7523", "s-1", emptyList()))
    }

    @Test
    fun `a malformed session id opens the list`() {
        assertEquals(NotificationTarget.SessionList, NotificationTarget.parse("127.0.0.1:7523", null, known))
        assertEquals(NotificationTarget.SessionList, NotificationTarget.parse("127.0.0.1:7523", "", known))
        assertEquals(NotificationTarget.SessionList, NotificationTarget.parse("127.0.0.1:7523", "s-1\n", known))
        assertEquals(
            NotificationTarget.SessionList,
            NotificationTarget.parse("127.0.0.1:7523", "s".repeat(NotificationTarget.MAX_SESSION_ID_CHARS + 1), known),
        )
    }

    @Test
    fun `an IPv6 route is compared as the app writes it`() {
        val loopback = HostRoute("::1", 7523)
        assertEquals(NotificationTarget.Session(loopback, "s-1"), NotificationTarget.parse("[::1]:7523", "s-1", listOf(loopback)))
        assertEquals(NotificationTarget.SessionList, NotificationTarget.parse("::1:7523", "s-1", listOf(loopback)))
    }
}
