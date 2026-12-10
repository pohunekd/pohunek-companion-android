package dev.pohunek.companion.monitoring

import android.content.Context
import androidx.lifecycle.Lifecycle
import dev.pohunek.companion.config.RuntimeConfig
import dev.pohunek.companion.core.data.hosts.HostsState
import dev.pohunek.companion.core.data.hosts.KnownHosts
import dev.pohunek.companion.core.data.live.HostFeed
import dev.pohunek.companion.core.data.live.HostRegistry
import dev.pohunek.companion.core.data.live.link
import dev.pohunek.companion.core.domain.hosts.ConfiguredHost
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.debug
import dev.pohunek.companion.core.domain.notify.NeedsYouAction
import dev.pohunek.companion.core.domain.notify.NeedsYouNotice
import dev.pohunek.companion.core.domain.notify.needsYouChanges
import dev.pohunek.companion.core.domain.notify.needsYouHushed
import dev.pohunek.companion.core.domain.notify.needsYouRemembered
import dev.pohunek.companion.core.domain.notify.needsYouTold
import dev.pohunek.companion.core.domain.sessions.HostLink
import dev.pohunek.companion.core.domain.sessions.HostSessions
import dev.pohunek.companion.core.domain.sessions.SessionKey
import dev.pohunek.companion.core.domain.sessions.partitionNeedsYou
import dev.pohunek.companion.protocol.HostRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlin.time.Duration

/**
 * Keeps one notification on screen for each session that needs the owner while monitoring runs. Every pass takes the registry's feeds,
 * the Needs-you listing it produces, the notification that is already posted and the terminal the owner is looking at, and applies the
 * decision of [needsYouChanges]: a session that starts waiting posts once, a wait the owner was told about is never posted again, and a
 * session that stops waiting, ends or leaves loses its notification. A host that is not connected keeps its notifications untouched
 * until the first pass after it is connected again. A notification the owner dismissed is remembered, so the same wait is not posted
 * and does not alert again until the session waits anew.
 */
class NeedsYouMonitor(
    private val context: Context,
    private val hosts: KnownHosts,
    private val registry: HostRegistry,
    private val open: OpenTerminal,
    private val lifecycle: Lifecycle,
    private val runtime: RuntimeConfig,
    private val notifier: NeedsYouNotifier,
    private val log: AppLog,
) {
    private val waitingCount = MutableStateFlow(0)

    /** The waits the owner was already told about, including the ones the owner dismissed; see [needsYouTold]. */
    private var told = emptyList<NeedsYouNotice>()

    /** The waits the owner hid by opening their terminal, which come back silently once it is closed; see [needsYouHushed]. */
    private var hushed = emptySet<SessionKey>()

    /** How many sessions need the owner now, for the notification of the monitoring service itself. */
    val waiting: StateFlow<Int> get() = waitingCount

    /** Runs until cancelled: every change of a feed, a host name, the open terminal or the app's visibility is one pass. */
    suspend fun run() {
        // The service clears the posted notifications when it stops, so a run that starts now remembers none of them.
        told = emptyList()
        hushed = emptySet()
        waitingCount.value = 0
        val appVisible = lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }
        combine(registry.state, hosts.state, open.open, appVisible) { feeds, known, openKey, visible ->
            Pass(feeds, (known as? HostsState.Loaded)?.hosts.orEmpty().associate { it.route to it.label }, openKey.takeIf { visible })
        }.collect(::apply)
    }

    private fun apply(pass: Pass) {
        val display = runtime.current().display
        val grace = display.unreachableGrace
        val entries = pass.feeds.map { (route, feed) -> entry(route, feed, pass.labels[route], grace) }
        val listing = partitionNeedsYou(entries)
        val texts = NeedsYouTexts(context, display.notificationTextMaxChars)
        // A host that is not connected reports what it last knew, so its notifications wait for the first pass after the reconnect.
        val silent = pass.feeds.filterValues { feed -> feed.link(grace) != HostLink.Connected }.keys.mapTo(HashSet()) { it.toString() }
        val visible = pass.openKey?.let(::setOf).orEmpty()
        val listed = listing.needsYou.map(texts::notice)
        // What the phone shows can be less than what the owner was told, because a notification can be dismissed.
        val active = notifier.posted()
        val remembered = needsYouTold(listed, active, told, silent)
        val actions = needsYouChanges(listed, remembered, silent, visible, hushed)
        val after = needsYouRemembered(remembered, actions, visible, active)
        val shown = notifier.apply(actions, after)
        told = if (shown) after else active
        hushed = if (shown) needsYouHushed(listed, actions, visible, active, silent, hushed) else hushed
        waitingCount.value = listing.needsYou.size
        if (actions.isNotEmpty()) log.debug("needs_you.apply", actions.byType(withShown = shown))
    }

    private fun entry(route: HostRoute, feed: HostFeed, label: String?, grace: Duration): HostSessions =
        HostSessions(ConfiguredHost(route, label), feed.link(grace), feed.shown.orEmpty())

    private fun List<NeedsYouAction>.byType(withShown: Boolean): List<LogField> = listOfNotNull(
        LogField.number("posted", count { it is NeedsYouAction.Post }.toLong()),
        LogField.number("updated", count { it is NeedsYouAction.Update }.toLong()),
        LogField.number("moved", count { it is NeedsYouAction.Move }.toLong()),
        LogField.number("restored", count { it is NeedsYouAction.Restore }.toLong()),
        LogField.number("cancelled", count { it is NeedsYouAction.Cancel }.toLong()),
        // Without the notification permission the decision stands but the phone shows none of it.
        LogField.state("no_permission").takeUnless { withShown },
    )

    private data class Pass(
        val feeds: Map<HostRoute, HostFeed>,
        val labels: Map<HostRoute, String?>,
        /** The session whose terminal is on screen while the app is visible, if any. */
        val openKey: SessionKey?,
    )
}
