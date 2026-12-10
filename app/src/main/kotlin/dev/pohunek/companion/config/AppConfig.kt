package dev.pohunek.companion.config

import dev.pohunek.companion.core.data.attach.AttachSettings
import dev.pohunek.companion.core.data.attach.ReattachPolicy
import dev.pohunek.companion.core.data.discovery.DiscoveryConfig
import dev.pohunek.companion.core.data.live.ListPaging
import dev.pohunek.companion.core.data.live.LiveConfig
import dev.pohunek.companion.core.data.live.LiveIntervals
import dev.pohunek.companion.core.data.live.Liveness
import dev.pohunek.companion.core.data.newsession.LaunchLookupPolicy
import dev.pohunek.companion.core.domain.config.Tunable
import dev.pohunek.companion.protocol.AttachPolicy
import dev.pohunek.companion.protocol.ClientConfig
import dev.pohunek.companion.protocol.LivenessPolicy
import dev.pohunek.companion.terminal.TerminalSettings
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** The longest texts the screens show before they cut them, the longest group name read from metadata (UTF-8 bytes), and the grace before a host shows down. */
data class DisplayLimits(
    val rowBadgeMaxChars: Int,
    val sectionTitleMaxChars: Int,
    val detailValueMaxChars: Int,
    /** The longest text a needs-you notification shows before it is cut. */
    val notificationTextMaxChars: Int,
    val groupNameMaxBytes: Int,
    /** How many recent projects the project picker lists per view. */
    val recentProjectsSize: Int,
    /** How long a host without a connection keeps looking connected in the session list. */
    val unreachableGrace: Duration,
)

/** What starting a session needs. */
class NewSessionSettings(
    /** [AppConfig.client] with the timeout of a `session.new`, which waits for the agent to start. */
    val client: ClientConfig,
    /** How the form looks a launch key up after a create whose answer was lost. */
    val launchLookup: LaunchLookupPolicy,
    val cols: Int,
    val rows: Int,
    /** Initial state of the form's "Open after creating" switch. */
    val attachAfterCreate: Boolean,
)

