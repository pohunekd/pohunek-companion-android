package dev.pohunek.companion.monitoring

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock
import java.time.Instant

/**
 * Whether the system stopped background monitoring although the switch is on, and when the app recorded it. Android ends a `dataSync`
 * foreground service at its daily time limit and calls `Service.onTimeout`; the service records the pause here, the live loops stop on it
 * and the screens say why nothing is monitored. It lives only while the process does: the limit belongs to the system, which resets it
 * when the app comes to the foreground, so opening the app clears the pause and starts the service again.
 */
class MonitoringRun(private val clock: Clock) {
    private val state = MutableStateFlow<Instant?>(null)

    /** When the system paused monitoring, or null while the system did not stop it. */
    val paused: StateFlow<Instant?> = state.asStateFlow()

    /** Records the pause and returns whether it is news, so the caller tells the owner once per pause. */
    fun pause(): Boolean {
        if (state.value != null) return false
        state.value = clock.instant()
        return true
    }

    /** Clears the pause: the app is visible again, which resets the system's limit, or the service runs again. */
    fun resume() {
        state.value = null
    }
}
