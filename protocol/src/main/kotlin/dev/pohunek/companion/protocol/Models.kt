package dev.pohunek.companion.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable(with = SessionStateSerializer::class)
enum class SessionState(override val wire: String, override val isUnknown: Boolean = false) : WireEnum {
    Starting("starting"),
    Running("running"),
    Stopped("stopped"),
    Done("done"),
    Failed("failed"),
    Unknown("", true),
}

internal object SessionStateSerializer : WireEnumSerializer<SessionState>("SessionState", SessionState.entries, SessionState.Unknown)

@Serializable(with = StateSourceSerializer::class)
enum class StateSource(override val wire: String, override val isUnknown: Boolean = false) : WireEnum {
    OscTitle("osc_title"),
    OscProgress("osc_progress"),
    Screen("screen"),
    Process("process"),
    Report("report"),
    Unknown("", true),
}

internal object StateSourceSerializer : WireEnumSerializer<StateSource>("StateSource", StateSource.entries, StateSource.Unknown)

/** Where a session's initial prompt stands; [Unknown] stands for a state this client does not model. */
@Serializable(with = SessionInitialInputStateSerializer::class)
enum class SessionInitialInputState(override val wire: String, override val isUnknown: Boolean = false) : WireEnum {
    Pending("pending"),
    Delivered("delivered"),
    Dropped("dropped"),
    Unknown("", true),
}

internal object SessionInitialInputStateSerializer :
    WireEnumSerializer<SessionInitialInputState>("SessionInitialInputState", SessionInitialInputState.entries, SessionInitialInputState.Unknown)

/** Why a held initial prompt was dropped; [Unknown] stands for a reason this client does not model. */
@Serializable(with = SessionInitialInputDropSerializer::class)
enum class SessionInitialInputDrop(override val wire: String, override val isUnknown: Boolean = false) : WireEnum {
    DaemonRestart("daemon_restart"),
    SessionStopped("session_stopped"),
    SessionExited("session_exited"),
    DeliveryFailed("delivery_failed"),
    Unknown("", true),
}

internal object SessionInitialInputDropSerializer :
    WireEnumSerializer<SessionInitialInputDrop>("SessionInitialInputDrop", SessionInitialInputDrop.entries, SessionInitialInputDrop.Unknown)

/** The initial prompt of a session; [reason] accompanies a dropped prompt. */
@Serializable
data class SessionInitialInput(
    val state: SessionInitialInputState = SessionInitialInputState.Unknown,
    val reason: SessionInitialInputDrop? = null,
)

@Serializable(with = AgentActivitySerializer::class)
enum class AgentActivity(override val wire: String, override val isUnknown: Boolean = false) : WireEnum {
    Working("working"),
    Blocked("blocked"),
    Idle("idle"),
    Unknown("", true),
}

internal object AgentActivitySerializer : WireEnumSerializer<AgentActivity>("AgentActivity", AgentActivity.entries, AgentActivity.Unknown)

/** What a blocked agent waits for, as the daemon reports it on `blocked_kind`; [Unknown] stands for a kind this client does not model. */
@Serializable(with = BlockedKindSerializer::class)
enum class BlockedKind(override val wire: String, override val isUnknown: Boolean = false) : WireEnum {
    Permission("permission"),
    Question("question"),
    Auth("auth"),
    Unspecified("unspecified"),
    Unknown("", true),
}

internal object BlockedKindSerializer : WireEnumSerializer<BlockedKind>("BlockedKind", BlockedKind.entries, BlockedKind.Unknown)

@Serializable(with = AgentErrorClassSerializer::class)
enum class AgentErrorClass(override val wire: String, override val isUnknown: Boolean = false) : WireEnum {
    Credential("credential"),
    RateLimit("rate_limit"),
    Overloaded("overloaded"),
    Other("other"),
    Unknown("", true),
}

internal object AgentErrorClassSerializer : WireEnumSerializer<AgentErrorClass>("AgentErrorClass", AgentErrorClass.entries, AgentErrorClass.Unknown)