/** The tunables as typed settings, built from a complete set of values that passed `tunableProblems`. */
// Every setting of the app in one place, each typed as its consumers read it; the holders group them where they belong.
@Suppress("LongParameterList")
class AppConfig private constructor(
    val client: ClientConfig,
    /** [client] with the longer request timeout of a session stop or remove. */
    val actionClient: ClientConfig,
    val newSession: NewSessionSettings,
    val attachSettings: AttachSettings,
    val live: LiveConfig,
    val discovery: DiscoveryConfig,
    val logMaxBytes: Long,
    val terminal: TerminalSettings,
    val display: DisplayLimits,
    /** How long a tap on a needs-you notification waits for the hosts, and then for the tapped host's list, before it opens the list. */
    val notificationTapWait: Duration,
    /** How long background monitoring must stay unable to reach a host before it posts one notification about it. */
    val lostHostThreshold: Duration,
) {
    companion object {
        /** [values] holds a value for every [Tunable] and obeys their rules. */
        fun build(values: Map<Tunable, Long>, attachAfterCreate: Boolean): AppConfig {
            fun value(tunable: Tunable): Long = values.getValue(tunable)
            val client = ClientConfig(
                connectTimeout = value(Tunable.CONNECT_TIMEOUT_MS).milliseconds,
                requestTimeout = value(Tunable.REQUEST_TIMEOUT_MS).milliseconds,
            )
            return AppConfig(
                client,
                ClientConfig(connectTimeout = client.connectTimeout, requestTimeout = value(Tunable.SESSION_ACTION_TIMEOUT_MS).milliseconds),
                NewSessionSettings(
                    ClientConfig(connectTimeout = client.connectTimeout, requestTimeout = value(Tunable.CREATE_TIMEOUT_MS).milliseconds),
                    LaunchLookupPolicy(
                        timeout = value(Tunable.LAUNCH_LOOKUP_TIMEOUT_MS).milliseconds,
                        interval = value(Tunable.LAUNCH_LOOKUP_INTERVAL_MS).milliseconds,
                    ),
                    value(Tunable.NEW_SESSION_COLS).toInt(),
                    value(Tunable.NEW_SESSION_ROWS).toInt(),
                    attachAfterCreate,
                ),
                AttachSettings(
                    client,
                    AttachPolicy(
                        maxAttempts = value(Tunable.ATTACH_ATTEMPTS).toInt(),
                        retryDelay = value(Tunable.ATTACH_RETRY_DELAY_MS).milliseconds,
                    ),
                    LivenessPolicy(
                        interval = value(Tunable.ATTACH_LIVENESS_INTERVAL_MS).milliseconds,
                        timeout = value(Tunable.ATTACH_LIVENESS_TIMEOUT_MS).milliseconds,
                    ),
                    value(Tunable.ATTACH_VIEWER_PROBE_INTERVAL_MS).milliseconds,
                    ReattachPolicy(
                        initialDelay = value(Tunable.REATTACH_INITIAL_MS).milliseconds,
                        maxDelay = value(Tunable.REATTACH_MAX_MS).milliseconds,
                        giveUpAfter = value(Tunable.REATTACH_GIVE_UP_MS).milliseconds,
                    ),
                ),
                values.liveConfig(),
                DiscoveryConfig(
                    timeout = value(Tunable.DISCOVER_TIMEOUT_SECS).seconds,
                ),
                value(Tunable.LOG_MAX_BYTES),
                TerminalSettings(
                    wheelMinInterval = value(Tunable.WHEEL_MIN_INTERVAL_MS).milliseconds,
                    wheelBacklogRows = value(Tunable.WHEEL_BACKLOG_ROWS).toInt(),
                    syncOutputTimeout = value(Tunable.SYNC_OUTPUT_TIMEOUT_MS).milliseconds,
                ),
                DisplayLimits(
                    value(Tunable.ROW_BADGE_MAX_CHARS).toInt(),
                    value(Tunable.SECTION_TITLE_MAX_CHARS).toInt(),
                    value(Tunable.DETAIL_VALUE_MAX_CHARS).toInt(),
                    value(Tunable.NOTIFICATION_TEXT_MAX_CHARS).toInt(),
                    value(Tunable.GROUP_NAME_MAX_BYTES).toInt(),
                    value(Tunable.RECENT_PROJECTS_SIZE).toInt(),
                    value(Tunable.UNREACHABLE_GRACE_MS).milliseconds,
                ),
                value(Tunable.NOTIFICATION_TAP_WAIT_MS).milliseconds,
                value(Tunable.LOST_HOST_THRESHOLD_SECS).seconds,
            )
        }

        /** The live loop tunables, in the interval set of the foreground and the one of the background. */
        private fun Map<Tunable, Long>.liveConfig(): LiveConfig = LiveConfig(
            intervals = LiveIntervals(
                reseed = getValue(Tunable.RESEED_INTERVAL_SECS).seconds,
                discovery = getValue(Tunable.DISCOVER_INTERVAL_SECS).seconds,
                probe = getValue(Tunable.LIVENESS_INTERVAL_MS).milliseconds,
                heartbeat = getValue(Tunable.SUBSCRIBE_HEARTBEAT_MS).milliseconds,
            ),
            background = LiveIntervals(
                reseed = getValue(Tunable.BACKGROUND_RESEED_INTERVAL_SECS).seconds,
                discovery = getValue(Tunable.BACKGROUND_DISCOVER_INTERVAL_SECS).seconds,
                probe = getValue(Tunable.BACKGROUND_PROBE_INTERVAL_MS).milliseconds,
                heartbeat = getValue(Tunable.BACKGROUND_HEARTBEAT_MS).milliseconds,
            ),
            reconnectInitial = getValue(Tunable.RECONNECT_INITIAL_MS).milliseconds,
            reconnectMax = getValue(Tunable.RECONNECT_MAX_MS).milliseconds,
            backoffReset = getValue(Tunable.BACKOFF_RESET_MS).milliseconds,
            liveness = Liveness(
                timeout = getValue(Tunable.LIVENESS_TIMEOUT_MS).milliseconds,
                failures = getValue(Tunable.LIVENESS_FAILURES).toInt(),
                retry = getValue(Tunable.LIVENESS_RETRY_MS).milliseconds,
            ),
            idleThreshold = getValue(Tunable.IDLE_THRESHOLD_SECS).seconds,
            notificationPageSize = getValue(Tunable.NOTIFICATION_PAGE_SIZE).toInt(),
            listPaging = ListPaging(
                pageSize = getValue(Tunable.LIST_PAGE_SIZE).toInt(),
                maxItems = getValue(Tunable.LIST_WALK_MAX_ITEMS),
                maxBytes = getValue(Tunable.LIST_WALK_MAX_BYTES),
            ),
        )
    }
}
