package dev.pohunek.companion.monitoring

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.info

/**
 * Reads why this process ended the last time, which the system records without telling the app at the time: a process stopped from the
 * task manager, or killed by the system, ends the monitoring service and its connections without a callback. The reason is logged at
 * the next start, and the service starts again from the switch, as it does on every start; nothing else is replayed.
 */
class MonitoringRestart(private val context: Context, private val log: AppLog) {
    /** Logs the reason of the most recent exit of this process, if the system recorded one. */
    fun logLastExit() {
        val last = context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 1)
            .firstOrNull() ?: return
        log.info("monitoring.exit_reason", listOf(LogField.state(last.reasonName)))
    }
}

/** The name of [ApplicationExitInfo.getReason] as a stable key, so a log line never carries the platform's wording. */
private val ApplicationExitInfo.reasonName: String
    get() = when (this.reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "exit_self"
        ApplicationExitInfo.REASON_SIGNALED -> "signaled"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low_memory"
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash_native"
        ApplicationExitInfo.REASON_ANR -> "anr"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "init_failure"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission_change"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive_resource_use"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "user_requested"
        ApplicationExitInfo.REASON_USER_STOPPED -> "user_stopped"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency_died"
        ApplicationExitInfo.REASON_FREEZER -> "freezer"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "package_state_change"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "package_updated"
        ApplicationExitInfo.REASON_OTHER -> "other"
        else -> "unknown"
    }
