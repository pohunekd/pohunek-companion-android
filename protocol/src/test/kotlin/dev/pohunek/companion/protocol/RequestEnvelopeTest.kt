package dev.pohunek.companion.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class RequestEnvelopeTest {
    @Test
    fun `health request is emitted as documented`() {
        assertEquals("""{"v":{"minimum":5,"maximum":5},"id":"r1","method":"daemon.health","params":null}""", Requests.health("r1").toLine())
    }

    @Test
    fun `unfiltered session list sends empty params`() {
        assertEquals("""{"v":{"minimum":5,"maximum":5},"id":"r2","method":"session.list","params":{}}""", Requests.sessionList("r2", emptyList()).toLine())
    }

    @Test
    fun `filters are emitted as key and value pairs`() {
        val filters = listOf(SessionFilter.state(SessionState.Running), SessionFilter.activity(AgentActivity.Blocked), SessionFilter.agent("codex"))
        val line = Requests.sessionList("r3", filters).toLine()
        assertEquals(
            """{"v":{"minimum":5,"maximum":5},"id":"r3","method":"session.list","params":""" +
                """{"filters":[{"key":"state","value":"running"},{"key":"activity","value":"blocked"},{"key":"agent","value":"codex"}]}}""",
            line,
        )
    }

    @Test
    fun `paged session list sends limit and cursor after the filters`() {
        assertEquals(
            """{"v":{"minimum":5,"maximum":5},"id":"r4","method":"session.list","params":{"limit":200}}""",
            Requests.sessionList("r4", emptyList(), limit = 200).toLine(),
        )
        assertEquals(
            """{"v":{"minimum":5,"maximum":5},"id":"r5","method":"session.list","params":""" +
                """{"filters":[{"key":"state","value":"running"}],"limit":100,"cursor":"s-7"}}""",
            Requests.sessionList("r5", listOf(SessionFilter.state(SessionState.Running)), limit = 100, cursor = "s-7").toLine(),
        )
    }

    @Test
    fun `paged project list sends limit and cursor, and empty params without them`() {
        assertEquals("""{"v":{"minimum":5,"maximum":5},"id":"r6","method":"project.list","params":{}}""", Requests.projectList("r6").toLine())
        assertEquals(
            """{"v":{"minimum":5,"maximum":5},"id":"r7","method":"project.list","params":{"limit":200,"cursor":"p-1"}}""",
            Requests.projectList("r7", limit = 200, cursor = "p-1").toLine(),
        )
    }

    @Test
    fun `metadata filter is emitted as the documented tagged object`() {
        val line = Requests.sessionList("r8", listOf(SessionFilter.metadataEq("launch", "7f3a9c"))).toLine()
        assertEquals(
            """{"v":{"minimum":5,"maximum":5},"id":"r8","method":"session.list","params":""" +
                """{"filters":[{"key":"metadata_eq","value":{"key":"launch","value":"7f3a9c"}}]}}""",
            line,
        )
    }

    @Test
    fun `request fixture round-trips unchanged`() {
        val fixture = Fixtures.json("request-session-list")
        val request = Wire.json.decodeFromJsonElement(Request.serializer(), fixture)
        assertEquals(ProtocolVersionRange(5, 5), request.v)
        assertEquals(fixture, Wire.json.parseToJsonElement(request.toLine()))
    }

    @Test
    fun `filter fixture round-trips and matches the typed filter`() {
        val fixture = Fixtures.json("session-list-filter-state")
        val filter = Wire.json.decodeFromJsonElement(SessionFilter.serializer(), fixture)
        assertEquals(SessionFilter.state(SessionState.Running), filter)
        assertEquals(fixture, Wire.json.encodeToJsonElement(SessionFilter.serializer(), filter))
    }
}
