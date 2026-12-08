package dev.pohunek.companion.core.domain.layout

import dev.pohunek.companion.core.domain.sessions.OwnerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionFilterTest {
    private val facts = HashMap<String, FilterFacts>()

    private fun row(
        id: String,
        name: String,
        state: OwnerState = OwnerState.Working,
        project: String? = null,
        agent: String = "shell",
        badge: String? = null,
        work: String? = null,
        host: String = "h1",
    ): String {
        facts[id] = FilterFacts(state, listOfNotNull(name, project, agent, badge), listOfNotNull(id, work), project, host)
        return id
    }

    private fun filter(
        query: String = "",
        states: StateSelection = StateSelection.DEFAULT,
        project: ProjectSelection = ProjectSelection.All,
        host: String? = null,
    ) = SessionFilter(query, states, project, host)

    private fun SessionFilter.hits(vararg ids: String) = ids.filter { matches(facts.getValue(it)) }

    private fun section(id: String, vararg rows: String, collapsed: Boolean = false) = GroupSection(id, id, collapsed, rows.toList())

    private fun SessionFilter.sections(vararg sections: GroupSection<String>) = filterSections(sections.toList()) { facts.getValue(it) }

    @Test
    fun `text fields match as subsequences and identifiers only as substrings`() {
        val review = row("s-1", "review-pr-1412", agent = "claude", badge = "GH PR #1412", work = "1412")
        row("s-2", "docs", project = "proj-gamma")
        assertEquals(listOf("s-1"), filter("rvw").hits("s-1", "s-2"))
        assertEquals(listOf("s-1"), filter("1412").hits("s-1", "s-2"))
        assertEquals(listOf("s-2"), filter("gam").hits("s-1", "s-2"))
        assertEquals(listOf("s-1"), filter("RVW CLA").hits(review, "s-2"))
        // An id is not matched by a scattered subsequence, and the characters of one token never span two fields.
        assertTrue(filter("s2").hits("s-1", "s-2").isEmpty())
        assertTrue(filter("docs gamma9").hits("s-2").isEmpty())
        assertEquals(listOf("s-2"), filter("  docs   proj ").hits("s-2"))
    }

    @Test
    fun `matching folds case including non ascii letters`() {
        row("a", "železná")
        assertEquals(listOf("a"), filter("ŽEL").hits("a"))
        row("b", "ŽELEZNÁ")
        assertEquals(listOf("b"), filter("žel").hits("b"))
    }

    @Test
    fun `an unselected state hides the row whatever the query says`() {
        row("a", "alpha", state = OwnerState.Ended)
        row("b", "alpha")
        assertEquals(listOf("b"), filter("alpha").hits("a", "b"))
        val withEnded = StateSelection.DEFAULT.toggled(OwnerState.Ended)
        assertEquals(listOf("a", "b"), filter("alpha", withEnded).hits("a", "b"))
    }

    @Test
    fun `the default selection is every state but Ended and is stored as no entry`() {
        assertFalse(OwnerState.Ended in StateSelection.DEFAULT)
        // Turn failed is the row state only: a session that shows it stays in the section of the state it has without it.
        assertFalse(OwnerState.TurnFailed in StateSelection.DEFAULT)
        assertTrue(OwnerState.entries.filter { it != OwnerState.Ended && it != OwnerState.TurnFailed }.all { it in StateSelection.DEFAULT })
        assertNull(StateSelection.DEFAULT.storedKeys())
        assertNull(StateSelection.DEFAULT.toggled(OwnerState.Ended).toggled(OwnerState.Ended).storedKeys())
        assertEquals(
            listOf("needs-you", "working", "idle", "runtime-problem", "ended", "no-agent-state"),
            StateSelection.DEFAULT.toggled(OwnerState.Ended).storedKeys(),
        )
    }

    @Test
    fun `stored keys are read leniently`() {
        assertEquals(StateSelection.DEFAULT, StateSelection.fromStored(null))
        assertEquals(StateSelection(setOf(OwnerState.Idle)), StateSelection.fromStored(listOf("idle", "future-state")))
        assertEquals(StateSelection.DEFAULT, StateSelection.fromStored(listOf("future-state")))
        assertEquals(StateSelection(emptySet()), StateSelection.fromStored(emptyList()))
    }

    @Test
    fun `problem and no agent chips show only while a session has the state`() {
        assertEquals(
            listOf(OwnerState.NeedsOwner, OwnerState.Working, OwnerState.Idle, OwnerState.Ended),
            stateChips(setOf(OwnerState.Working)),
        )
        assertEquals(
            listOf(
                OwnerState.NeedsOwner,
                OwnerState.Working,
                OwnerState.Idle,
                OwnerState.RuntimeProblem,
                OwnerState.Ended,
                OwnerState.NoAgentState,
            ),
            stateChips(setOf(OwnerState.RuntimeProblem, OwnerState.NoAgentState)),
        )
    }

    @Test
    fun `a query drops empty sections and expands the rest`() {
        val sections = filter("alp").sections(
            section("a", row("1", "alpha"), row("2", "beta"), collapsed = true),
            section("b", row("3", "gamma")),
            section("c"),
        )
        assertEquals(listOf("a"), sections.map { it.id })
        assertEquals(listOf("1"), sections.single().rows)
        assertFalse(sections.single().collapsed)
    }

    @Test
    fun `a state selection drops sections it emptied but keeps empty ones and collapsing`() {
        val sections = filter().sections(
            section("a", row("1", "alpha", OwnerState.Ended), collapsed = true),
            section("b", row("2", "beta"), row("3", "gamma", OwnerState.Ended), collapsed = true),
            section("c"),
        )
        assertEquals(listOf("b", "c"), sections.map { it.id })
        assertEquals(listOf("2"), sections.first().rows)
        assertTrue(sections.first().collapsed)
    }

    @Test
    fun `an inactive filter returns the sections as they are`() {
        val all = StateSelection(OwnerState.entries.toSet())
        val input = section("a", row("1", "alpha", OwnerState.Ended), collapsed = true)
        assertEquals(listOf(input), filter(states = all).sections(input))
        assertFalse(filter(states = all).isActive)
        assertTrue(filter("x", all).isActive)
    }

    @Test
    fun `a project or host narrows further and ends collapsing like a query`() {
        row("a", "alpha", project = "ripgrep", host = "h1")
        row("b", "beta", project = "Ripgrep", host = "h2")
        row("c", "gamma", host = "h2")
        val ids = arrayOf("a", "b", "c")
        assertEquals(listOf("a"), filter(project = ProjectSelection.Project("ripgrep")).hits(*ids))
        assertEquals(listOf("c"), filter(project = ProjectSelection.NoProject).hits(*ids))
        assertEquals(listOf("b", "c"), filter(host = "h2").hits(*ids))
        assertEquals(listOf("b"), filter("beta", project = ProjectSelection.Project("Ripgrep"), host = "h2").hits(*ids))
        // A project that no longer exists and a host that is not followed keep filtering as empty.
        assertTrue(filter(project = ProjectSelection.Project("gone")).hits(*ids).isEmpty())
        assertTrue(filter(host = "h9").hits(*ids).isEmpty())

        val sections = filter(host = "h1").sections(section("g1", "a", collapsed = true), section("g2", "b", "c"))
        assertEquals(listOf("g1"), sections.map { it.id })
        assertFalse(sections.single().collapsed)
    }

    @Test
    fun `project chips are sorted ignoring case and keep the selected project`() {
        val rows = listOf("beta", "Alpha", null, "alpha2", "beta")
        assertEquals(
            listOf(null, "Alpha", "alpha2", "beta", null),
            projectChips(rows, ProjectSelection.All).map { it.label },
        )
        assertEquals(
            listOf(ProjectSelection.All, ProjectSelection.Project("Alpha"), ProjectSelection.Project("alpha2")),
            projectChips(rows, ProjectSelection.All).map { it.selection }.take(3),
        )
        assertEquals(ProjectSelection.NoProject, projectChips(rows, ProjectSelection.All).last().selection)
        val withoutNone = projectChips(listOf("beta"), ProjectSelection.Project("gone"))
        assertEquals(listOf(null, "beta", "gone"), withoutNone.map { it.label })
        assertEquals(listOf("gone"), withoutNone.filter { it.selected }.map { it.label })
        assertEquals(listOf(ProjectSelection.All, ProjectSelection.NoProject), projectChips(emptyList(), ProjectSelection.NoProject).map { it.selection })
        assertEquals(ProjectSelection.All, ProjectSelection.Project("a").tapped(ProjectSelection.Project("a")))
        assertEquals(ProjectSelection.NoProject, ProjectSelection.Project("a").tapped(ProjectSelection.NoProject))
    }

    @Test
    fun `host options are hidden below two hosts and keep a selected host that is gone`() {
        val one = listOf(HostEntry("h1", "one", HostReach.Connected))
        val two = one + HostEntry("h2", "two", HostReach.Unreachable)
        assertTrue(hostOptions(one, null).isEmpty())
        assertEquals(listOf(null, "h1", "h2"), hostOptions(two, null).map { it.key })
        assertEquals(listOf(true, false, false), hostOptions(two, null).map { it.selected })
        assertEquals(listOf(HostReach.Connected, HostReach.Unreachable), hostOptions(two, null).mapNotNull { it.reach })
        val stale = hostOptions(one, "h9")
        assertEquals(listOf(null, "h1", "h9"), stale.map { it.key })
        assertEquals(HostReach.Unreachable, stale.last().reach)
        assertTrue(stale.last().selected)
        assertNull(tappedHost("h1", "h1"))
        assertEquals("h2", tappedHost("h1", "h2"))
        assertNull(tappedHost("h1", null))
    }

    @Test
    fun `the chip summary is empty for the default selection and counts the offered states otherwise`() {
        val offered = stateChips(setOf(OwnerState.NeedsOwner))
        assertNull(StateSelection.DEFAULT.selectedCountOrNull(offered))
        assertEquals(4, StateSelection.DEFAULT.toggled(OwnerState.Ended).selectedCountOrNull(offered))
        assertEquals(1, StateSelection.DEFAULT.toggled(OwnerState.Idle).toggled(OwnerState.Working).selectedCountOrNull(offered))
        assertEquals(6, StateSelection.DEFAULT.toggled(OwnerState.Ended).selectedCountOrNull(stateChips(OwnerState.entries.toSet())))
    }

    @Test
    fun `a stored filter differs from the default only by states project or host`() {
        assertFalse(StoredFilter().differsFromDefault)
        assertTrue(StoredFilter(states = listOf("working")).differsFromDefault)
        assertTrue(StoredFilter(projectLabel = "a").differsFromDefault)
        assertTrue(StoredFilter(noProject = true).differsFromDefault)
        assertTrue(StoredFilter(host = "h1").differsFromDefault)
        // The default states spelled out, Problem included, are still the default.
        assertFalse(StoredFilter(states = StateSelection.DEFAULT.storedKeys() ?: StateSelection.DEFAULT.states.map { it.filterKey }).differsFromDefault)
    }

    @Test
    fun `state counts follow project host and query but not the state selection`() {
        val ids = listOf(
            row("1", "a", OwnerState.Working, project = "p"),
            row("2", "b", OwnerState.Working, project = "q"),
            row("3", "c", OwnerState.Ended, project = "p"),
            row("4", "d", OwnerState.NeedsOwner, project = "p", host = "h2"),
        )
        val all = ids.map { facts.getValue(it) }
        assertEquals(
            mapOf(OwnerState.Working to 2, OwnerState.Ended to 1, OwnerState.NeedsOwner to 1),
            filter(states = StateSelection(setOf(OwnerState.Idle))).countByState(all),
        )
        assertEquals(
            mapOf(OwnerState.Working to 1, OwnerState.Ended to 1),
            filter(project = ProjectSelection.Project("p"), host = "h1").countByState(all),
        )
        assertEquals(mapOf(OwnerState.Working to 1), filter(query = "b").countByState(all))
    }

    private fun pickerFacts() = listOf(
        row("1", "a", OwnerState.Working, project = "alpha"),
        row("2", "b", OwnerState.NeedsOwner, project = "alpha"),
        row("3", "c", OwnerState.Working, project = "beta"),
        row("4", "d", OwnerState.Working),
    ).map { facts.getValue(it) }

    private fun pickerRows(selected: ProjectSelection, pickerQuery: String = "", narrowed: List<FilterFacts> = pickerFacts()) =
        projectPickerRows(projectChips(pickerFacts().map { it.project }, selected), narrowed, pickerQuery)

    @Test
    fun `picker rows carry counts and the needs-you mark`() {
        val rows = pickerRows(ProjectSelection.All)
        assertEquals(listOf(null, "alpha", "beta", null), rows.map { it.label })
        assertEquals(listOf(4, 2, 1, 1), rows.map { it.count })
        assertEquals(listOf(true, true, false, false), rows.map { it.needsYou })
        assertTrue(rows.first().selected)
    }

    @Test
    fun `picker counts follow the narrowed sessions and a gone selection keeps a zero row`() {
        val narrowed = filter(states = StateSelection(setOf(OwnerState.NeedsOwner))).narrowedIgnoringProject(pickerFacts())
        assertEquals(listOf(1, 1, 0, 0), pickerRows(ProjectSelection.All, narrowed = narrowed).map { it.count })
        val gone = projectPickerRows(projectChips(emptyList(), ProjectSelection.Project("old")), emptyList(), "")
        assertEquals(listOf(null, "old"), gone.map { it.label })
        assertEquals(listOf(0, 0), gone.map { it.count })
        assertTrue(gone.last().selected)
    }

    @Test
    fun `the picker query narrows labels but keeps All No project and the selected row`() {
        assertEquals(listOf(null, "beta", null), pickerRows(ProjectSelection.All, "bt").map { it.label })
        assertEquals(listOf(null, "alpha", null), pickerRows(ProjectSelection.Project("alpha"), "zzz").map { it.label })
    }

    @Test
    fun `host rows count the sessions of each host after the other filters and keep a gone host`() {
        val all = listOf(
            row("1", "a", OwnerState.Working, project = "p", host = "h1"),
            row("2", "b", OwnerState.Working, project = "p", host = "h2"),
            row("3", "c", OwnerState.Working, project = "q", host = "h2"),
            row("4", "d", OwnerState.Ended, project = "p", host = "h2"),
        ).map { facts.getValue(it) }
        val options = hostOptions(
            listOf(HostEntry("h1", "one", HostReach.Connected), HostEntry("h2", "two", HostReach.Unreachable)),
            selected = "h3",
        )
        val narrowed = filter(project = ProjectSelection.Project("p"), host = "h3").narrowedIgnoringHost(all)
        val rows = hostPickerRows(options, narrowed)
        assertEquals(listOf(null, "h1", "h2", "h3"), rows.map { it.key })
        assertEquals(listOf(2, 1, 1, 0), rows.map { it.count })
        assertEquals(HostReach.Unreachable, rows.last().reach)
        assertTrue(rows.last().selected)
    }

    @Test
    fun `a pick moves the label to the front of its view and cuts every list to the size`() {
        val first = RecentProjects().picked("my-groups", "a", 3).picked("my-groups", "b", 3).picked("my-groups", "c", 3)
        assertEquals(listOf("c", "b", "a"), first.views["my-groups"])
        assertEquals(listOf("a", "c", "b"), first.picked("my-groups", "a", 3).views["my-groups"])
        assertEquals(listOf("d", "c", "b"), first.picked("my-groups", "d", 3).views["my-groups"])
        val other = first.picked("by-project", "x", 3)
        assertEquals(listOf("x"), other.views["by-project"])
        assertEquals(listOf("c", "b", "a"), other.views["my-groups"])
        // A lowered size shrinks the lists of the other views on the same write; size 0 empties everything.
        assertEquals(listOf("y"), other.picked("by-project", "y", 1).views["by-project"])
        assertEquals(listOf("c"), other.picked("by-project", "y", 1).views["my-groups"])
        assertTrue(other.picked("by-project", "y", 0).views.isEmpty())
    }

    @Test
    fun `recent labels show only while some project row has them and only up to the size`() {
        val recent = RecentProjects(mapOf("my-groups" to listOf("gone", "beta", "alpha")))
        val chips = projectChips(listOf("alpha", "beta"), ProjectSelection.All)
        assertEquals(listOf("beta", "alpha"), recent.shown("my-groups", 3, chips))
        assertEquals(listOf("beta"), recent.shown("my-groups", 2, chips))
        assertEquals(emptyList<String>(), recent.shown("my-groups", 0, chips))
        assertEquals(emptyList<String>(), recent.shown("by-project", 3, chips))
        // A selected project keeps its chip, so its recent entry stays while its sessions are gone.
        assertEquals(listOf("gone", "beta", "alpha"), recent.shown("my-groups", 3, projectChips(listOf("alpha", "beta"), ProjectSelection.Project("gone"))))
        val rows = projectPickerRows(chips, emptyList(), "")
        assertEquals(listOf("beta", "alpha"), recentPickerRows(rows, listOf("beta", "alpha")).map { it.label })
    }
}
