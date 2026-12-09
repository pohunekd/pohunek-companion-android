@file:Suppress("TooManyFunctions") // The screen is the list, its banners, its bar and its windows, one small composable each.

package dev.pohunek.companion.sessions

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pohunek.companion.R
import dev.pohunek.companion.core.domain.hosts.HostStatusSummary
import dev.pohunek.companion.core.mvi.CollectEffect
import dev.pohunek.companion.core.ui.theme.PohunekTheme
import dev.pohunek.companion.protocol.HostRoute
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SessionListScreen(
    viewModel: SessionListViewModel,
    detailValueMaxChars: Int,
    sessionGone: Boolean,
    onDismissSessionGone: () -> Unit,
    onOpenTerminal: (HostRoute, String) -> Unit,
    onOpenHosts: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNewSession: (host: String?, project: String?, group: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val linkUnavailable = stringResource(R.string.link_unavailable)
    val noLinkApp = stringResource(R.string.link_no_app)
    val editRefused = stringResource(R.string.group_edit_refused)
    val demoUnavailable = stringResource(R.string.demo_unavailable)
    CollectEffect(viewModel.effect) { effect ->
        when (effect) {
            is SessionListEffect.OpenTerminal -> onOpenTerminal(effect.route, effect.sessionId)
            SessionListEffect.OpenHosts -> onOpenHosts()
            is SessionListEffect.OpenNewSession -> onOpenNewSession(effect.host, effect.project, effect.group)
            is SessionListEffect.OpenLink -> try {
                context.startActivity(Intent(Intent.ACTION_VIEW, effect.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
            } catch (_: ActivityNotFoundException) {
                viewModel.onEvent(SessionListEvent.LinkNotHandled)
                snackbar.showSnackbar(noLinkApp)
            }
            SessionListEffect.LinkUnavailable -> snackbar.showSnackbar(linkUnavailable)
            SessionListEffect.LayoutEditRefused -> snackbar.showSnackbar(editRefused)
            SessionListEffect.DemoUnavailable -> snackbar.showSnackbar(demoUnavailable)
        }
    }
    // Hoisted so the list keeps its scroll position while the details cover it.
    val listState = rememberLazyListState()
    val details = state.details
    if (details != null) {
        DetailsScreen(details, detailValueMaxChars, viewModel::onEvent, modifier)
    } else {
        SessionListContent(
            state,
            viewModel::onEvent,
            sessionGone,
            onDismissSessionGone,
            onOpenHosts,
            onOpenSettings,
            {
                if (state.demo) {
                    scope.launch { snackbar.showSnackbar(demoUnavailable) }
                } else {
                    onOpenNewSession(null, null, null)
                }
            },
            snackbar,
            listState,
            modifier,
        )
    }
    state.actionDialog?.let { ActionDialog(it, viewModel::onEvent) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionListContent(
    state: SessionListState,
    onEvent: (SessionListEvent) -> Unit,
    sessionGone: Boolean,
    onDismissSessionGone: () -> Unit,
    onOpenHosts: () -> Unit,
    onOpenSettings: () -> Unit,
    onNewSession: () -> Unit,
    snackbar: SnackbarHostState,
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val listShown = state.hostsRead && state.hasHosts && state.storageError == null
    val bar = rememberFilterBarVisibility(listState, listOf(state.view, state.filtersChanged))
    // The floating button and the snackbar sit above the bar for as long as it covers the list.
    val aboveBar = Modifier.offset { IntOffset(0, if (listShown) -bar.visibleOverlapPx.roundToInt() else 0) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar, aboveBar) },
        floatingActionButton = { NewSessionButton(listShown, onNewSession, aboveBar.traversalGroup(FAB_ORDER)) },
        topBar = { SessionListTopBar(state, listShown, onEvent, onOpenHosts, onOpenSettings, Modifier.traversalGroup(TOP_BAR_ORDER)) },
    ) { padding ->
        val navInset = with(LocalDensity.current) { padding.calculateBottomPadding().toPx() }
        SideEffect { bar.navInsetPx = navInset }
        val body = Modifier.padding(padding).fillMaxSize().traversalGroup(LIST_ORDER)
        Box(Modifier.fillMaxSize()) {
            SessionListBody(state, onEvent, sessionGone, onDismissSessionGone, onOpenHosts, listState, bar, body)
            if (listShown) {
                SessionFilterBar(
                    state.query,
                    onEvent,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .onSizeChanged { bar.barHeightPx = it.height.toFloat() }
                        .graphicsLayer { translationY = bar.hiddenPx }
                        .traversalGroup(FILTER_BAR_ORDER),
                ) { FilterBarChips(state, onEvent) }
            }
        }
    }
}

@Composable
private fun SessionListBody(
    state: SessionListState,
    onEvent: (SessionListEvent) -> Unit,
    sessionGone: Boolean,
    onDismissSessionGone: () -> Unit,
    onOpenHosts: () -> Unit,
    listState: LazyListState,
    bar: FilterBarVisibility,
    body: Modifier,
) {
    when {
        !state.hostsRead -> Centered(body) { CircularProgressIndicator() }
        state.storageError != null -> Centered(body) {
            Message(stringResource(R.string.host_storage_unreadable, state.storageError), "HostStorage.error", error = true)
        }
        !state.hasHosts -> Centered(body) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(PohunekTheme.spacing.md)) {
                Message(stringResource(R.string.session_list_no_hosts), "SessionList.noHosts")
                Button(onClick = onOpenHosts, modifier = Modifier.testTag("SessionList.addHost")) {
                    Text(stringResource(R.string.session_list_add_host))
                }
            }
        }
        else -> Column(body) {
            if (state.demo) DemoBanner(onOpenHosts)
            state.layoutIssue?.let { LayoutIssueBanner(it) }
            if (sessionGone) GoneSessionBanner(onDismissSessionGone)
            state.refusal?.let { RefusalBanner(it) { onEvent(SessionListEvent.DismissRefusal) } }
            state.resumeNote?.let { ResumeNoteBanner(it) { onEvent(SessionListEvent.DismissResumeNote) } }
            state.groupNote?.let { GroupNoteBanner(it) { onEvent(SessionListEvent.DismissGroupNote) } }
            HostStatusLines(state.statuses, onOpenHosts)
            SessionRows(state, onEvent, listState, bar, Modifier.weight(1f).fillMaxWidth())
            RowWindows(state, onEvent)
        }
    }
}

/** Says the list shows synthetic data; a tap opens the Hosts screen, where the demo can be left. */
@Composable
private fun DemoBanner(onOpenHosts: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = PohunekTheme.minTouchTarget)
            .clickable(role = Role.Button, onClick = onOpenHosts)
            .testTag("SessionList.demoBanner"),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = stringResource(R.string.demo_banner),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(PohunekTheme.spacing.gutter),
        )
    }
}

