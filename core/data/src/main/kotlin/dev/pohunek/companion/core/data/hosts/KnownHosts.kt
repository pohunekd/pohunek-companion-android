package dev.pohunek.companion.core.data.hosts

import dev.pohunek.companion.core.data.discovery.HostDiscovery
import dev.pohunek.companion.core.data.live.FollowedHosts
import dev.pohunek.companion.core.data.live.HostConnection
import dev.pohunek.companion.core.data.live.HostRegistry
import dev.pohunek.companion.core.data.live.LiveConfig
import dev.pohunek.companion.core.domain.hosts.ConfiguredHost
import dev.pohunek.companion.core.domain.hosts.IncompatibleHost
import dev.pohunek.companion.core.domain.live.LiveMode
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The hosts a new session can start on: the followed ones, and the peers listed but not usable because they speak another protocol. */
data class HostOffers(val followed: List<ConfiguredHost>, val incompatible: List<IncompatibleHost>)

/**
 * Every host the app lists: the configured hosts first, then the peers discovery found through them. A discovered host is not
 * stored; it lives as long as the process.
 */
class KnownHosts(
    private val configured: HostsRepository,
    private val discovery: HostDiscovery,
    private val registry: HostRegistry,
    /** The live configuration in force; its intervals hold the discover interval of the mode the loops run in. */
    private val live: () -> LiveConfig,
    /** False for a graph whose hosts have no overlay, so discovery never runs. */
    private val discover: Boolean,
) {
    /** The configured hosts followed by the discovered ones; any state other than loaded is the repository's own. */
    val state: Flow<HostsState> = combine(configured.state, discovery.state) { hosts, found ->
        if (hosts is HostsState.Loaded) HostsState.Loaded(
            hosts.hosts + found.peers.map {
                ConfiguredHost(it.host.route, it.host.label)
            },
            hosts.removed,
        ) else hosts
    }

    /** The followed hosts: the configured ones, then the discovered peers the latest answer still lists; the ones that left are not offered. */
    val offers: Flow<HostOffers> = combine(configured.state, discovery.state) { hosts, found ->
        val manual = (hosts as? HostsState.Loaded)?.hosts.orEmpty()
        HostOffers(manual + found.peers.filter { it.present }.map { ConfiguredHost(it.host.route, it.host.label) }, found.incompatible)
    }

    suspend fun load() = configured.load()

    /** Follows every host until cancelled, all of them in [mode]: the configured ones and the present discovered ones are connected, the left ones kept. */
    suspend fun run(mode: LiveMode): Nothing = coroutineScope {
        val manual = configured.state.filterIsInstance<HostsState.Loaded>().map { it.hosts }
        val followed = combine(manual, discovery.state) { hosts, found ->
            FollowedHosts(
                followed = hosts.map { it.route } + found.peers.filter { it.present }.map { it.host.route },
                retained = found.peers.filter { !it.present }.map { it.host.route },
                persisted = hosts.mapTo(HashSet()) { it.route },
            )
        }.distinctUntilChanged()
        val connected =
            combine(manual, registry.state) { hosts, feeds -> hosts.map { it.route }.filter { feeds[it]?.connection == HostConnection.Connected }.toSet() }
        if (discover) launch { discovery.run(manual, connected, interval = { live().intervalsFor(mode).discovery }) }
        registry.run(followed, mode)
    }
}
