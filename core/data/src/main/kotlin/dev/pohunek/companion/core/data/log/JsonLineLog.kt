package dev.pohunek.companion.core.data.log

import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.LogLevel
import dev.pohunek.companion.core.domain.log.LogValue
import dev.pohunek.companion.protocol.HostRoute
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.io.OutputStream
import java.time.Clock

/** Receives every line that was formatted, for example to mirror it to logcat. */
fun interface LogMirror {
    fun write(level: LogLevel, event: String, line: String)
}

/**
 * Writes each event as one JSON object per line: `ts` (ISO-8601 UTC from [clock]), `level`, `event`, then the fields. A field named like
 * one of those keys is dropped, so a line always keeps its envelope. Write failures go to [onWriteFailure]; they never reach the caller.
 */
class JsonLineLog(
    private val file: RotatingLogFile,
    private val clock: Clock,
    private val hostKeyer: HostKeyer,
    private val mirror: LogMirror?,
    private val onWriteFailure: (IOException) -> Unit,
) : AppLog {
    override fun hostKeyField(route: HostRoute): LogField = hostKeyer.key(route)

    override fun log(level: LogLevel, event: String, fields: List<LogField>) {
        val line = format(clock, level, event, fields)
        mirror?.write(level, event, line)
        synchronized(file) {
            try {
                file.append((line + "\n").encodeToByteArray())
            } catch (e: IOException) {
                onWriteFailure(e)
            }
        }
    }

    /**
     * Writes every kept line, oldest first, as of one instant into [out] and returns the bytes written; [out] stays open. The monitor is held
     * only to open the snapshot, so a concurrent [log] waits for that and not for the copy.
     */
    @Throws(IOException::class)
    fun exportTo(out: OutputStream): Long {
        val snapshot = synchronized(file) { file.snapshot() }
        return snapshot.use { it.copyTo(out) }
    }

    companion object {
        private val ENVELOPE = setOf("ts", "level", "event")

        /** The JSON line for one event, without its terminator. */
        fun format(clock: Clock, level: LogLevel, event: String, fields: List<LogField>): String {
            val content = LinkedHashMap<String, JsonElement>()
            content["ts"] = JsonPrimitive(clock.instant().toString())
            content["level"] = JsonPrimitive(level.name.lowercase())
            content["event"] = JsonPrimitive(event)
            for (field in fields) {
                if (field.name in ENVELOPE) continue
                content[field.name] = when (val value = field.value) {
                    is LogValue.Text -> JsonPrimitive(value.value)
                    is LogValue.Number -> JsonPrimitive(value.value)
                }
            }
            return JsonObject(content).toString()
        }
    }
}
