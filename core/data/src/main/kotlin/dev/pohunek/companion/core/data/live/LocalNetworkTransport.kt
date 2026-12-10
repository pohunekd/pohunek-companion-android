package dev.pohunek.companion.core.data.live

import dev.pohunek.companion.protocol.HostRoute
import dev.pohunek.companion.protocol.ProtocolClientException

/**
 * Whether the platform lets this app reach the addresses it counts as local. Android 17 drops such packets while the permission is
 * missing, so the failure that reaches the app is a plain timeout or an unreachable host; only the caller knows the grant.
 */
fun interface LocalNetworkAccess {
    fun allowed(): Boolean
}

/**
 * Names a failed connection as a local network denial while [access] reports a missing grant: the packets are dropped before they
 * leave, so the socket shows only a timeout or an unreachable host and the grant is the evidence of the cause.
 */
class LocalNetworkGuardTransport(
    private val route: HostRoute,
    private val delegate: HostTransport,
    private val access: LocalNetworkAccess,
) : HostTransport {
    override suspend fun subscribe(): EventStream = guarded { delegate.subscribe() }

    override suspend fun fetchSeed(): Seed = guarded { delegate.fetchSeed() }

    override suspend fun probe() = guarded { delegate.probe() }

    private suspend fun <T> guarded(block: suspend () -> T): T =
        try {
            block()
        } catch (e: ProtocolClientException) {
            throw if (!access.allowed() && e.isConnectFailure()) ProtocolClientException.LocalNetworkBlocked(route, e) else e
        }
}

/** The failures that never reached the daemon, so a missing grant is the plausible cause. */
private fun ProtocolClientException.isConnectFailure(): Boolean =
    this is ProtocolClientException.ConnectionFailed || this is ProtocolClientException.ConnectTimeout
