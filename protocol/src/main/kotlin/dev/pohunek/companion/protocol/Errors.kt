package dev.pohunek.companion.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException

@Serializable(with = ErrorClassSerializer::class)
enum class ErrorClass(override val wire: String, override val isUnknown: Boolean = false) : WireEnum {
    Configuration("configuration"),
    Daemon("daemon"),
    Transport("transport"),
    Runtime("runtime"),
    Discovery("discovery"),
    Unknown("", true),
}

internal object ErrorClassSerializer : WireEnumSerializer<ErrorClass>("ErrorClass", ErrorClass.entries, ErrorClass.Unknown)

/** Error body of a response; the set of `code` values is open. */
@Serializable
data class ProtocolError(
    @SerialName("class") val errorClass: ErrorClass,
    val code: String,
    val msg: String,
    val recover: String? = null,
) {
    val isVersionMismatch: Boolean get() = errorClass == ErrorClass.Daemon && code == VERSION_MISMATCH_CODE

    /**
     * A `session.resize` attributed to an attach stream that is not the session's owner; the daemon refuses it and leaves the PTY
     * untouched. Absent `attach`, a resize is a control-plane resize and always applies, so it is never refused this way.
     */
    val isNotAttachOwner: Boolean get() = errorClass == ErrorClass.Daemon && code == NOT_ATTACH_OWNER_CODE

    companion object {
        const val VERSION_MISMATCH_CODE: String = "version_mismatch"
        const val NOT_ATTACH_OWNER_CODE: String = "not_attach_owner"
    }
}

/** The typed failure of a daemon [ProtocolError]; every code without a type of its own stays [ProtocolClientException.Daemon]. */
fun ProtocolError.asClientException(): ProtocolClientException =
    if (isNotAttachOwner) ProtocolClientException.NotAttachOwner(this) else ProtocolClientException.Daemon(this)

/** Every failure of a request or of opening a connection. */
sealed class ProtocolClientException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** The daemon answered with an `err` body. */
    open class Daemon(val error: ProtocolError, message: String = describe(error)) : ProtocolClientException(message) {
        companion object {
            fun describe(error: ProtocolError): String = "daemon error ${error.errorClass.name.lowercase()}/${error.code}: ${error.msg}"
        }
    }

    /**
     * A `session.resize` attributed to an attach stream that is not the session's owner: the daemon refused it and left the PTY
     * untouched. It is a [Daemon] refusal, so the connection stays usable and every handler of a daemon refusal still sees it.
     */
    class NotAttachOwner(error: ProtocolError) : Daemon(error, "session.resize refused, the attach stream is not the owner: ${error.msg}")

    /**
     * No common protocol version: the daemon answered `daemon/version_mismatch` ([error] is set), or its response selected a version
     * outside [offered] or different from the one the connection already fixed ([daemonVersion]).
     */
    class VersionMismatch(val offered: ProtocolVersionRange, val daemonVersion: Int?, val error: ProtocolError?) :
        ProtocolClientException(
            "client protocol $offered is incompatible with the daemon" +
                (daemonVersion?.let { " (selected protocol $it)" } ?: "") + (error?.let { ": ${it.msg}" } ?: ""),
        )

    class InvalidRoute(val route: String, detail: String) : ProtocolClientException("invalid host route '$route': $detail")

    /** The TCP connection could not be opened. */
    class ConnectionFailed(val route: HostRoute, cause: Throwable) : ProtocolClientException("cannot connect to $route: ${describe(cause)}", cause) {
        private companion object {
            fun describe(cause: Throwable): String = when {
                cause is UnknownHostException || cause is UnresolvedAddressException -> "the host name cannot be resolved"
                else -> cause.message?.takeUnless { it.isBlank() } ?: cause.javaClass.simpleName
            }
        }
    }

    class ConnectTimeout(val route: HostRoute, val timeoutMillis: Long) : ProtocolClientException("connecting to $route timed out after $timeoutMillis ms")

    /**
     * The platform kept the connection off the local network: without the local network permission Android 17 drops the packets to a
     * local or overlay address before they leave, so the attempt only fails or times out. The cause is that failure.
     */
    class LocalNetworkBlocked(val route: HostRoute, blocked: ProtocolClientException) :
        ProtocolClientException("cannot reach $route: the local network permission is not granted", blocked) {
        companion object {
            /** Code the app names its own denial with; no daemon sends it, because the packets never leave the phone. */
            const val CODE: String = "local_network_blocked"
        }
    }

    /** No response within the request timeout; the request may have been applied. */
    class RequestTimeout(val timeoutMillis: Long) : ProtocolClientException("no response within $timeoutMillis ms; the request may have been applied")

    /** An open connection did not answer a liveness probe in time: it is presumed dead although no FIN or RST arrived. */
    class LivenessTimeout(val timeoutMillis: Long) :
        ProtocolClientException("the daemon did not answer a liveness check within $timeoutMillis ms")

    /** The connection broke or ended before a complete response arrived. */
    class ConnectionLost(detail: String, cause: Throwable? = null) : ProtocolClientException("connection lost: $detail", cause)

    /** A control line exceeded the cap or was not valid UTF-8. */
    class Framing(detail: String, cause: Throwable? = null) : ProtocolClientException("protocol framing error: $detail", cause)

    /** The line is not a valid response envelope, or the result does not match the documented shape. */
    class MalformedResponse(detail: String, cause: Throwable? = null) : ProtocolClientException("malformed response: $detail", cause)

    /** A subscription line is not a valid event envelope (not JSON, no `v` or `event`, an invalid event name). */
    class MalformedEvent(detail: String, cause: Throwable? = null) : ProtocolClientException("malformed event: $detail", cause)

    class ResponseIdMismatch(val expected: String, val actual: String) : ProtocolClientException("response id '$actual' does not answer request '$expected'")

    /** An earlier failure left the connection in an undefined state; open a new one. */
    class ConnectionUnusable(detail: String) : ProtocolClientException("connection is unusable: $detail")
}
