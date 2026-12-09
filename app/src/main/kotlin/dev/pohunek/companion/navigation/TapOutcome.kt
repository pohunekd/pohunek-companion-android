package dev.pohunek.companion.navigation

import dev.pohunek.companion.core.data.hosts.HostsState
import dev.pohunek.companion.core.data.hosts.KnownHosts
import dev.pohunek.companion.core.data.live.HostConnection
import dev.pohunek.companion.core.data.live.HostFeed
import dev.pohunek.companion.core.data.live.HostRegistry
import dev.pohunek.companion.core.domain.notify.NotificationTarget
import dev.pohunek.companion.monitoring.NotificationTapRequest
import dev.pohunek.companion.protocol.HostRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** What a tap on a needs-you notification opens, once the app has checked what it asked for. */
internal sealed interface TapOutcome {
    /** The tapped session, which its host still lists. */
    data class OpenSession(val route: HostRoute, val sessionId: String) : TapOutcome

    /** The host no longer lists the tapped session: the list opens and says so. */
    data object SessionGone : TapOutcome

    /** Nothing opens: the extras name no known host, the id is malformed, or the hosts could not be read. */
    data object OpenList : TapOutcome
}

/**
 * Decides what a tap opens. The extras are untrusted, so the route must be a host the app knows and the id must be able to be a session
 * id; the session itself must still be in its host's list, which the host's live feed says.
 *
 * A process that just started reads its hosts from disk and connects before it can answer, so both waits have a limit: a tap that cannot
 * be resolved in time opens the terminal, which says by itself what is wrong with the host.
 */
internal suspend fun resolveTap(request: NotificationTapRequest, known: KnownHosts, registry: HostRegistry): TapOutcome {
    val hosts = withTimeoutOrNull(HOSTS_WAIT) { known.state.first { it !is HostsState.Loading } } as? HostsState.Loaded
    val target = NotificationTarget.parse(request.host, request.sessionId, hosts?.hosts?.map { it.route }.orEmpty())
    return when (target) {
        is NotificationTarget.Session -> when (listed(registry, target.route, target.sessionId)) {
            true -> TapOutcome.OpenSession(target.route, target.sessionId)
            false -> TapOutcome.SessionGone
            null -> TapOutcome.OpenSession(target.route, target.sessionId)
        }

        NotificationTarget.SessionList -> TapOutcome.OpenList
    }
}

/**
 * Whether the session is in the host's current list: true when the host is connected and lists it, false when it is connected and does
 * not, null when no answer can be taken for one — the host is not connected, or it does not settle within [FEED_WAIT].
 */
private suspend fun listed(registry: HostRegistry, route: HostRoute, sessionId: String): Boolean? {
    val feed = withTimeoutOrNull(FEED_WAIT) {
        registry.state.map { it[route] }.first { it?.settled() == true }
    } ?: return null
    val sessions = feed.sessions
    return if (feed.connection is HostConnection.Connected && sessions != null) sessions.any { it.info.id == sessionId } else null
}

/**
 * True once a feed says all it can about which sessions exist: while it is connected it answers with its list, and while it is not
 * connected the terminal opens with the connection state it has. A host that is still connecting, or connected but not yet seeded,
 * says nothing yet.
 */
private fun HostFeed.settled(): Boolean = when (connection) {
    is HostConnection.Connected -> sessions != null
    is HostConnection.Connecting -> false
    is HostConnection.Reconnecting, HostConnection.NotReported -> true
}

/** How long a cold process may take to read its hosts; the file is small and local. */
private val HOSTS_WAIT: Duration = 2.seconds

/** How long the tapped host's live connection may take to say which sessions it has. */
private val FEED_WAIT: Duration = 2.seconds
