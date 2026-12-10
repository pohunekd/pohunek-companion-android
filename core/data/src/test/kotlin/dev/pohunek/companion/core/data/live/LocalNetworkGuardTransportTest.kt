package dev.pohunek.companion.core.data.live

import dev.pohunek.companion.core.data.log.logCode
import dev.pohunek.companion.protocol.DaemonEvent
import dev.pohunek.companion.protocol.HostRoute
import dev.pohunek.companion.protocol.ProtocolClientException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.IOException

class LocalNetworkGuardTransportTest {
    private val route = HostRoute.parse("192.168.1.5:7777")

    private class Failing(private val failure: ProtocolClientException) : HostTransport {
        override suspend fun subscribe(): EventStream = throw failure

        override suspend fun fetchSeed(): Seed = throw failure

        override suspend fun probe(): Unit = throw failure
    }

    private class Stream : EventStream {
        override val events: Flow<DaemonEvent> = emptyFlow()

        override fun close() = Unit
    }

    private class Healthy : HostTransport {
        override suspend fun subscribe(): EventStream = Stream()

        override suspend fun fetchSeed(): Seed = Seed(emptyList(), emptyList())

        override suspend fun probe() = Unit
    }

    private fun guarded(granted: Boolean, delegate: HostTransport) = LocalNetworkGuardTransport(route, delegate, LocalNetworkAccess { granted })

    private suspend fun failure(block: suspend () -> Unit): ProtocolClientException =
        try {
            block()
            throw AssertionError("expected a ProtocolClientException")
        } catch (e: ProtocolClientException) {
            e
        }

    @Test
    fun `a missing grant turns a connect timeout into a local network denial`() = runTest {
        val timeout = ProtocolClientException.ConnectTimeout(route, 10_000)
        val thrown = failure { guarded(granted = false, Failing(timeout)).subscribe() }
        val blocked = thrown as ProtocolClientException.LocalNetworkBlocked
        assertEquals(route, blocked.route)
        assertSame(timeout, blocked.cause)
        assertEquals(ProtocolClientException.LocalNetworkBlocked.CODE, blocked.protocolCode())
        assertEquals("local_network_blocked", blocked.logCode())
    }

    @Test
    fun `a missing grant turns an unreachable host into a local network denial`() = runTest {
        val unreachable = ProtocolClientException.ConnectionFailed(route, IOException("no route to host"))
        val thrown = failure { guarded(granted = false, Failing(unreachable)).probe() }
        assertSame(unreachable, (thrown as ProtocolClientException.LocalNetworkBlocked).cause)
    }

    @Test
    fun `a granted permission keeps the original failure`() = runTest {
        val unreachable = ProtocolClientException.ConnectionFailed(route, IOException("no route to host"))
        assertSame(unreachable, failure { guarded(granted = true, Failing(unreachable)).fetchSeed() })
    }

    @Test
    fun `a failure after the connection opened is never relabelled`() = runTest {
        val lost = ProtocolClientException.ConnectionLost("the daemon closed the connection")
        assertSame(lost, failure { guarded(granted = false, Failing(lost)).fetchSeed() })
    }

    @Test
    fun `a granted transport passes every call through`() = runTest {
        val transport = guarded(granted = true, Healthy())
        transport.probe()
        assertEquals(0, transport.fetchSeed().sessions.size)
        transport.subscribe().close()
    }
}
