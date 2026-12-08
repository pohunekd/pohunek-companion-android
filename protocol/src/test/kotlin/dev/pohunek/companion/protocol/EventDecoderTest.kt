package dev.pohunek.companion.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EventDecoderTest {
    private fun decode(name: String) = EventDecoder.decode(Fixtures.captured(name))

    @Test
    fun `each modelled session event decodes to its type with the snapshot`() {
        val created = decode("session_created") as DaemonEvent.SessionCreated
        assertEquals("capture-a", created.session.name)
        assertEquals(SessionState.Running, created.session.state)
        val runtime = created.session.runtime
        assertEquals(RuntimeState.Live, runtime?.state)
        assertEquals("1", runtime?.runtimeGeneration)
        assertNull(runtime?.lossReason)

        assertEquals("capture-b", (decode("session_updated") as DaemonEvent.SessionUpdated).session.name)
        val stopped = decode("session_stopped") as DaemonEvent.SessionStopped
        assertEquals(SessionState.Stopped, stopped.session.state)
        assertEquals(RuntimeState.Terminal, stopped.session.runtime?.state)
        assertTrue(decode("session_removed") is DaemonEvent.SessionRemoved)
        assertTrue(decode("session_runtime_reconnected") is DaemonEvent.SessionRuntimeReconnected)
        val lost = decode("session_runtime_lost") as DaemonEvent.SessionRuntimeLost
        assertEquals(RuntimeState.Lost, lost.session.runtime?.state)
        assertEquals("runtime_lost", lost.session.runtime?.lossReason)
        val conflict = decode("session_runtime_conflict") as DaemonEvent.SessionRuntimeConflict
        assertEquals(RuntimeState.Conflict, conflict.session.runtime?.state)
        val recovered = decode("session_native_recovered") as DaemonEvent.SessionNativeRecovered
        assertEquals("2", recovered.session.runtime?.runtimeGeneration)
        assertEquals("runtime-recovered-0001", recovered.workerInstanceId)
        assertEquals(recovered.previousWorkerInstanceId, (decode("session_created") as DaemonEvent.SessionCreated).session.runtime?.workerInstanceId)
    }

    @Test
    fun `a lag notice decodes with its channel and the number of events the daemon dropped`() {
        val session = decode("subscription_lagged") as DaemonEvent.SubscriptionLagged
        assertEquals(SubscriptionChannel.Session, session.channel)
        assertEquals(7L, session.skipped)

        val notification = decode("subscription_lagged_notification") as DaemonEvent.SubscriptionLagged
        assertEquals(SubscriptionChannel.Notification, notification.channel)
        assertEquals(1L, notification.skipped)
    }

    @Test
    fun `a lag notice on a channel this build does not model still says events were dropped`() {
        val line = Fixtures.captured("subscription_lagged").replace("\"session\"", "\"package\"")
        val event = EventDecoder.decode(line) as DaemonEvent.SubscriptionLagged
        assertEquals(SubscriptionChannel.Unknown, event.channel)
        assertEquals(7L, event.skipped)
    }

    @Test
    fun `a lag notice with a wrong payload decodes to Malformed`() {
        assertTrue(EventDecoder.decode("""{"v":5,"event":"subscription_lagged","channel":"session"}""") is DaemonEvent.Malformed)
        assertTrue(EventDecoder.decode("""{"v":5,"event":"subscription_lagged","skipped":3}""") is DaemonEvent.Malformed)
        assertTrue(EventDecoder.decode("""{"v":5,"event":"subscription_lagged","channel":"session","skipped":"many"}""") is DaemonEvent.Malformed)
        assertTrue(EventDecoder.decode("""{"v":5,"event":"subscription_lagged","channel":"session","skipped":1.5}""") is DaemonEvent.Malformed)
        assertTrue(EventDecoder.decode("""{"v":5,"event":"subscription_lagged","channel":7,"skipped":3}""") is DaemonEvent.Malformed)
    }

    @Test
    fun `a heartbeat decodes and carries nothing`() {
        assertEquals(DaemonEvent.Heartbeat, decode("heartbeat"))
    }

    @Test
    fun `an unknown event name decodes to Unknown`() {
        assertEquals(DaemonEvent.Unknown("session_future_thing"), decode("unknown_event"))
        assertEquals(DaemonEvent.Unknown("session_future_thing"), EventDecoder.decode("""{"v":5,"event":"session_future_thing","x":1}"""))
    }

    @Test
    fun `the captured session list decodes with its runtime`() {
        val sessions = ResponseDecoder().decode(Fixtures.captured("session-list-response"), "req-1").decodeResult(sessionListSerializer)
        assertEquals(RuntimeState.Lost, sessions.single { it.name == "alpha-agent" }.runtime?.state)
        assertTrue(sessions.all { it.runtime != null })
    }

    @Test
    fun `a snapshot event with an unmodelled enum value still carries the session`() {
        val line = Fixtures.captured("session_updated").replace("\"running\"", "\"levitating\"")
        val event = EventDecoder.decode(line) as DaemonEvent.SessionUpdated
        assertEquals(SessionState.Unknown, event.session.state)
    }

    @Test
    fun `a modelled event with a wrong payload decodes to Malformed and leaves the stream usable`() {
        assertTrue(EventDecoder.decode("""{"v":5,"event":"session_updated"}""") is DaemonEvent.Malformed)
        assertTrue(EventDecoder.decode("""{"v":5,"event":"session_updated","session":{"id":"s"}}""") is DaemonEvent.Malformed)
    }

    @Test
    fun `a runtime without worker ids decodes`() {
        val session = Wire.json.parseToJsonElement(Fixtures.captured("session_updated")).jsonObject.getValue("session").jsonObject
        val runtime = buildJsonObject {
            put("state", "live")
            put("runtime_generation", "1")
        }
        val line = buildJsonObject {
            put("v", 5)
            put("event", "session_updated")
            put("session", JsonObject(session + ("runtime" to runtime)))
        }.toString()
        val event = EventDecoder.decode(line) as DaemonEvent.SessionUpdated
        assertNull(event.session.runtime?.workerId)
        assertNull(event.session.runtime?.workerInstanceId)
    }

    @Test
    fun `malformed event lines are typed failures`() {
        assertThrows(ProtocolClientException.MalformedEvent::class.java) { EventDecoder.decode("not json") }
        assertThrows(ProtocolClientException.MalformedEvent::class.java) { EventDecoder.decode("""{"v":5}""") }
        assertThrows(ProtocolClientException.MalformedEvent::class.java) { EventDecoder.decode("""{"v":5,"event":""}""") }
        assertThrows(ProtocolClientException.MalformedEvent::class.java) { EventDecoder.decode("{\"v\":5,\"event\":\"a\\nb\"}") }
        assertThrows(ProtocolClientException.VersionMismatch::class.java) { EventDecoder.decode("""{"v":6,"event":"session_updated"}""") }
    }
}
