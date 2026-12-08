package dev.pohunek.companion.protocol

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The cursor walk of `session.list` over a fake transport; the daemon side of it lives on the other end of a connection. */
class PagingTest {
    private val minimal = Wire.json.decodeFromJsonElement(SessionInfo.serializer(), Fixtures.json("session-info-minimal"))

    private val bounds = WalkBounds(maxItems = 1000, maxBytes = 1_000_000)

    private fun session(id: String): SessionInfo = minimal.copy(id = id)

    private fun asked(limit: Int, cursor: String?): Asked = Asked(limit, cursor)

    /** One request the walk made. */
    private data class Asked(val limit: Int, val cursor: String?)

    /** The page a paging daemon answers: at most [limit] records after [cursor], in ascending id order. */
    private fun <T> pageOf(records: List<T>, id: (T) -> String, limit: Int, cursor: String?): List<T> {
        val from = if (cursor == null) 0 else records.indexOfFirst { id(it) > cursor }.takeIf { it >= 0 } ?: records.size
        return records.subList(from, minOf(from + limit, records.size))
    }

    private fun tooLarge(): ProtocolClientException.Daemon =
        ProtocolClientException.Daemon(ProtocolError(ErrorClass.Runtime, SESSION_LIST_TOO_LARGE, "the page does not fit one control line"))

    @Test
    fun `the walk follows the cursor through pages and stops at a short one`() = runBlocking {
        val all = (1..5).map { session("s-$it") }
        val requests = mutableListOf<Asked>()
        val collected = listAllPages(sessionListWalk(2), bounds) { limit, cursor ->
            requests += asked(limit, cursor)
            pageOf(all, { it.id }, limit, cursor)
        }
        assertEquals(listOf("s-1", "s-2", "s-3", "s-4", "s-5"), collected.map { it.id })
        assertEquals(listOf(asked(2, null), asked(2, "s-2"), asked(2, "s-4")), requests)
    }

    @Test
    fun `a page reported as too large is asked again at half the size with the same cursor`() = runBlocking {
        val all = (1..4).map { session("s-$it") }
        val requests = mutableListOf<Asked>()
        val collected = listAllPages(sessionListWalk(8), bounds) { limit, cursor ->
            requests += asked(limit, cursor)
            if (limit > 2) throw tooLarge()
            pageOf(all, { it.id }, limit, cursor)
        }
        assertEquals(listOf("s-1", "s-2", "s-3", "s-4"), collected.map { it.id })
        assertEquals(listOf(asked(8, null), asked(4, null), asked(2, null), asked(2, "s-2"), asked(2, "s-4")), requests)
    }

    @Test
    fun `one record still too large fails with the daemon error`() {
        val requests = mutableListOf<Asked>()
        val failure = assertThrows(ProtocolClientException.Daemon::class.java) {
            runBlocking {
                listAllPages(sessionListWalk(4), bounds) { limit, cursor ->
                    requests += asked(limit, cursor)
                    throw tooLarge()
                }
            }
        }
        assertEquals(listOf(asked(4, null), asked(2, null), asked(1, null)), requests)
        assertEquals(ErrorClass.Runtime, failure.error.errorClass)
        assertEquals(SESSION_LIST_TOO_LARGE, failure.error.code)
    }

    @Test
    fun `a first page longer than the page size is the whole set of a daemon that predates paging`() = runBlocking {
        val all = (1..3).map { session("s-$it") }
        val requests = mutableListOf<Asked>()
        val collected = listAllPages(sessionListWalk(2), bounds) { limit, cursor ->
            requests += asked(limit, cursor)
            all
        }
        assertEquals(listOf("s-1", "s-2", "s-3"), collected.map { it.id })
        assertEquals(listOf(asked(2, null)), requests)
    }

    @Test
    fun `a first page in another order is the whole set of a daemon that predates paging`() = runBlocking {
        val page = listOf(session("s-2"), session("s-1"))
        val requests = mutableListOf<Asked>()
        val collected = listAllPages(sessionListWalk(2), bounds) { limit, cursor ->
            requests += asked(limit, cursor)
            page
        }
        assertEquals(listOf("s-2", "s-1"), collected.map { it.id })
        assertEquals(listOf(asked(2, null)), requests)
    }

