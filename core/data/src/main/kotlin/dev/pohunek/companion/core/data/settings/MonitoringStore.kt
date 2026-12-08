package dev.pohunek.companion.core.data.settings

import android.util.AtomicFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** Result of reading the background-monitoring file. */
sealed interface MonitoringLoad {
    /** [on] is the last state the owner set; off when the file does not exist. */
    data class Loaded(val on: Boolean) : MonitoringLoad

    data class Unreadable(val reason: String) : MonitoringLoad
}

/** The background-monitoring file could not be written. */
class MonitoringStoreException(message: String, cause: Throwable? = null) : Exception(message, cause)

@Serializable
private data class MonitoringFile(val version: Int, val enabled: Boolean)

/**
 * Whether the owner turned background monitoring on, as JSON in the app's files directory, written atomically. The switch is not a
 * tunable: it is a choice of the owner, not a value of the protocol client, so it lives in its own file.
 */
class MonitoringStore(private val file: AtomicFile, private val ioDispatcher: CoroutineDispatcher) {
    private val writes = Mutex()

    /** Blocking: the file holds one flag and is read once, at start-up, before the service may be started. */
    fun load(): MonitoringLoad {
        // AtomicFile.readFully falls back to the backup left by an interrupted write.
        if (!file.baseFile.exists() && !File(file.baseFile.path + BACKUP_SUFFIX).exists()) return MonitoringLoad.Loaded(false)
        return try {
            decode(JSON.decodeFromString(MonitoringFile.serializer(), file.readFully().decodeToString()))
        } catch (e: IOException) {
            MonitoringLoad.Unreadable(e.message ?: e.javaClass.simpleName)
        } catch (e: SerializationException) {
            MonitoringLoad.Unreadable("invalid content: ${e.message}")
        }
    }

    /** Replaces the stored flag, also when the file is unreadable: that is how the owner discards it. One write at a time: a refused
     * start stores off while the switch may still be storing on, and `AtomicFile` is not thread-safe. */
    suspend fun save(on: Boolean) {
        withContext(ioDispatcher) { writes.withLock { write(MonitoringFile(FORMAT_VERSION, on)) } }
    }

    private fun decode(stored: MonitoringFile): MonitoringLoad {
        if (stored.version != FORMAT_VERSION) return MonitoringLoad.Unreadable("unsupported format version ${stored.version}")
        return MonitoringLoad.Loaded(stored.enabled)
    }

    private fun write(content: MonitoringFile) {
        val out = try {
            file.startWrite()
        } catch (e: IOException) {
            throw MonitoringStoreException("cannot write the monitoring file: ${e.message}", e)
        }
        try {
            out.write(JSON.encodeToString(MonitoringFile.serializer(), content).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw MonitoringStoreException("cannot write the monitoring file: ${e.message}", e)
        }
    }

    private companion object {
        /** Format of the monitoring file, not the flag itself. */
        const val FORMAT_VERSION = 1

        /** Suffix of the backup file android.util.AtomicFile keeps while writing. */
        const val BACKUP_SUFFIX = ".bak"

        val JSON = Json
    }
}
