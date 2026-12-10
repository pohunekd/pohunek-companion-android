package dev.pohunek.companion.monitoring

import android.content.Context
import dev.pohunek.companion.config.RuntimeConfig
import dev.pohunek.companion.core.data.hosts.HostsState
import dev.pohunek.companion.core.data.hosts.KnownHosts
import dev.pohunek.companion.core.data.live.HostConnection
import dev.pohunek.companion.core.data.live.HostFeed
import dev.pohunek.companion.core.data.live.HostRegistry
import dev.pohunek.companion.core.domain.hosts.ConfiguredHost
import dev.pohunek.companion.core.domain.hosts.hostDisplayLabel
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.debug
import dev.pohunek.companion.core.domain.notify.LostHostAction
import dev.pohunek.companion.core.domain.notify.MonitoredHost
import dev.pohunek.companion.core.domain.notify.lostHostChanges
import dev.pohunek.companion.core.domain.notify.lostHostTold
import dev.pohunek.companion.protocol.HostRoute
import kotlinx.coroutines.flow.combine
import kotlin.time.Duration

/**
 * Keeps one notification on screen for each followed host that background monitoring could not reach for longer than the configured
 * threshold, and removes it when the host is reachable again. Every pass takes the registry's feeds and the configured hosts and applies
 * the decision of [lostHostChanges]: one notification per host and outage, none for a host that was never reached since the app started,
 * and nothing at all while the owner has the channel turned off.
 *
 * The reachability is what the live loops of the same service report, so nothing here polls a daemon; a host that stays down reconnects
 * with a growing wait, and each attempt is one pass that notices the threshold has passed.
 */
class LostHostMonitor(
    private val context: Context,
    private val registry: HostRegistry,
    private val hosts: KnownHosts,
    private val runtime: RuntimeConfig,
    private val notifier: LostHostNotifier,
    private val log: AppLog,
) {
    /** The routes the owner was told about in their current outage, including a notification the owner dismissed. */
    private var told = emptySet<String>()

    /** Runs until cancelled: every change of a feed or of the configured hosts is one pass. */
    suspend fun run() {
        // A sticky start of a process the system killed finds the notifications of the pass before; a service that stopped cleared them.
        told = notifier.posted()
        combine(registry.state, hosts.state) { feeds, known -> Pass(feeds, (known as? HostsState.Loaded)?.hosts.orEmpty()) }
            .collect(::apply)
    }

    private fun apply(pass: Pass) {
        // Nothing is posted on a channel the owner turned off; a notification already on screen stays, and comes back with the channel.
        if (!notifier.enabled()) return
        val config = runtime.current()
        val labels = pass.hosts.associate { it.route to hostDisplayLabel(it) }
        val monitored = pass.feeds.map { (route, feed) ->
            MonitoredHost(
                route = route.toString(),
                label = labels[route] ?: route.toString(),
                downFor = feed.downFor(),
                reached = feed.sessions != null,
            )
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

    private data class Pass(val feeds: Map<HostRoute, HostFeed>, val hosts: List<ConfiguredHost>)
}

/** How long the feed has not been reachable, or null while it is connected or no longer followed. */
private fun HostFeed.downFor(): Duration? = when (connection) {
    HostConnection.Connected, HostConnection.NotReported -> null
    HostConnection.Connecting, is HostConnection.Reconnecting -> downSince?.elapsedNow()
}
