package dev.pohunek.companion.monitoring

import android.content.Context
import dev.pohunek.companion.config.RuntimeConfig
import dev.pohunek.companion.core.data.hosts.HostsState
import dev.pohunek.companion.core.data.hosts.KnownHosts
import dev.pohunek.companion.core.data.live.HostFeed
import dev.pohunek.companion.core.data.live.HostRegistry
import dev.pohunek.companion.core.data.live.link
import dev.pohunek.companion.core.domain.hosts.ConfiguredHost
import dev.pohunek.companion.core.domain.hosts.hostDisplayLabel
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.debug
import dev.pohunek.companion.core.domain.notify.HostReach
import dev.pohunek.companion.core.domain.notify.LostHostAction
import dev.pohunek.companion.core.domain.notify.MonitoredHost
import dev.pohunek.companion.core.domain.notify.lostHostChanges
import dev.pohunek.companion.core.domain.notify.lostHostTold
import dev.pohunek.companion.core.domain.sessions.clipDisplay
import dev.pohunek.companion.protocol.HostRoute
import kotlinx.coroutines.flow.combine
import kotlin.time.Duration

/**
 * Keeps one notification on screen for each followed host that background monitoring could not reach for longer than the configured
 * threshold, and removes it when the host is reachable again. Every pass takes the registry's feeds and the configured hosts and applies
 * the decision of [lostHostChanges]: one notification per host and outage, none for a host that was never reached since the app started,
 * and nothing at all while the owner has the channel turned off.
 *
 * Reachability is the session list's own rule, [link] under the unreachable grace, so a reconnect that the list still shows as connected
 * is no outage; and it is what the live loops of the same service report, so nothing here polls a daemon. A host that stays down
 * reconnects with a growing wait, and each attempt is one pass that notices when the threshold has passed.
 */
class LostHostMonitor(
    private val context: Context,
    private val registry: HostRegistry,
    private val hosts: KnownHosts,
    private val runtime: RuntimeConfig,
    private val notifier: LostHostNotifier,
    private val log: AppLog,
) {
    /** The routes the owner was told about in their current outage with the title of that notification, dismissed ones included. */
    private var told = emptyMap<String, String>()

    /** Runs until cancelled: every change of a feed or of the configured hosts is one pass. */
    suspend fun run() {
        // A sticky start of a process the system killed finds the notifications of the pass before; a service that stopped cleared them.
        told = notifier.posted()
        combine(registry.state, hosts.state) { feeds, known -> Pass(feeds, known as? HostsState.Loaded) }.collect(::apply)
    }

    private fun apply(pass: Pass) {
        // Nothing is decided before the hosts are known: an empty list would cancel the notifications of a process that just started.
        val followed = pass.known?.hosts ?: return
        // Nothing is posted on a channel the owner turned off; a notification already on screen stays, and comes back with the channel.
        if (!notifier.enabled()) return
        val config = runtime.current()
        val grace = config.display.unreachableGrace
        val monitored = followed.map { host ->
            val reach = pass.feeds[host.route]?.let { reachOf(it, grace) } ?: HostReach.Unknown
            MonitoredHost(host.route.toString(), clipDisplay(hostDisplayLabel(host), config.display.notificationTextMaxChars), reach)
        }
        val actions = lostHostChanges(monitored, told, config.lostHostThreshold)
        if (actions.isEmpty()) return
        val texts = LostHostTexts(context, config.display.notificationTextMaxChars)
        for (action in actions) {
            when (action) {
                is LostHostAction.Post -> notifier.post(texts.notice(action.host))
                is LostHostAction.Cancel -> notifier.cancel(action.route)
            }
        }
        told = lostHostTold(told, actions)
        log.debug(
            "lost_host.apply",
            listOf(
                LogField.number("posted", actions.count { it is LostHostAction.Post }.toLong()),
                LogField.number("cancelled", actions.count { it is LostHostAction.Cancel }.toLong()),
            ),
        )
    }

    /** What monitoring knows about the feed: the session list's own rule, so a host in the unreachable grace counts as reachable. */
    private fun reachOf(feed: HostFeed, grace: Duration): HostReach {
        val downSince = feed.downSince ?: return HostReach.Unknown
        return when {
            // Without a list from this host nothing is known about it in this run of the app, whatever the grace says.
            feed.sessions == null -> HostReach.Unknown
            feed.link(grace).reachable -> HostReach.Reachable
            else -> HostReach.Unreachable(downSince.elapsedNow())
        }
    }

    private data class Pass(val feeds: Map<HostRoute, HostFeed>, val known: HostsState.Loaded?)
}
