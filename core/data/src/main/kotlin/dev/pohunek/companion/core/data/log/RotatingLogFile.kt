package dev.pohunek.companion.core.data.log

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Append-only line file bounded by size: when a line would push the active file past the current maximum, the active file replaces the one
 * previous file (`NAME.1`) and a new active file starts. The two files together never exceed twice the maximum, which is read at every append. Not thread-safe;
 * [JsonLineLog] serialises access.
 */
class RotatingLogFile(private val directory: File, private val name: String, private val maxBytesSource: () -> Long) {
    constructor(directory: File, name: String, maxBytes: Long) : this(directory, name, { maxBytes })

    private val active = File(directory, name)
    private val previous = File(directory, "$name.1")

    /** [line] is one complete line including its terminator; a line longer than the maximum is refused. */
    fun append(line: ByteArray) {
        val maxBytes = maxBytesSource()
        require(maxBytes > 0) { "maxBytes must be greater than 0, got $maxBytes" }
        if (line.size > maxBytes) throw IOException("log line of ${line.size} bytes exceeds the limit of $maxBytes bytes")
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("cannot create the log directory")
        if (active.length() + line.size > maxBytes) rotate()
        active.appendBytes(line)
    }

    /**
     * Opens both files at the length they have now, for [Snapshot.copyTo]. A line appended later lies past the recorded length, and a rotation
     * or a [clear] keeps the opened files readable, so the caller can copy what was logged so far without holding the monitor. The caller holds it.
     */
    fun snapshot(): Snapshot = Snapshot(
        listOf(previous, active).mapNotNull { file -> if (file.exists()) Snapshot.Part(file.inputStream(), file.length()) else null },
    )

    /** Deletes both files; a missing file is fine. */
    @Throws(IOException::class)
    fun clear() {
        for (file in listOf(previous, active)) if (file.exists() && !file.delete()) throw IOException("cannot remove ${file.name}")
    }

    private fun rotate() {
        if (previous.exists() && !previous.delete()) throw IOException("cannot remove the previous log file")
        if (active.exists() && !active.renameTo(previous)) throw IOException("cannot rotate the log file")
    }

    /** The content both files held when [RotatingLogFile.snapshot] opened them, oldest line first; closing it closes the files. */
    class Snapshot internal constructor(private val parts: List<Part>) : Closeable {
        internal class Part(val stream: InputStream, val bytes: Long)

        /** Writes the content to [out], oldest line first, and leaves [out] open. Returns the bytes written. */
        @Throws(IOException::class)
        fun copyTo(out: OutputStream): Long {
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            var written = 0L
            for (part in parts) {
                var remaining = part.bytes
                while (remaining > 0) {
                    val read = part.stream.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    if (read <= 0) break // nothing is left of a file that is shorter than recorded
                    out.write(buffer, 0, read)
                    remaining -= read
                    written += read
                }
            }
            return written
        }

        override fun close() {
            for (part in parts) part.stream.close()
        }
    }

    private companion object {
        const val COPY_BUFFER_BYTES = 8192
    }
}
