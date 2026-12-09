package dev.pohunek.companion.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Terminal geometry in cells; both sides are positive and fit the daemon's 16-bit fields. */
@Serializable
data class TerminalDimensions(val cols: Int, val rows: Int) {
    init {
        require(cols in DIMENSION_RANGE && rows in DIMENSION_RANGE) { "terminal dimensions must be 1 to $MAX_DIMENSION cells, got ${cols}x$rows" }
    }

    companion object {
        private const val MAX_DIMENSION = 65_535
        private val DIMENSION_RANGE = 1..MAX_DIMENSION
    }
}

/** Result of `session.attach`: the one-shot id the attach connection redeems, and the role the daemon resolved (#2533). */
@Serializable
data class SessionAttachResult(
    @SerialName("stream_id") val streamId: String,
    /** Whether this attach owns the session's geometry and input; null on a daemon that predates attach ownership (#2533). */
    @SerialName("is_owner") val isOwner: Boolean? = null,
)

/** Result of `session.detach`; [error] is the stream failure the worker recorded before the raw connection closed. */
@Serializable
data class SessionDetachResult(val detached: Boolean, val error: ProtocolError? = null)

/** Result of `session.resize`: the session summary after the resize. */
@Serializable
data class SessionResizeResult(val session: SessionInfo)

/** Result of `session.rename`: the session summary after the rename. */
@Serializable
data class SessionRenameResult(val session: SessionInfo)

/** Result of `session.set_metadata`: the session summary after the merge. */
@Serializable
data class SessionSetMetadataResult(val session: SessionInfo)

/** Result of `session.resume`: the session summary after the new generation was started. */
@Serializable
data class SessionResumeResult(val session: SessionInfo)
