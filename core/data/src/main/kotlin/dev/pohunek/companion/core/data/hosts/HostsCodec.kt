package dev.pohunek.companion.core.data.hosts

import dev.pohunek.companion.core.domain.hosts.ConfiguredHost
import dev.pohunek.companion.core.domain.hosts.hostProblem
import dev.pohunek.companion.protocol.HostRoute
import dev.pohunek.companion.protocol.ProtocolClientException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * The JSON form of the hosts file: the configured hosts and, since [FORMAT_VERSION], the routes the owner removed. The removal list is
 * written by the same file write as the hosts, so a crash can never leave a removed route configured and unmarked, or a configured one
 * marked; it is omitted while it is empty, so a file of a list without removals keeps the shape of [LEGACY_VERSION].
 */
internal object HostsCodec {
    /** The format this build writes. */
    const val FORMAT_VERSION = 2

    /** The format that lists hosts only; such a file is read and the next write moves it to [FORMAT_VERSION]. */
    const val LEGACY_VERSION = 1

    @Serializable
    private data class HostsFile(val version: Int, val hosts: List<StoredHost>, val removed: List<String> = emptyList())

    @Serializable
    private data class StoredHost(val route: String, val label: String? = null)

    private val json = Json { explicitNulls = false }

    fun encode(hosts: List<ConfiguredHost>, removed: Set<String>): String = json.encodeToString(
        HostsFile.serializer(),
        HostsFile(FORMAT_VERSION, hosts.map { StoredHost(it.route.toString(), it.label) }, removed.sorted()),
    )

    fun decode(text: String): HostsLoad {
        val file = try {
            json.decodeFromString(HostsFile.serializer(), text)
        } catch (e: SerializationException) {
            return HostsLoad.Unreadable("invalid content: ${e.message.orEmpty().lineSequence().first()}")
        }
        // Only a version 1 file that carries no removal list is a file this build can read as it is.
        val hostsOnly = file.version == LEGACY_VERSION && file.removed.isEmpty()
        if (file.version != FORMAT_VERSION && !hostsOnly) return HostsLoad.Unreadable("unsupported format version ${file.version}")
        val hosts = try {
            file.hosts.map { ConfiguredHost(HostRoute.parse(it.route), it.label) }
        } catch (e: ProtocolClientException.InvalidRoute) {
            return HostsLoad.Unreadable(e.message.orEmpty())
        }
        hostProblem(hosts)?.let { return HostsLoad.Unreadable(it.message) }
        // A route the file also configures was not removed after all, whatever the marker says.
        val configured = hosts.mapTo(HashSet()) { it.route.toString() }
        val removed = try {
            file.removed.mapTo(HashSet()) { HostRoute.parse(it).toString() }
        } catch (e: ProtocolClientException.InvalidRoute) {
            return HostsLoad.Unreadable(e.message.orEmpty())
        }
        return HostsLoad.Loaded(hosts, removed - configured)
    }
}