/** The windows opened from a row or a group header: the action sheet, the rename dialog, the move list, the group menu and the group name dialog. */
@Composable
private fun RowWindows(state: SessionListState, onEvent: (SessionListEvent) -> Unit) {
    val sheetRow = state.actionSheet?.let { ref -> (state.needsYou + state.rows.orEmpty()).firstOrNull { it.ref == ref } }
    if (sheetRow != null) RowActionSheet(sheetRow, sheetRow.ref in state.resuming, state.stepOffer(sheetRow), onEvent)
    state.rename?.let { RenameDialog(it, onEvent) }
    val moveRow = state.movePicker?.let { ref -> (state.needsYou + state.rows.orEmpty()).firstOrNull { it.ref == ref } }
    if (moveRow != null) MoveToGroupSheet(moveRow, state.ownerGroups, onEvent)
    state.groups.firstOrNull { it.id == state.groupMenu }?.let { GroupMenuSheet(it, state.groupStepOffer(it.id), onEvent) }
    state.groupDraft?.let { GroupNameDialog(it, onEvent) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionRows(state: SessionListState, onEvent: (SessionListEvent) -> Unit, listState: LazyListState, bar: FilterBarVisibility, modifier: Modifier) {
    val drag = remember(listState) { ListDrag(listState) }
    val editable = state.view.isEditable
    val items = remember(state.shownGroups, editable) { if (editable) dragItems(state.shownGroups) else emptyMap() }
    val haptics = LocalHapticFeedback.current
    SideEffect {
        drag.items = items
        drag.haptics = haptics
        drag.onDrop = { target -> onEvent(target.event()) }
    }
    LaunchedEffect(items) { drag.dropIfGone() }
    RevealNeedsYou(listState, state.shownNeedsYou.isNotEmpty())
    DragAutoScroll(drag, listState) { bar.visibleOverlapPx }
    val barScroll = bar.followScrollOf(listState, drag)
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { onEvent(SessionListEvent.Refresh) }, modifier = modifier.then(barScroll)) {
        val rows = state.rows
        LazyColumn(
            with(drag) { Modifier.fillMaxSize().testTag("SessionList.list").reorderGesture() },
            listState,
            contentPadding = PaddingValues(bottom = bar.listBottomPadding()),
        ) {
            when {
                rows == null && !state.statuses.isEmpty -> item { Spacer(Modifier.fillParentMaxSize()) }
                rows == null -> item {
                    Centered(Modifier.fillParentMaxSize()) { Message(stringResource(R.string.session_list_loading), "SessionList.loading") }
                }
                rows.isEmpty() && state.needsYou.isEmpty() ->
                    item { Centered(Modifier.fillParentMaxSize()) { Message(stringResource(R.string.session_list_empty), "SessionList.empty") } }
                state.noMatch ->
                    item { Centered(Modifier.fillParentMaxSize()) { Message(stringResource(R.string.session_list_no_match), "SessionList.noMatch") } }
                else -> {
                    if (state.shownNeedsYou.isNotEmpty()) {
                        item { SectionHeader(stringResource(R.string.session_list_needs_you), "SessionList.needsYou") }
                        items(state.shownNeedsYou, key = { it.listKey }) { row -> RowWithDivider(row, onEvent) }
                    }
                    for (section in state.shownGroups) {
                        item(key = groupItemKey(section.id)) {
                            GroupHeader(section, editable, lifted = drag.source == groupItemKey(section.id), onEvent)
                        }
                        if (!section.collapsed) {
                            items(section.rows, key = { it.listKey }) { row ->
                                RowWithDivider(row, onEvent, draggable = editable, lifted = drag.source == row.listKey)
                            }
                        }
                    }
                    if (editable) item(key = "newGroup") { NewGroupButton(onEvent) }
                }
            }
        }
        DragOverlay(drag, Modifier.fillMaxSize())
    }
}

@Composable
private fun NewGroupButton(onEvent: (SessionListEvent) -> Unit) {
    TextButton(
        onClick = { onEvent(SessionListEvent.OpenNewGroup) },
        modifier = Modifier.padding(horizontal = PohunekTheme.spacing.sm).testTag("SessionList.newGroup"),
    ) {
        Text(stringResource(R.string.group_new))
    }
}

@Composable
private fun RowWithDivider(row: SessionRow, onEvent: (SessionListEvent) -> Unit, draggable: Boolean = false, lifted: Boolean = false) {
    val indent = PohunekTheme.subSessionIndent * row.tree.depth
    Column(Modifier.padding(start = indent)) {
        SessionRowItem(
            row,
            onClick = { onEvent(SessionListEvent.OpenSession(row.ref)) },
            onMore = { onEvent(SessionListEvent.OpenActions(row.ref)) },
            draggable = draggable,
            lifted = lifted,
        )
        if (row.tree.subSessions > 0) SubSessionsControl(row.tree) { onEvent(SessionListEvent.ToggleSubSessions(row.ref)) }
    }
    HorizontalDivider()
}

@Composable
private fun SectionHeader(text: String, tag: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = PohunekTheme.spacing.gutter, vertical = PohunekTheme.spacing.sm).testTag(tag),
    )
}

@Composable
internal fun Centered(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.padding(horizontal = PohunekTheme.spacing.gutter), contentAlignment = Alignment.Center) { content() }
}

@Composable
internal fun Message(text: String, tag: String, error: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.testTag(tag),
    )
}
