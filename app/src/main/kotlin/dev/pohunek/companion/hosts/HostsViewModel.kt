package dev.pohunek.companion.hosts

import androidx.lifecycle.viewModelScope
import dev.pohunek.companion.core.data.discovery.HostDiscovery
import dev.pohunek.companion.core.data.hosts.HostEdit
import dev.pohunek.companion.core.data.hosts.HostStoreException
import dev.pohunek.companion.core.data.hosts.HostsRepository
import dev.pohunek.companion.core.data.hosts.HostsState
import dev.pohunek.companion.core.data.layout.LayoutRepository
import dev.pohunek.companion.core.data.live.HostRegistry
import dev.pohunek.companion.core.domain.hosts.ConfiguredHost
import dev.pohunek.companion.core.domain.hosts.hostDisplayLabel
import dev.pohunek.companion.core.domain.sessions.sanitizeText
import dev.pohunek.companion.core.mvi.BaseViewModel
import dev.pohunek.companion.demo.DemoMode
import dev.pohunek.companion.protocol.HostRoute
import dev.pohunek.companion.protocol.ProtocolClientException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lists, adds, edits and removes the configured hosts and lists what [discovery] found; the connection of each host comes from the
 * shared [registry].
 */
class HostsViewModel(
    private val hosts: HostsRepository,
    private val layouts: LayoutRepository,
    private val registry: HostRegistry,
    discovery: HostDiscovery,
    private val demoMode: DemoMode,
) : BaseViewModel<HostsScreenState, HostsEvent, HostsEffect>(HostsScreenState()) {
    init {
        viewModelScope.launch { hosts.load() }
        viewModelScope.launch { demoMode.active.collect { active -> updateState { it.copy(demo = active) } } }
        viewModelScope.launch {
            combine(hosts.state, registry.state, discovery.state) { configured, feeds, found ->
                Triple(configured, feeds, found)
            }.collect { (configured, feeds, found) ->
                val configuredHosts = (configured as? HostsState.Loaded)?.hosts.orEmpty()
                val items = configuredHosts.map { HostItem(it, hostDisplayLabel(it), feeds[it.route]?.connection) }
                updateState {
                    val needsForm = configured is HostsState.Loaded && items.isEmpty()
                    it.copy(
                        hostsRead = configured !is HostsState.Loading,
                        storageError = (configured as? HostsState.Unreadable)?.reason,
                        hosts = items,
                        discovered = found.peers.map { peer ->
                            DiscoveredItem(sanitizeText(peer.host.label), peer.host.route.toString(), peer.present, feeds[peer.host.route]?.connection)
                        },
                        incompatible = found.incompatible.map { IncompatibleItem(it.key, it.label, it.protocolVersion) },
                        discoveryErrors = found.failures.map { failure ->
                            val asked = configuredHosts.firstOrNull { it.route == failure.host }
                            DiscoveryErrorItem(failure.host.toString(), asked?.let(::hostDisplayLabel) ?: sanitizeText(failure.host.toString()), failure.detail)
                        },
                        form = it.form ?: if (needsForm) HostForm() else null,
                    )
                }
            }
        }
    }

    override fun onEvent(event: HostsEvent) {
        when (event) {
            HostsEvent.AddHost -> openForm(HostForm())
            is HostsEvent.EditHost -> currentState.hosts.firstOrNull { it.host.route == event.route }?.let {
                openForm(HostForm(route = it.host.route.toString(), label = it.host.label.orEmpty(), editing = it.host.route))
            }
            HostsEvent.CancelEdit -> if (currentState.hosts.isNotEmpty() && currentState.form?.saving != true) updateState { it.copy(form = null) }
            HostsEvent.SaveHost -> saveHost()
            HostsEvent.RemoveHost -> removeHost()
            is HostsEvent.RouteChanged -> updateForm { it.copy(route = event.route, error = null) }
            is HostsEvent.LabelChanged -> updateForm { it.copy(label = event.label) }
            HostsEvent.TryDemo -> tryDemo()
            HostsEvent.LeaveDemo -> {
                demoMode.leave()
                sendEffect(HostsEffect.DemoChanged)
            }
            HostsEvent.LocalNetworkGranted -> registry.networkAvailable()
        }
    }

    private fun tryDemo() {
        if (currentState.form?.saving == true) return
        updateForm { it.copy(saving = true) }
        viewModelScope.launch {
            val failure = demoMode.enter()
            if (failure == null) {
                updateForm { it.copy(saving = false) }
                sendEffect(HostsEffect.DemoChanged)
            } else {
                updateForm { it.copy(saving = false, error = failure) }
            }
        }
    }

    private fun openForm(form: HostForm) {
        if (currentState.storageError == null) updateState { it.copy(form = form) }
    }

    private fun saveHost() {
        val form = currentState.form ?: return
        if (form.saving) return
        val route = try {
            HostRoute.parse(form.route.trim())
        } catch (e: ProtocolClientException.InvalidRoute) {
            updateForm { it.copy(error = e.message) }
            return
        }
        val host = ConfiguredHost(route, form.label.trim().ifEmpty { null })
        val first = currentState.hosts.isEmpty()
        submit(closeOnSaved = first) {
            val result = form.editing?.let { hosts.replace(it, host) } ?: hosts.add(host)
            // The route is configured again, so it is no longer a removed one and its next list places its sessions anew; the hosts
            // write that configures it already dropped its removal marker.
            if (result is HostEdit.Saved) durably { layouts.forgetRemoval(route) }
            result
        }
    }

    private fun removeHost() {
        val form = currentState.form ?: return
        val route = form.editing ?: return
        if (form.saving) return
        submit(closeOnSaved = false) {
            val result = hosts.remove(route)
            // Only an explicit removal drops the host's placements; a host that is down or gone from discovery keeps them. The hosts
            // write marks the route removed, so a prune this process does not get to run is done by the next layout load.
            if (result is HostEdit.Saved) durably { layouts.pruneHost(route) }
            result
        }
    }

    private fun submit(closeOnSaved: Boolean, edit: suspend () -> HostEdit) {
        updateForm { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val failure = try {
                when (val result = edit()) {
                    HostEdit.Saved -> null
                    is HostEdit.Refused -> result.problem.message
                    is HostEdit.Unavailable -> result.reason
                }
            } catch (e: HostStoreException) {
                e.message
            }
            if (failure != null) {
                updateForm { it.copy(saving = false, error = failure) }
            } else {
                // The list this edit left decides what follows: with no host left the form stays open.
                val remaining = (hosts.state.value as? HostsState.Loaded)?.hosts.orEmpty()
                updateState { it.copy(form = if (remaining.isEmpty()) HostForm() else null) }
                if (closeOnSaved) sendEffect(HostsEffect.Close)
            }
        }
    }

    /**
     * Runs [step] even when the screen leaves meanwhile. The hosts file already holds the change, so a follow-up step must not be dropped
     * half way: a skipped prune leaves the placements of a removed route, and a skipped [LayoutRepository.forgetRemoval] keeps a
     * configured route's next list out of the layout for as long as this process lives.
     */
    private suspend fun durably(step: suspend () -> Unit) = withContext(NonCancellable) { step() }

    private fun updateForm(transform: (HostForm) -> HostForm) = updateState { state -> state.copy(form = state.form?.let(transform)) }
}
