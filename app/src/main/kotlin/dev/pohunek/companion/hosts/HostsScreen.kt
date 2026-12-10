package dev.pohunek.companion.hosts

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pohunek.companion.R
import dev.pohunek.companion.core.data.live.HostConnection
import dev.pohunek.companion.core.mvi.CollectEffect
import dev.pohunek.companion.core.ui.theme.PohunekTheme
import dev.pohunek.companion.protocol.ProtocolClientException
import dev.pohunek.companion.protocol.VersionGap
import dev.pohunek.companion.protocol.versionGap
import dev.pohunek.companion.sessions.Centered
import dev.pohunek.companion.sessions.Message

@Composable
fun HostsScreen(viewModel: HostsViewModel, onBack: () -> Unit, onDemoChanged: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectEffect(viewModel.effect) { effect ->
        when (effect) {
            HostsEffect.Close -> onBack()
            HostsEffect.DemoChanged -> onDemoChanged()
        }
    }
    // The form of a list that has hosts closes first; with no host the form is the screen and back leaves it.
    BackHandler(enabled = state.form?.saving == false && state.hosts.isNotEmpty()) { viewModel.onEvent(HostsEvent.CancelEdit) }
    HostsContent(state, viewModel::onEvent, onBack, modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HostsContent(state: HostsScreenState, onEvent: (HostsEvent) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.hosts_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    TextButton(onClick = onBack, modifier = Modifier.testTag("Hosts.back")) { Text(stringResource(R.string.terminal_back)) }
                },
            )
        },
    ) { padding ->
        val body = Modifier.padding(padding).fillMaxSize()
        val form = state.form
        when {
            !state.hostsRead -> Centered(body) { CircularProgressIndicator() }
            state.storageError != null -> Centered(body) {
                Message(stringResource(R.string.host_storage_unreadable, state.storageError), "HostStorage.error", error = true)
            }
            state.demo -> DemoCard(onEvent, body)
            form != null -> HostFormContent(
                form,
                state.hosts.isNotEmpty(),
                onEvent,
                body,
                onTryDemo = if (state.hosts.isEmpty()) {
                    { onEvent(HostsEvent.TryDemo) }
                } else {
                    null
                },
            )
            else -> HostList(state, onEvent, body)
        }
    }
}

/** Shown while the demo is active; it replaces the form and the host list, so no real host can be added then. */
@Composable
private fun DemoCard(onEvent: (HostsEvent) -> Unit, modifier: Modifier) {
    val spacing = PohunekTheme.spacing
    Column(
        modifier.padding(spacing.gutter),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Text(stringResource(R.string.demo_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.demo_body))
        Button(onClick = { onEvent(HostsEvent.LeaveDemo) }, modifier = Modifier.testTag("Hosts.leaveDemo")) {
            Text(stringResource(R.string.demo_leave))
        }
    }
}

@Composable
private fun HostList(state: HostsScreenState, onEvent: (HostsEvent) -> Unit, modifier: Modifier) {
    Column(modifier) {
        LocalNetworkNotice(onEvent)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("Hosts.list")) {
            items(state.hosts, key = { it.host.route.toString() }) { item ->
                ListItem(
                    headlineContent = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Column {
                            if (item.host.label != null) Text(item.host.route.toString(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            ConnectionText(item.connection)
                        }
                    },
                    modifier = Modifier
                        .clickable { onEvent(HostsEvent.EditHost(item.host.route)) }
                        .semantics(mergeDescendants = true) {}
                        .testTag("Hosts.row"),
                )
                HorizontalDivider()
            }
            discoveryItems(state)
        }
        Button(
            onClick = { onEvent(HostsEvent.AddHost) },
            modifier = Modifier.padding(PohunekTheme.spacing.gutter).testTag("Hosts.add"),
        ) {
            Text(stringResource(R.string.hosts_add))
        }
    }
}

/**
 * Shown while Android would drop this app's traffic to every host: the permission covers the owner's LAN and the NetBird overlay
 * both, and nothing connects without it.
 */
@Composable
private fun LocalNetworkNotice(onEvent: (HostsEvent) -> Unit) {
    if (!LocalNetworkPermission.enforced) return
    val context = LocalContext.current
    val spacing = PohunekTheme.spacing
    // Re-read on every return, so a grant made in the app's settings shows here at once.
    var granted by remember { mutableStateOf(LocalNetworkPermission.granted(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = LocalNetworkPermission.granted(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        if (allowed) onEvent(HostsEvent.LocalNetworkGranted)
    }
    if (granted) return
    Row(
        modifier = Modifier.fillMaxWidth().padding(spacing.gutter),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text(
            stringResource(R.string.hosts_local_network),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f).testTag("Hosts.localNetwork"),
        )
        Button(onClick = { ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) }, modifier = Modifier.testTag("Hosts.allowLocalNetwork")) {
            Text(stringResource(R.string.hosts_local_network_allow))
        }
    }
}

/** The discovery errors of the configured hosts, then the hosts discovery found; none of these rows is tappable. */
private fun LazyListScope.discoveryItems(state: HostsScreenState) {
    items(state.discoveryErrors, key = { "error:${it.route}" }) { error ->
        Text(
            stringResource(R.string.hosts_discovery_failed, error.hostLabel, error.detail),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(PohunekTheme.spacing.gutter).testTag("Hosts.discoveryError"),
        )
    }
    if (state.discovered.isEmpty() && state.incompatible.isEmpty()) return
    item(key = "discovered-header") {
        Text(
            stringResource(R.string.hosts_discovered_header),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(PohunekTheme.spacing.gutter).testTag("Hosts.discoveredHeader"),
        )
    }
    items(state.discovered, key = { "found:${it.route}" }) { found ->
        ListItem(
            headlineContent = { Text(found.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                Column {
                    Text(found.route, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ConnectionText(found.connection)
                }
            },
            modifier = Modifier.semantics(mergeDescendants = true) {}.testTag("Hosts.discoveredRow"),
        )
        HorizontalDivider()
    }
    items(state.incompatible, key = { "incompatible:${it.key}" }) { peer ->
        ListItem(
            headlineContent = { Text(peer.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                Text(
                    when (val gap = versionGap(peer.protocolVersion)) {
                        is VersionGap.Older -> stringResource(R.string.hosts_discovered_older, gap.daemonProtocol)
                        is VersionGap.Newer -> stringResource(R.string.hosts_discovered_newer, gap.daemonProtocol)
                        VersionGap.Unknown -> stringResource(R.string.hosts_discovered_incompatible, peer.protocolVersion)
                    },
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("Hosts.incompatibleNote"),
                )
            },
            modifier = Modifier.semantics(mergeDescendants = true) {}.testTag("Hosts.incompatibleRow"),
        )
        HorizontalDivider()
    }
}

@Composable
private fun ConnectionText(connection: HostConnection?) {
    val text = when (connection) {
        HostConnection.Connected -> stringResource(R.string.host_state_connected)
        HostConnection.Connecting, null -> stringResource(R.string.host_state_connecting)
        HostConnection.NotReported -> stringResource(R.string.host_state_not_reported)
        is HostConnection.Reconnecting -> {
            val code = connection.code
            val gap = connection.gap
            when {
                gap != null -> versionGapText(gap)
                code == ProtocolClientException.LocalNetworkBlocked.CODE -> stringResource(R.string.host_state_local_network)
                code != null -> stringResource(R.string.host_state_refused, code, connection.reason)
                else -> stringResource(R.string.host_state_reconnecting, connection.attempt, connection.reason)
            }
        }
    }
    val color = if (connection is HostConnection.Reconnecting) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Text(text, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("Hosts.status"))
}
