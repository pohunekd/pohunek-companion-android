package dev.pohunek.companion.config

import androidx.annotation.IntegerRes
import androidx.annotation.StringRes
import dev.pohunek.companion.R
import dev.pohunek.companion.core.domain.config.Tunable

/** The default value and the description of a tunable, both declared in `res/values/config.xml`. */
class TunableResources(@IntegerRes val default: Int, @StringRes val help: Int)

private val RESOURCES: Map<Tunable, TunableResources> = mapOf(
    Tunable.CONNECT_TIMEOUT_MS to TunableResources(R.integer.connect_timeout_ms, R.string.connect_timeout_ms_help),
    Tunable.REQUEST_TIMEOUT_MS to TunableResources(R.integer.request_timeout_ms, R.string.request_timeout_ms_help),
    Tunable.SESSION_ACTION_TIMEOUT_MS to TunableResources(R.integer.session_action_timeout_ms, R.string.session_action_timeout_ms_help),
    Tunable.CREATE_TIMEOUT_MS to TunableResources(R.integer.create_timeout_ms, R.string.create_timeout_ms_help),
    Tunable.LAUNCH_LOOKUP_TIMEOUT_MS to TunableResources(R.integer.launch_lookup_timeout_ms, R.string.launch_lookup_timeout_ms_help),
    Tunable.LAUNCH_LOOKUP_INTERVAL_MS to TunableResources(R.integer.launch_lookup_interval_ms, R.string.launch_lookup_interval_ms_help),
    Tunable.ATTACH_ATTEMPTS to TunableResources(R.integer.attach_attempts, R.string.attach_attempts_help),
    Tunable.ATTACH_RETRY_DELAY_MS to TunableResources(R.integer.attach_retry_delay_ms, R.string.attach_retry_delay_ms_help),
    Tunable.RESEED_INTERVAL_SECS to TunableResources(R.integer.reseed_interval_secs, R.string.reseed_interval_secs_help),
    Tunable.BACKGROUND_RESEED_INTERVAL_SECS to TunableResources(R.integer.background_reseed_interval_secs, R.string.background_reseed_interval_secs_help),
    Tunable.DISCOVER_INTERVAL_SECS to TunableResources(R.integer.discover_interval_secs, R.string.discover_interval_secs_help),
    Tunable.BACKGROUND_DISCOVER_INTERVAL_SECS to TunableResources(R.integer.background_discover_interval_secs, R.string.background_discover_interval_secs_help),
    Tunable.DISCOVER_TIMEOUT_SECS to TunableResources(R.integer.discover_timeout_secs, R.string.discover_timeout_secs_help),
    Tunable.RECONNECT_INITIAL_MS to TunableResources(R.integer.reconnect_initial_ms, R.string.reconnect_initial_ms_help),
    Tunable.RECONNECT_MAX_MS to TunableResources(R.integer.reconnect_max_ms, R.string.reconnect_max_ms_help),
    Tunable.BACKOFF_RESET_MS to TunableResources(R.integer.backoff_reset_ms, R.string.backoff_reset_ms_help),
    Tunable.UNREACHABLE_GRACE_MS to TunableResources(R.integer.unreachable_grace_ms, R.string.unreachable_grace_ms_help),
    Tunable.LOST_HOST_THRESHOLD_SECS to TunableResources(R.integer.lost_host_threshold_secs, R.string.lost_host_threshold_secs_help),
    Tunable.LIVENESS_INTERVAL_MS to TunableResources(R.integer.liveness_interval_ms, R.string.liveness_interval_ms_help),
    Tunable.BACKGROUND_PROBE_INTERVAL_MS to TunableResources(R.integer.background_probe_interval_ms, R.string.background_probe_interval_ms_help),
    Tunable.LIVENESS_TIMEOUT_MS to TunableResources(R.integer.liveness_timeout_ms, R.string.liveness_timeout_ms_help),
    Tunable.LIVENESS_FAILURES to TunableResources(R.integer.liveness_failures, R.string.liveness_failures_help),
    Tunable.LIVENESS_RETRY_MS to TunableResources(R.integer.liveness_retry_ms, R.string.liveness_retry_ms_help),
    Tunable.SUBSCRIBE_HEARTBEAT_MS to TunableResources(R.integer.subscribe_heartbeat_ms, R.string.subscribe_heartbeat_ms_help),
    Tunable.BACKGROUND_HEARTBEAT_MS to TunableResources(R.integer.background_heartbeat_ms, R.string.background_heartbeat_ms_help),
    Tunable.ATTACH_LIVENESS_INTERVAL_MS to TunableResources(R.integer.attach_liveness_interval_ms, R.string.attach_liveness_interval_ms_help),
    Tunable.ATTACH_LIVENESS_TIMEOUT_MS to TunableResources(R.integer.attach_liveness_timeout_ms, R.string.attach_liveness_timeout_ms_help),
    Tunable.ATTACH_VIEWER_PROBE_INTERVAL_MS to TunableResources(R.integer.attach_viewer_probe_interval_ms, R.string.attach_viewer_probe_interval_ms_help),
    Tunable.REATTACH_INITIAL_MS to TunableResources(R.integer.reattach_initial_ms, R.string.reattach_initial_ms_help),
    Tunable.REATTACH_MAX_MS to TunableResources(R.integer.reattach_max_ms, R.string.reattach_max_ms_help),
    Tunable.REATTACH_GIVE_UP_MS to TunableResources(R.integer.reattach_give_up_ms, R.string.reattach_give_up_ms_help),
    Tunable.IDLE_THRESHOLD_SECS to TunableResources(R.integer.idle_threshold_secs, R.string.idle_threshold_secs_help),
    Tunable.ROW_BADGE_MAX_CHARS to TunableResources(R.integer.row_badge_max_chars, R.string.row_badge_max_chars_help),
    Tunable.SECTION_TITLE_MAX_CHARS to TunableResources(R.integer.section_title_max_chars, R.string.section_title_max_chars_help),
    Tunable.DETAIL_VALUE_MAX_CHARS to TunableResources(R.integer.detail_value_max_chars, R.string.detail_value_max_chars_help),
    Tunable.NOTIFICATION_TEXT_MAX_CHARS to TunableResources(R.integer.notification_text_max_chars, R.string.notification_text_max_chars_help),
    Tunable.NOTIFICATION_PAGE_SIZE to TunableResources(R.integer.notification_page_size, R.string.notification_page_size_help),
    Tunable.NOTIFICATION_TAP_WAIT_MS to TunableResources(R.integer.notification_tap_wait_ms, R.string.notification_tap_wait_ms_help),
    Tunable.LIST_PAGE_SIZE to TunableResources(R.integer.list_page_size, R.string.list_page_size_help),
    Tunable.LIST_WALK_MAX_ITEMS to TunableResources(R.integer.list_walk_max_items, R.string.list_walk_max_items_help),
    Tunable.LIST_WALK_MAX_BYTES to TunableResources(R.integer.list_walk_max_bytes, R.string.list_walk_max_bytes_help),
    Tunable.NEW_SESSION_COLS to TunableResources(R.integer.new_session_cols, R.string.new_session_cols_help),
    Tunable.NEW_SESSION_ROWS to TunableResources(R.integer.new_session_rows, R.string.new_session_rows_help),
    Tunable.WHEEL_MIN_INTERVAL_MS to TunableResources(R.integer.wheel_min_interval_ms, R.string.wheel_min_interval_ms_help),
    Tunable.WHEEL_BACKLOG_ROWS to TunableResources(R.integer.wheel_backlog_rows, R.string.wheel_backlog_rows_help),
    Tunable.SYNC_OUTPUT_TIMEOUT_MS to TunableResources(R.integer.sync_output_timeout_ms, R.string.sync_output_timeout_ms_help),
    Tunable.GROUP_NAME_MAX_BYTES to TunableResources(R.integer.group_name_max_bytes, R.string.group_name_max_bytes_help),
    Tunable.RECENT_PROJECTS_SIZE to TunableResources(R.integer.recent_projects_size, R.string.recent_projects_size_help),
    Tunable.LOG_MAX_BYTES to TunableResources(R.integer.log_max_bytes, R.string.log_max_bytes_help),
)

/** The resources of a tunable; every [Tunable] has them, which the first lookup checks. */
fun Tunable.resources(): TunableResources {
    check(RESOURCES.keys == Tunable.entries.toSet()) { "config.xml lacks resources for ${Tunable.entries - RESOURCES.keys}" }
    return RESOURCES.getValue(this)
}