/**
 * A turn that ended on a provider error: the closed reason class, never the provider's message, and the millisecond Unix timestamp at
 * which the program or an admitted provider hook reported it. The daemon holds it from that turn until the next one, so [atMs] is the
 * age of the condition, not of the last activity.
 */
@Serializable
data class AgentErrorCondition(@SerialName("class") val errorClass: AgentErrorClass, @SerialName("at_ms") val atMs: Long)

@Serializable(with = CwdSourceSerializer::class)
enum class CwdSource(override val wire: String, override val isUnknown: Boolean = false) : WireEnum {
    Launch("launch"),
    Procwatch("procwatch"),
    Osc7("osc7"),
    Unknown("", true),
}

internal object CwdSourceSerializer : WireEnumSerializer<CwdSource>("CwdSource", CwdSource.entries, CwdSource.Unknown)

@Serializable(with = RuntimeStateSerializer::class)
enum class RuntimeState(override val wire: String, override val isUnknown: Boolean = false) : WireEnum {
    Starting("starting"),
    Live("live"),
    Reconnecting("reconnecting"),
    Terminal("terminal"),
    Lost("lost"),
    Conflict("conflict"),
    Incompatible("incompatible"),
    Unknown("", true),
}

internal object RuntimeStateSerializer : WireEnumSerializer<RuntimeState>("RuntimeState", RuntimeState.entries, RuntimeState.Unknown)

/** Durable runtime of a worker-backed session; `runtime_generation` is a decimal string on the wire. */
@Serializable
data class SessionRuntime(
    val state: RuntimeState,
    @SerialName("runtime_generation") val runtimeGeneration: String,
    @SerialName("worker_id") val workerId: String? = null,
    @SerialName("worker_instance_id") val workerInstanceId: String? = null,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("last_connected_at") val lastConnectedAt: String? = null,
    @SerialName("loss_reason") val lossReason: String? = null,
)

/** Result of `daemon.health`. */
@Serializable
data class DaemonHealth(
    val status: String,
    @SerialName("daemon_version") val daemonVersion: String,
    @SerialName("protocol_version") val protocolVersion: Int,
)

@Serializable
data class SessionCapabilities(val resume: Boolean, val fork: Boolean)

/** Why the daemon cleared a frozen capability; each value is an error code. */
@Serializable
data class CapabilityRefusals(val resume: String? = null)

/**
 * One entry of `session.list`. Timestamps are RFC 3339 strings as sent. `warnings` is ignored on decode until a consumer needs it.
 * Strings other than ids and codes come from owner-controlled but untrusted metadata.
 */
