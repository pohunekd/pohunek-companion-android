package dev.pohunek.companion.protocol

import kotlinx.serialization.json.JsonElement

/**
 * Wire fixtures copied from Pohunek `sdk/ts/protocol/fixtures` at v0.46.0. A fixture with an added field (`event-agent-state-error`,
 * `session-info-agent-error`) is one of those with the additive field its name says, shaped as the pin documents it; no upstream fixture
 * at that tag carries `agent_error` yet.
 */
object Fixtures {
    fun text(name: String): String =
        (Fixtures::class.java.getResourceAsStream("/fixtures/$name.json") ?: error("missing fixture $name")).use { it.readBytes().toString(Charsets.UTF_8) }

    /** Fixtures captured from the isolated daemon; see `captured/README.md`. */
    fun captured(name: String): String =
        (Fixtures::class.java.getResourceAsStream("/captured/$name.json") ?: error("missing captured fixture $name")).use {
            it.readBytes().toString(Charsets.UTF_8)
        }

    fun json(name: String): JsonElement = Wire.json.parseToJsonElement(text(name))
}

val sessionListSerializer = kotlinx.serialization.builtins.ListSerializer(SessionInfo.serializer())
