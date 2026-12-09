package dev.pohunek.companion.core.data.hosts

import android.util.AtomicFile
import dev.pohunek.companion.core.domain.hosts.ConfiguredHost
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Result of reading the hosts file. An [Unreadable] file is reported and never overwritten. */
sealed interface HostsLoad {
    /**
     * [removed] holds the routes the owner removed, until a route is configured again. It comes from the same file write as the hosts it
     * lists, so the two can never disagree: a route is either configured or marked removed. A marked route the list holds anyway is not
     * one the owner removed any more.
     */
    data class Loaded(val hosts: List<ConfiguredHost>, val removed: Set<String> = emptySet()) : HostsLoad

    data class Unreadable(val reason: String) : HostsLoad
}

/** The hosts file could not be written, or it is unreadable and therefore protected from being replaced. */
class HostStoreException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The configured hosts as JSON in the app's files directory, written atomically, together with the routes the owner removed (see
 * [HostsCodec]). A file whose hosts break the host rules (see `hostProblem`) is reported as unreadable instead of being repaired.
 */
class HostStore(private val file: AtomicFile, private val ioDispatcher: CoroutineDispatcher) {
    suspend fun load(): HostsLoad = withContext(ioDispatcher) { read() }

    /** Replaces the stored hosts and the routes the owner removed, in one write. */
    suspend fun save(hosts: List<ConfiguredHost>, removed: Set<String> = emptySet()) {
        withContext(ioDispatcher) {
            (read() as? HostsLoad.Unreadable)?.let { throw HostStoreException("the hosts file is unreadable and is kept as it is: ${it.reason}") }
            write(HostsCodec.encode(hosts, removed).encodeToByteArray())
        }
    }

    private fun read(): HostsLoad {
        // AtomicFile.readFully falls back to the backup left by an interrupted write.
        if (!file.baseFile.exists() && !File(file.baseFile.path + BACKUP_SUFFIX).exists()) return HostsLoad.Loaded(emptyList())
        return try {
            HostsCodec.decode(file.readFully().decodeToString(throwOnInvalidSequence = true))
        } catch (e: IOException) {
            HostsLoad.Unreadable(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun write(bytes: ByteArray) {
        val out = try {
            file.startWrite()
        } catch (e: IOException) {
            throw HostStoreException("cannot write the hosts file: ${e.message}", e)
        }
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw HostStoreException("cannot write the hosts file: ${e.message}", e)
        }
    }

    private companion object {
        /** Suffix of the backup file android.util.AtomicFile keeps while writing. */
        const val BACKUP_SUFFIX = ".bak"
    }
}