@Serializable
data class SessionInfo(
    val id: String,
    val external: Boolean? = null,
    val capabilities: SessionCapabilities,
    @SerialName("capability_refusals") val capabilityRefusals: CapabilityRefusals? = null,
    val name: String? = null,
    val agent: String,
    /** The label of the session's profile, read live on `session.list` and `session.inspect`; absent for a bare runtime or an unlabelled profile. */
    @SerialName("agent_display_name") val agentDisplayName: String? = null,
    /** The choice each option of the session's profile launched with, defaults included; absent for a bare runtime and a profile without options. */
    @SerialName("agent_options") val agentOptions: Map<String, String>? = null,
    @SerialName("agent_base") val agentBase: String,
    val cwd: String,
    @SerialName("cwd_source") val cwdSource: CwdSource? = null,
    val pid: Long,
    val runtime: SessionRuntime? = null,
    val cols: Int,
    val rows: Int,
    val state: SessionState,
    @SerialName("state_source") val stateSource: StateSource,
    val activity: AgentActivity? = null,
    /** What the blocked agent waits for; present while [activity] is [AgentActivity.Blocked] and the daemon reported a kind. */
    @SerialName("blocked_kind") val blockedKind: BlockedKind? = null,
    val subagents: List<SubagentInfo> = emptyList(),
    val background: SessionBackground? = null,
    /** Present from the failed turn until the next one; [activity] stays the closest existing state, `idle`. */
    @SerialName("agent_error") val agentError: AgentErrorCondition? = null,
    @SerialName("active_agent") val activeAgent: String? = null,
    @SerialName("active_agent_base") val activeAgentBase: String? = null,
    @SerialName("active_agent_pid") val activeAgentPid: Long? = null,
    @SerialName("active_agent_session_id") val activeAgentSessionId: String? = null,
    @SerialName("active_agent_session_path") val activeAgentSessionPath: String? = null,
    @SerialName("native_session_id") val nativeSessionId: String? = null,
    @SerialName("native_session_path") val nativeSessionPath: String? = null,
    @SerialName("native_last_activity_at") val nativeLastActivityAt: String? = null,
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("project_label") val projectLabel: String? = null,
    @SerialName("is_linked_worktree") val isLinkedWorktree: Boolean? = null,
    val repo: String? = null,
    val branch: String? = null,
    @SerialName("worktree_path") val worktreePath: String? = null,
    @SerialName("output_force_closed") val outputForceClosed: Boolean? = null,
    val metadata: Map<String, String>? = null,
    /** The session that sent the creating request; omitted by the daemon when the session was not spawned by another. */
    @SerialName("spawned_by") val spawnedBy: SpawnedBy? = null,
    /** With [activityRevision], the newest `agent_state` the daemon had recorded when it took a `session.list` or `session.inspect` snapshot. */
    @SerialName("activity_epoch") val activityEpoch: String? = null,
    @SerialName("activity_revision") val activityRevision: DecimalWire? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("exit_code") val exitCode: Int? = null,
    /** The initial prompt of a session created with one; absent on a daemon older than v0.44.0 and on a session created without a prompt. */
    @SerialName("initial_input") val initialInput: SessionInitialInput? = null,
    /**
     * The attach ownership of the session, carried only by `session.inspect` while any client is attached (#2533); absent from list
     * rows, stored records, events, and daemons that predate the field.
     */
    @SerialName("attach_ownership") val attachOwnership: SessionAttachOwnership? = null,
)

/** The attach ownership of one session, as `session.inspect` reports it while a client is attached (#2533). */
@Serializable
data class SessionAttachOwnership(
    /** The current owner; absent while the session has none, which [clients] being empty reports. */
    val owner: SessionAttachClient? = null,
    /** Every client attached at the snapshot, the owner included. */
    val clients: List<SessionAttachClient> = emptyList(),
)

/** One client attached to a session, as `session.inspect` reports it. */
@Serializable
data class SessionAttachClient(
    /** The self-declared stable claim of `session.attach`; absent when the client sent no `client_label`. */
    @SerialName("client_label") val clientLabel: String? = null,
    /** Milliseconds since the Unix epoch when the client attached. */
    @SerialName("since_ms") val sinceMs: Long,
    /** True for the one client that owns the session's geometry and input. */
    val owner: Boolean,
    /** False while a disconnected owner's grace period still runs. */
    val connected: Boolean,
)

/** The request origin of a spawned session: the creating [sessionId] and the [daemonId] that launched its runtime. */
@Serializable
data class SpawnedBy(
    @SerialName("session_id") val sessionId: String,
    @SerialName("daemon_id") val daemonId: String,
)

/**
 * One `session.list` filter; filters combine with AND. [key] is one of the documented tags, and [value] is that tag's scalar (the
 * simple predicates) or its object body (the metadata predicates, whose wire shape is `{"key":..,"value":{"key":..}}`).
 */
@Serializable
data class SessionFilter(val key: String, val value: JsonElement) {
    companion object {
        fun state(state: SessionState) = SessionFilter("state", JsonPrimitive(state.requireWire()))

        fun activity(activity: AgentActivity) = SessionFilter("activity", JsonPrimitive(activity.requireWire()))

        fun agent(agent: String) = SessionFilter("agent", JsonPrimitive(agent))

        fun id(id: String) = SessionFilter("id", JsonPrimitive(id))

        fun project(projectId: String) = SessionFilter("project", JsonPrimitive(projectId))

        /** Matches the sessions whose metadata carries [value] under [key], as `session.set_metadata` stores it. */
        fun metadataEq(key: String, value: String) = SessionFilter(
            "metadata_eq",
            buildJsonObject {
                put("key", key)
                put("value", value)
            },
        )
    }
}
