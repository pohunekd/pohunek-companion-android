package dev.pohunek.companion.core.data.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

class RotatingLogFileTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun line(n: Int) = "line-%04d-xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx\n".format(n).encodeToByteArray()

    /** The numbers of the lines in [bytes], in order. */
    private fun numbers(bytes: ByteArray) = bytes.decodeToString().lines().filter { it.isNotEmpty() }
        .map { line -> line.substringAfter("line-").substringBefore("-").toInt() }

    @Test
    fun `rotation keeps one previous file and stays under twice the limit`() {
        val dir = folder.newFolder("logs")
        val max = 500L
        val log = RotatingLogFile(dir, "app.log", max)
        for (n in 1..100) {
            log.append(line(n))
            val total = dir.listFiles().orEmpty().sumOf { it.length() }
            assertTrue("total $total", total < 2 * max)
        }
        assertEquals(setOf("app.log", "app.log.1"), dir.list().orEmpty().toSet())
        assertTrue(File(dir, "app.log").length() <= max)
        assertTrue(File(dir, "app.log.1").length() <= max)
        assertTrue(File(dir, "app.log").readText().trimEnd().endsWith("line-0100-xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"))
        val kept = (File(dir, "app.log.1").readLines() + File(dir, "app.log").readLines())
        assertEquals(kept.sorted(), kept)
        assertEquals(kept.size, kept.toSet().size)
    }

    @Test
    fun `a new instance continues the existing active file`() {
        val dir = folder.newFolder("logs")
        RotatingLogFile(dir, "app.log", 500).append(line(1))
        RotatingLogFile(dir, "app.log", 500).append(line(2))
        assertEquals(2, File(dir, "app.log").readLines().size)
        assertFalse(File(dir, "app.log.1").exists())
    }

    @Test
    fun `a snapshot writes the rotated file before the active one`() {
        val dir = folder.newFolder("logs")
        val log = RotatingLogFile(dir, "app.log", 120)
        for (n in 1..5) log.append(line(n))
        assertTrue(File(dir, "app.log.1").exists())
        val out = ByteArrayOutputStream()

        val written = log.snapshot().use { it.copyTo(out) }

        val expected = File(dir, "app.log.1").readBytes() + File(dir, "app.log").readBytes()
        assertEquals(expected.size.toLong(), written)
        assertEquals(expected.toList(), out.toByteArray().toList())
        assertEquals(listOf(3, 4, 5), numbers(out.toByteArray()))
    }

    @Test
    fun `a snapshot of a log that was never written copies nothing`() {
        val log = RotatingLogFile(File(folder.root, "none"), "app.log", 120)
        val out = ByteArrayOutputStream()
        assertEquals(0L, log.snapshot().use { it.copyTo(out) })
        assertEquals(0, out.size())
    }

    @Test
    fun `a snapshot keeps reading its files while the log rotates`() {
        val dir = folder.newFolder("logs")
        val log = RotatingLogFile(dir, "app.log", 120)
        for (n in 1..5) log.append(line(n))
        val snapshot = log.snapshot()

        for (n in 6..30) log.append(line(n))

        val out = ByteArrayOutputStream()
        val written = snapshot.use { it.copyTo(out) }
        assertEquals(written, out.size().toLong())
        assertEquals(listOf(3, 4, 5), numbers(out.toByteArray()))
        assertEquals(30, numbers(File(dir, "app.log.1").readBytes() + File(dir, "app.log").readBytes()).last())
    }

    @Test
    fun `closing a snapshot closes every file and reports the first failure`() {
        val first = FailingStream(IOException("first close"))
        val second = FailingStream(IOException("second close"))
        val snapshot = RotatingLogFile.Snapshot(listOf(RotatingLogFile.Snapshot.Part(first, 0), RotatingLogFile.Snapshot.Part(second, 0)))

        val failure = assertThrows(IOException::class.java) { snapshot.close() }

        assertEquals("first close", failure.message)
        assertEquals(listOf("second close"), failure.suppressed.map { it.message })
        assertTrue("both files must be closed", first.closed && second.closed)
    }

    /** An [InputStream] whose [close] fails, to see a snapshot close what it opened. */
    private class FailingStream(private val failure: IOException) : InputStream() {
        var closed = false

        override fun read(): Int = -1

        override fun close() {
            closed = true
            throw failure
        }
    }

    @Test
    fun `a line longer than the limit is refused`() {
        val log = RotatingLogFile(folder.newFolder("logs"), "app.log", 10)
        try {
            log.append(line(1))
            error("expected IOException")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("exceeds"))
        }
    }
}