    @Test
    fun `a page that starts at or before the cursor is the whole set`() = runBlocking {
        val requests = mutableListOf<Asked>()
        val collected = listAllPages(sessionListWalk(2), bounds) { limit, cursor ->
            requests += asked(limit, cursor)
            listOf(session("s-1"), session("s-2"))
        }
        assertEquals(listOf("s-1", "s-2"), collected.map { it.id })
        assertEquals(listOf(asked(2, null), asked(2, "s-2")), requests)
    }

    @Test
    fun `a page that does not follow its cursor fails`() {
        val failure = assertThrows(ProtocolClientException.Daemon::class.java) {
            runBlocking {
                listAllPages(sessionListWalk(2), bounds) { _, cursor ->
                    if (cursor == null) listOf(session("s-1"), session("s-2")) else listOf(session("s-9"), session("s-1"))
                }
            }
        }
        assertEquals(ErrorClass.Daemon, failure.error.errorClass)
        assertEquals(sessionListWalk(2).cursorRepeatedCode, failure.error.code)
    }

    @Test
    fun `a whole set from a daemon that predates paging is held to the record bound`() {
        val all = (1..3).map { session("s-$it") }
        val failure = assertThrows(ProtocolClientException.Daemon::class.java) {
            runBlocking {
                listAllPages(sessionListWalk(2), WalkBounds(maxItems = 2, maxBytes = 1_000_000)) { _, _ -> all }
            }
        }
        assertEquals(ErrorClass.Daemon, failure.error.errorClass)
        assertEquals(sessionListWalk(2).walkLimitCode, failure.error.code)
    }

    @Test
    fun `the walk fails past the record bound`() {
        val all = (1..6).map { session("s-$it") }
        val failure = assertThrows(ProtocolClientException.Daemon::class.java) {
            runBlocking {
                listAllPages(sessionListWalk(3), WalkBounds(maxItems = 4, maxBytes = 1_000_000)) { limit, cursor ->
                    pageOf(all, { it.id }, limit, cursor)
                }
            }
        }
        assertEquals(ErrorClass.Daemon, failure.error.errorClass)
        assertEquals(sessionListWalk(3).walkLimitCode, failure.error.code)
    }

    @Test
    fun `the walk fails past the byte bound`() {
        val failure = assertThrows(ProtocolClientException.Daemon::class.java) {
            runBlocking {
                listAllPages(sessionListWalk(2), WalkBounds(maxItems = 1000, maxBytes = 10)) { _, _ ->
                    listOf(session("s-1"))
                }
            }
        }
        assertEquals(ErrorClass.Daemon, failure.error.errorClass)
        assertEquals(sessionListWalk(2).walkLimitCode, failure.error.code)
    }

    @Test
    fun `the first page is checked in code point order, not in UTF-16 order`() = runBlocking {
        // U+1F600 sorts after U+E000 as code points (the order of the daemon), but before it as UTF-16 code units.
        val page = listOf(session("\uD83D\uDE00"), session("\uE000"))
        val requests = mutableListOf<Asked>()
        val collected = listAllPages(sessionListWalk(2), bounds) { limit, cursor ->
            requests += asked(limit, cursor)
            page
        }
        assertEquals(listOf("\uD83D\uDE00", "\uE000"), collected.map { it.id })
        assertEquals(listOf(asked(2, null)), requests)
    }

    @Test
    fun `the project walk pages over project ids`() = runBlocking {
        val projects = listOf(ProjectInfo("p-1", "One"), ProjectInfo("p-2", "Two"))
        val requests = mutableListOf<Asked>()
        val collected = listAllPages(projectListWalk(1), bounds) { limit, cursor ->
            requests += asked(limit, cursor)
            pageOf(projects, { it.id }, limit, cursor)
        }
        assertEquals(listOf("p-1", "p-2"), collected.map { it.id })
        // A full page never proves it is the last, so the walk asks once more and stops at the empty one.
        assertEquals(listOf(asked(1, null), asked(1, "p-1"), asked(1, "p-2")), requests)
    }
}
