package dev.pohunek.companion.core.domain.notify

import dev.pohunek.companion.protocol.HostRoute
import dev.pohunek.companion.protocol.ProtocolClientException

/**
 * Where a needs-you notification tap wants the app to go. The extras of the notification's content intent are untrusted input: only a
 * session id on a host the app knows may open a terminal, and everything else opens the session list and attaches nothing.
 */
sealed interface NotificationTarget {
    /** The session the notification stands for, on the host it waits on. */
    data class Session(val route: HostRoute, val sessionId: String) : NotificationTarget

    /** The extras name no known host, or the id is malformed: the list opens and nothing attaches. */
    data object SessionList : NotificationTarget

    companion object {
        /** The longest text taken for a session id; the daemon's ids are far shorter. */
        const val MAX_SESSION_ID_CHARS: Int = 128

        /**
         * The target [route] and [sessionId] name, or [SessionList] when the route is not one of [knownHosts] or the id could not be a
         * session id. The route is compared as parsed, so the extras must spell it the way [HostRoute.toString] does.
         */
        fun parse(route: String?, sessionId: String?, knownHosts: Collection<HostRoute>): NotificationTarget {
            val parsed = route?.let(::parseRoute)
            val id = sessionId?.takeIf(::isSessionId)
            return if (parsed != null && parsed in knownHosts && id != null) Session(parsed, id) else SessionList
        }

        /** The extras are untrusted, so a route that does not parse is as unknown as one that names no host. */
        @Suppress("SwallowedException") // An untrusted route that does not parse is the answer this asks for.
        private fun parseRoute(route: String): HostRoute? = try {
            HostRoute.parse(route)
        } catch (invalid: ProtocolClientException.InvalidRoute) {
            null
        }

        /** An id that is empty, too long, or carries a control character cannot be a session of a known host. */
        private fun isSessionId(id: String): Boolean =
            id.isNotEmpty() && id.length <= MAX_SESSION_ID_CHARS && id.none { it.isISOControl() }
    }
}
