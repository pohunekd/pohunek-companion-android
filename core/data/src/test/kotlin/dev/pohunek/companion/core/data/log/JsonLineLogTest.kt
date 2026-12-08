package dev.pohunek.companion.core.data.log

import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.LogLevel
import dev.pohunek.companion.core.domain.log.info
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class JsonLineLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC)

    private fun log(directory: File, maxBytes: Long = 10_000L) =
        JsonLineLog(RotatingLogFile(directory, "app.log", maxBytes), clock, HostKeyer(ByteArray(HOST_KEY_SALT_BYTES) { 7 }), null) {}

    private fun events(bytes: ByteArray): List<String> = bytes.decodeToString().lines().filter { it.isNotEmpty() }
        .map { line -> Json.parseToJsonElement(line).jsonObject.getValue("event").jsonPrimitive.content }

    private fun await(label: String, latch: CountDownLatch) = assertTrue(label, latch.await(WAIT_SECONDS, TimeUnit.SECONDS))

    @Test
    fun `a line is one object with the envelope first and fields escaped`() {
        val line = JsonLineLog.format(
            clock,
            LogLevel.Warn,
            "attach.failed",
            listOf(LogField.sessionId("a\"b\nc"), LogField.number("ts", 1), LogField.number("attempt", 2)),
        )
        assertEquals("""{"ts":"2026-01-02T03:04:05Z","level":"warn","event":"attach.failed","session":"a\"b\nc","attempt":2}""", line)
    }

    @Test
    fun `logging does not wait for a running export`() {
        val directory = folder.newFolder("logs")
        val log = log(directory)
        log.info("event.first")
        val gate = GatedOutputStream()
        val exported = AtomicLong(-1L)
        val exporter = thread(name = "export") { exported.set(log.exportTo(gate)) }
        var logging: Thread? = null
        try {
            await("the export must reach its first write", gate.entered)
            val logged = CountDownLatch(1)
            logging = thread(name = "logging") {
                log.info("event.second")
                logged.countDown()
            }
            await("log() must return while the copy runs", logged)
        } finally {
            gate.proceed()
            exporter.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))
            logging?.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))
        }
        assertEquals(exported.get(), gate.written().size.toLong())
        assertEquals(listOf("event.first"), events(gate.written()))
        assertEquals(listOf("event.first", "event.second"), events(File(directory, "app.log").readBytes()))
    }

    @Test
    fun `an export keeps the lines logged before it while the log rotates during the copy`() {
        val directory = folder.newFolder("logs")
        val log = log(directory, maxBytes = 200L)
        for (n in 1..5) log.info("event.$n")
        val gate = GatedOutputStream()
        val exported = AtomicLong(-1L)
        val exporter = thread(name = "export") { exported.set(log.exportTo(gate)) }
        var appending: Thread? = null
        try {
            await("the export must reach its first write", gate.entered)
            val appended = CountDownLatch(1)
            appending = thread(name = "append") {
                for (n in 6..25) log.info("event.$n")
                appended.countDown()
            }
            await("log() must return while the copy runs", appended)
        } finally {
            gate.proceed()
            exporter.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))
            appending?.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))
        }
        assertTrue("the rotated file must have taken part", File(directory, "app.log.1").exists())
        assertEquals(exported.get(), gate.written().size.toLong())
        assertEquals((1..5).map { "event.$it" }, events(gate.written()))
        val kept = File(directory, "app.log.1").readBytes() + File(directory, "app.log").readBytes()
        assertEquals("event.25", events(kept).last())
    }

    /** An [OutputStream] whose first write waits for the test, so a copy can be held open in the middle of its writes. */
    private class GatedOutputStream : OutputStream() {
        val entered = CountDownLatch(1)
        private val releasing = CountDownLatch(1)
        private val sink = ByteArrayOutputStream()

        override fun write(b: Int) {
            write(byteArrayOf(b.toByte()), 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            entered.countDown()
            releasing.await()
            sink.write(b, off, len)
        }

        fun proceed() = releasing.countDown()

        fun written(): ByteArray = sink.toByteArray()
    }

    private companion object {
        const val WAIT_SECONDS = 5L
    }
}
