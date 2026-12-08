// Ported to Kotlin from pohunek-companion `crates/core/src/detail.rs` (DetailSource, SessionDetails::build, copy_all).
// Repository: https://github.com/pohunekd/pohunek-companion, MIT, Copyright (c) 2026 pohunekd. See THIRD_PARTY_NOTICES.md.
package dev.pohunek.companion.core.domain.sessions

import dev.pohunek.companion.protocol.AgentErrorClass
import dev.pohunek.companion.protocol.AgentErrorCondition
import dev.pohunek.companion.protocol.HostRoute
import dev.pohunek.companion.protocol.SessionInfo
import dev.pohunek.companion.protocol.SessionInitialInput
import dev.pohunek.companion.protocol.SessionInitialInputDrop
import dev.pohunek.companion.protocol.SessionInitialInputState
import dev.pohunek.companion.protocol.SessionState
import java.time.Instant
import java.time.format.DateTimeFormatter

/** One labelled, copyable value; [key] is a stable identifier of the field and [value] is the complete text that is copied. */
data class DetailField(val key: String, val label: String, val value: String)

/** A titled group of fields; never empty. */
data class DetailSection(val title: String, val fields: List<DetailField>)

/** The grouped fields of one session in display order. Labels and titles are English because they are also the text of "Copy all". */
data class SessionDetails(val sections: List<DetailSection>) {
    /** The session's [name] followed by one `Label: value` line per field, for pasting into an issue or a chat. */
    fun copyAll(name: String): String = buildString {
        append(sanitizeText(name))
        sections.flatMap { it.fields }.forEach { append('\n').append(it.label).append(": ").append(it.value) }
    }
}

/**
 * The details of [session] on the host shown as [hostLabel] at [hostRoute]. A field without a value is left out, and every value is
 * plain text without control or bidi-format characters. [groupNotShared] adds the line that says the session's group exists only on
 * this phone.
 */
fun sessionDetails(session: OwnerSession, hostLabel: String, hostRoute: HostRoute, groupNotShared: Boolean = false): SessionDetails {
    val info = session.info
    val sections = listOf(
        DetailSection("Identity", identityFields(info, hostLabel, hostRoute, groupNotShared)),
        DetailSection("Agent", agentFields(session)),
        DetailSection("Location", locationFields(info)),
        DetailSection("Work", workFields(info)),
    )
    return SessionDetails(sections.filter { it.fields.isNotEmpty() })
}

private class FieldList {
    val fields = mutableListOf<DetailField>()

    fun add(key: String, label: String, value: String?) {
        if (value != null && value.isNotBlank()) fields += DetailField(key, label, value)
    }
}

private fun fields(build: FieldList.() -> Unit): List<DetailField> = FieldList().apply(build).fields

private fun identityFields(info: SessionInfo, hostLabel: String, hostRoute: HostRoute, groupNotShared: Boolean) = fields {
    val route = sanitizeText(hostRoute.toString())
    add("session_id", "Session id", sanitizeText(info.id))
    add("host", "Host", hostLabel)
    add("host_route", "Host route", route.takeIf { it != hostLabel })
    add("group", "Group", if (groupNotShared) GROUP_NOT_SHARED_TEXT else null)
}

private fun agentFields(session: OwnerSession) = fields {
    val info = session.info
    val state = if (info.state.isUnknown) UNKNOWN_STATE_TEXT else info.state.wire
    val detail = runtimeDetail(info)
    add("agent", "Agent", sessionAgentLabel(info))
    add("agent_profile", "Profile", sanitizeText(info.agent).takeIf { info.agentDisplayName != null && it != sessionAgentLabel(info) })
    add("agent_options", "Options", agentOptionsText(info))
    add("state", "State", if (detail == null) state else "$state ($detail)")
    add("turn_failed", "Turn failed", info.agentError?.let(::turnFailedText))
    add("first_prompt", "First prompt", info.initialInput?.let(::firstPromptText))
    add("waiting_since", "Waiting since", session.waitingSince?.let(DateTimeFormatter.ISO_OFFSET_DATE_TIME::format))
    add("resume", "Resume", resumeText(resumeOffer(info)))
    add("native_session_id", "Native session id", info.nativeSessionId?.let(::sanitizeText))
    add("native_session_path", "Native session path", info.nativeSessionPath?.let(::plainText))
}

