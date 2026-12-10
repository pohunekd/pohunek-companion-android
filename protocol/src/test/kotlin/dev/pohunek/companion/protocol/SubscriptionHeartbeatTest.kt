package dev.pohunek.companion.protocol

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class SubscriptionHeartbeatTest {
    private val config = ClientConfig(connectTimeout = 5.seconds, requestTimeout = 5.seconds)

    @Test
    fun `a host that advertises a range gets a subscribe with the heartbeat`() = runBlocking {
        val requests = mutableListOf<JsonObject>()
        val subscription = withFakeDaemon(requests, flags = HEARTBEAT_RANGE) { route ->
            PohunekSubscription.open(route, config, Dispatchers.IO, heartbeat = 10.seconds)
        }
        try {
            assertEquals(10.seconds, subscription.heartbeat)
            assertEquals(listOf("host.inspect", "subscribe"), requests.map(::method))
            assertEquals(10_000, heartbeatMs(requests[1]))
        } finally {
            subscription.close()
        }
    }

    @Test
    fun `an interval outside the advertised range is clamped into it`() = runBlocking {
        val slow = mutableListOf<JsonObject>()
        val capped = withFakeDaemon(slow, flags = HEARTBEAT_RANGE) { route ->
            PohunekSubscription.open(route, config, Dispatchers.IO, heartbeat = 10.minutes)
        }
        try {
            assertEquals(90.seconds, capped.heartbeat)
            assertEquals(90_000, heartbeatMs(slow[1]))
        } finally {
            capped.close()
        }

        val fast = mutableListOf<JsonObject>()
        val raised = withFakeDaemon(fast, flags = HEARTBEAT_RANGE) { route ->
            PohunekSubscription.open(route, config, Dispatchers.IO, heartbeat = 1.milliseconds)
        }
        try {
            assertEquals(1.seconds, raised.heartbeat)
            assertEquals(1_000, heartbeatMs(fast[1]))
        } finally {
            raised.close()
        }
    }

    @Test
    fun `a host without the capability is subscribed without a heartbeat`() = runBlocking {
        val requests = mutableListOf<JsonObject>()
        val subscription = withFakeDaemon(requests, flags = """{"session_attention_isolation_supported":true}""") { route ->
            PohunekSubscription.open(route, config, Dispatchers.IO, heartbeat = 10.seconds)
        }
        try {
            assertNull(subscription.heartbeat)
            assertEquals(listOf("host.inspect", "subscribe"), requests.map(::method))
            assertEquals("null", params(requests[1]).toString())
        } finally {
            subscription.close()
        }
    }

    @Test
    fun `no heartbeat is asked for when the caller wants none`() = runBlocking {
        val requests = mutableListOf<JsonObject>()
        val subscription = withFakeDaemon(requests, flags = HEARTBEAT_RANGE) { route ->
            PohunekSubscription.open(route, config, Dispatchers.IO)
        }
        try {
            assertNull(subscription.heartbeat)
            // Nothing to negotiate, so the capability is not read at all and the envelope is the one older daemons already know.
            assertEquals(listOf("subscribe"), requests.map(::method))
            assertEquals("null", params(requests.single()).toString())
        } finally {
            subscription.close()
        }
    }

    /**
     * Runs [open] against a daemon that answers `host.inspect` with [flags] and confirms the subscription. The daemon's end stays open
     * after the confirmation, so the client sees a live stream rather than an end of stream.
     */
    private fun <T> withFakeDaemon(requests: MutableList<JsonObject>, flags: String, open: suspend (HostRoute) -> T): T =
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val failure = AtomicReference<Throwable?>(null)
            val daemon = thread { runCatching { serve(server, requests, flags) }.onFailure { failure.set(it) } }
            val route = HostRoute(InetAddress.getLoopbackAddress().hostAddress, server.localPort)
            val opened = try {
                runBlocking { open(route) }
            } catch (e: Throwable) {
                // A failure on the daemon's side explains the timeout the client reports far better than the timeout itself.
                failure.get()?.let { e.addSuppressed(it) }
                throw e
            }
            daemon.join(5_000)
            failure.get()?.let { throw it }
            opened
        }

    /** Answers `host.inspect` with [flags] and confirms the subscription; keeps its end of the socket open afterwards. */
    private fun serve(server: ServerSocket, requests: MutableList<JsonObject>, flags: String) {
        server.accept().use { socket ->
            val lines = socket.getInputStream().bufferedReader()
            val out = socket.getOutputStream()
            while (true) {
                val request = lines.readLine()?.let { Wire.json.parseToJsonElement(it).jsonObject } ?: return
                requests += request
                val id = request.getValue("id").jsonPrimitive.content
                val ok = if (method(request) == "host.inspect") flags else SUBSCRIBED
                out.write("""{"v":5,"id":"$id","ok":$ok}""".toByteArray() + NEWLINE)
                out.flush()
                if (method(request) == "subscribe") {
                    // Hold the stream open until the client closes it, so the subscription sees a live connection.
                    runCatching { lines.readLine() }
                    return
                }
            }
        }
    }

    private fun method(request: JsonObject) = request.getValue("method").jsonPrimitive.content

    private fun params(request: JsonObject) = request.getValue("params")

    private fun heartbeatMs(request: JsonObject) = params(request).jsonObject.getValue("heartbeat_ms").jsonPrimitive.int

    private companion object {
        val NEWLINE = byteArrayOf('\n'.code.toByte())
        const val SUBSCRIBED = """{"subscribed":true}"""
        const val HEARTBEAT_RANGE = """{"subscribe_heartbeat":{"min_ms":1000,"max_ms":90000}}"""
    }
}
