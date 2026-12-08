package dev.pohunek.companion.monitoring

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The owner's background-monitoring switch. Process memory only for now: it is off whenever the process starts.
 */
class MonitoringSetting {
    private val current = MutableStateFlow(false)

    val on: StateFlow<Boolean> get() = current

    fun set(on: Boolean) {
        current.value = on
    }
}