/**
 * The failed turn of the session's last turn: the class of the provider error and the time the program or an admitted provider hook
 * reported it. The daemon never sends the provider's message.
 */
internal fun turnFailedText(error: AgentErrorCondition): String = "${agentErrorClassText(error.errorClass)} at ${Instant.ofEpochMilli(error.atMs)}"

private fun agentErrorClassText(errorClass: AgentErrorClass): String = when (errorClass) {
    AgentErrorClass.Credential -> "credential rejected"
    AgentErrorClass.RateLimit -> "rate limit"
    AgentErrorClass.Overloaded -> "provider overloaded"
    AgentErrorClass.Other -> "other"
    AgentErrorClass.Unknown -> "unknown"
}

/**
 * The line about the first prompt while it matters: held behind the agent's startup dialog, or dropped. Null once it was delivered
 * and for a state this client does not model.
 */
internal fun firstPromptText(input: SessionInitialInput): String? = when (input.state) {
    SessionInitialInputState.Pending -> "waiting until you answer the agent's dialog"
    SessionInitialInputState.Dropped -> when (input.reason) {
        SessionInitialInputDrop.DaemonRestart -> "not delivered (daemon restarted)"
        SessionInitialInputDrop.SessionStopped -> "not delivered (session stopped)"
        SessionInitialInputDrop.SessionExited -> "not delivered (session exited)"
        SessionInitialInputDrop.DeliveryFailed -> "not delivered (delivery failed)"
        SessionInitialInputDrop.Unknown, null -> "not delivered"
    }
    SessionInitialInputState.Delivered, SessionInitialInputState.Unknown -> null
}

/** The choices the session launched with as `option=choice` pairs in option-id order; the wire carries ids only, so these are ids. */
private fun agentOptionsText(info: SessionInfo): String? =
    info.agentOptions?.entries?.sortedBy { it.key }?.joinToString(", ") { "${sanitizeText(it.key)}=${sanitizeText(it.value)}" }

private fun resumeText(offer: ResumeOffer): String? = when (offer) {
    ResumeOffer.NotApplicable -> null
    ResumeOffer.Available -> "Available"
    is ResumeOffer.Refused -> offer.sentence
}

private fun locationFields(info: SessionInfo) = fields {
    val project = sessionProjectLabel(info)
    add("cwd", "Working directory", plainText(info.cwd))
    add("worktree", "Worktree", info.worktreePath?.takeIf { it != info.cwd }?.let(::plainText))
    add("repo", "Repository", info.repo?.let(::plainText))
    add("branch", "Branch", info.branch?.let(::sanitizeText))
    add("project", "Project", project)
    add("project_id", "Project id", info.projectId?.let(::sanitizeText)?.takeIf { it != project })
}

private fun workFields(info: SessionInfo) = fields {
    val metadata = info.metadata.orEmpty()
    val facts = workFacts(metadata)
    add("work_provider", "Provider", facts?.provider)
    add("work_kind", "Kind", facts?.kind)
    add("work_id", "Id", facts?.id)
    add("work_role", "Role", facts?.role)
    add("work_link", "Link", openableWorkLink(metadata))
}

/** The value of the details line for a session whose group is kept only on this phone. */
const val GROUP_NOT_SHARED_TEXT = "only on this phone"

/** Shown for a session state this client does not model. */
const val UNKNOWN_STATE_TEXT = "unknown"

/** Drops control and bidi-format characters but keeps every space, which is significant in paths. */
fun plainText(value: String): String = value.filterNot { it.isISOControl() || isFormatChar(it) }
