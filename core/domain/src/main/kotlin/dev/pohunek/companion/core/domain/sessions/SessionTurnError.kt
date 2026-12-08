package dev.pohunek.companion.core.domain.sessions

import dev.pohunek.companion.protocol.AgentErrorClass
import dev.pohunek.companion.protocol.AgentErrorCondition
import java.time.Instant

/**
 * The failed turn of a session's last turn: the class of the provider error and the time the program or an admitted provider hook
 * reported it. The daemon never sends the provider's message, so the class is all a row or a detail field can say about the reason.
 */
internal fun turnFailedText(error: AgentErrorCondition): String {
    val reason = when (error.errorClass) {
        AgentErrorClass.Credential -> "credential rejected"
        AgentErrorClass.RateLimit -> "rate limit"
        AgentErrorClass.Overloaded -> "provider overloaded"
        AgentErrorClass.Other -> "other"
        AgentErrorClass.Unknown -> "unknown"
    }
    return "$reason at ${Instant.ofEpochMilli(error.atMs)}"
}
