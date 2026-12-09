package dev.pohunek.companion.core.data.hosts

import android.util.AtomicFile
import dev.pohunek.companion.core.domain.hosts.ConfiguredHost
import dev.pohunek.companion.core.domain.hosts.hostProblem
import dev.pohunek.companion.protocol.HostRoute
import dev.pohunek.companion.protocol.ProtocolClientException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** Result of reading the hosts file. An [Unreadable] file is reported and never overwritten. */
sealed interface HostsLoad {
    /**
     * [removed] holds the routes the owner removed, until a route is configured again. It is written by the same file write as the hosts
     * it lists, so the two can never disagree: a route is either configured or marked removed. A marked route that the list holds anyway
     * is not one the owner removed any more.
     */
    data class Loaded(val hosts: List<ConfiguredHost>, val removed: Set<String> = emptySet()) : HostsLoad

    data class Unreadable(val reason: String) : HostsLoad
}

/** The hosts file could not be written, or it is unreadable and therefore protected from being replaced. */
class HostStoreException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** A file of [FORMAT_VERSION] or of [LEGACY_VERSION], which has no `removed` list. The JSON omits the list while it is empty. */
@Serializable
private data class HostsFile(val version: Int, val hosts: List<StoredHost>, val removed: List<String> = emptyList())

@Serializable
private data class StoredHost(val route: String, val label: String? = null)

/**
 * The configured hosts as JSON in the app's files directory, written atomically. A file whose hosts break the host rules (see
 * [hostProblem]) is reported as unreadable instead of being repaired.
 */
class HostStore(private val file: AtomicFile, private val ioDispatcher: CoroutineDispatcher) {
    suspend fun load(): HostsLoad = withContext(ioDispatcher) { read() }

    /** Replaces the stored hosts and the routes the owner removed, in one write. */
    suspend fun save(hosts: List<ConfiguredHost>, removed: Set<String> = emptySet()) {
        withContext(ioDispatcher) {
            (read() as? HostsLoad.Unreadable)?.let { throw HostStoreException("the hosts file is unreadable and is kept as it is: ${it.reason}") }
            write(HostsFile(FORMAT_VERSION, hosts.map { StoredHost(it.route.toString(), it.label) }, removed.sorted()))
        }
    }

    private fun read(): HostsLoad {
        // AtomicFile.readFully falls back to the backup left by an interrupted write.
        if (!file.baseFile.exists() && !File(file.baseFile.path + BACKUP_SUFFIX).exists()) return HostsLoad.Loaded(emptyList())
        return try {
            decode(JSON.decodeFromString(HostsFile.serializer(), file.readFully().decodeToString()))
        } catch (e: IOException) {
            HostsLoad.Unreadable(e.message ?: e.javaClass.simpleName)
        } catch (e: SerializationException) {
            HostsLoad.Unreadable("invalid content: ${e.message}")
        } catch (e: ProtocolClientException.InvalidRoute) {
            HostsLoad.Unreadable(e.message.orEmpty())
        }
    }

    private fun decode(stored: HostsFile): HostsLoad {
        val removedAllowed = stored.version == FORMAT_VERSION || (stored.version == LEGACY_VERSION && stored.removed.isEmpty())
        if (!removedAllowed) return HostsLoad.Unreadable("unsupported format version ${stored.version}")
        val hosts = stored.hosts.map { ConfiguredHost(HostRoute.parse(it.route), it.label) }
        // A route the file also configures was not removed, whatever the marker says.
        val configured = hosts.mapTo(HashSet()) { it.route.toString() }
        val removed = stored.removed.mapTo(HashSet()) { HostRoute.parse(it).toString() }.minus(configured)
        return hostProblem(hosts)?.let { HostsLoad.Unreadable(it.message) } ?: HostsLoad.Loaded(hosts, removed)
    }

    private fun write(content: HostsFile) {
        val out = try {
            file.startWrite()
        } catch (e: IOException) {
            throw HostStoreException("cannot write the hosts file: ${e.message}", e)
        }
        try {
            out.write(JSON.encodeToString(HostsFile.serializer(), content).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw HostStoreException("cannot write the hosts file: ${e.message}", e)
        }
    }

    private companion object {
        /** Format of the hosts file, not a tunable: it gains the `removed` list, which only a build that knows the key may read. */
        const val FORMAT_VERSION = 2

        /** Format of a file that lists hosts only; it is read and written as [FORMAT_VERSION] from now on. */
        const val LEGACY_VERSION = 1

        /** Suffix of the backup file android.util.AtomicFile keeps while writing. */
        const val BACKUP_SUFFIX = ".bak"

        val JSON = Json { explicitNulls = false }
    }
}
