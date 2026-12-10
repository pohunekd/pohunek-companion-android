package dev.pohunek.companion.monitoring

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock
import java.time.Instant

/** Why the system stopped background monitoring although the switch is on. */
enum class MonitoringPauseReason {
    /** Android ended the `dataSync` service at its daily time limit and called `Service.onTimeout`. */
    DAILY_LIMIT,

    /** Android refused to start the service; the switch stays on, because it is the owner's intent, and Settings says why. */
    START_REFUSED,
}

/** A pause the system put monitoring in: its reason and when the app recorded it. */
data class MonitoringPause(val reason: MonitoringPauseReason, val at: Instant)

/**
 * Whether the system stopped background monitoring although the switch is on, and when and why the app recorded it. Android ends a
 * `dataSync` foreground service at its daily time limit and calls `Service.onTimeout`; the service records the pause here, the live loops
 * stop on it and the screens say why nothing is monitored. It lives only while the process does: the limit belongs to the system, which
 * resets it when the app comes to the foreground, so opening the app clears the pause and starts the service again.
 */
class MonitoringRun(private val clock: Clock) {
    private val state = MutableStateFlow<MonitoringPause?>(null)

    /** The pause the system put monitoring in, or null while it did not stop it. */
    val paused: StateFlow<MonitoringPause?> = state.asStateFlow()

    /** Records the pause and returns whether it is news, so the caller tells the owner once per pause. */
    fun pause(reason: MonitoringPauseReason): Boolean {
        if (state.value != null) return false
        state.value = MonitoringPause(reason, clock.instant())
        return true
    }

    /**
     * Records a start the system refused. It replaces the reason of a pause an earlier limit left, so Settings names what keeps
     * monitoring from running now, and the switch staying on with no service is never shown as running.
     */
    fun refusedStart() {
        state.value = MonitoringPause(MonitoringPauseReason.START_REFUSED, clock.instant())
    }

    /** Clears the pause: the service runs, so the system no longer holds monitoring, or nothing wants it running at all. */
    fun resume() {
        state.value = null
    }
}
