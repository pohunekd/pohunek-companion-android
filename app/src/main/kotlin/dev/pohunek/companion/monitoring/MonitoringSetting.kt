package dev.pohunek.companion.monitoring

import dev.pohunek.companion.core.data.settings.MonitoringLoad
import dev.pohunek.companion.core.data.settings.MonitoringStore
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.warn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The owner's background-monitoring switch: the state the screens and the live-loops owner read, and the state [store] remembers.
 * Off by default, so a process that never turned it on never starts the service.
 */
class MonitoringSetting(private val store: MonitoringStore, private val log: AppLog) {
    private val current = MutableStateFlow(false)

    val on: StateFlow<Boolean> get() = current

    /** Reads the stored flag; blocking, once at start-up before the first screen and before the service may be started. */
    fun load() {
        when (val stored = store.load()) {
            is MonitoringLoad.Loaded -> current.value = stored.on
            is MonitoringLoad.Unreadable -> {
                log.warn("monitoring.load_failed", listOf(LogField.errorCode("storage")))
                // An unreadable file reads as off, and the next set replaces it.
                current.value = false
            }
        }
    }

    /** Sets the switch and stores it; a failed write is thrown to the caller, which logs it. */
    suspend fun set(on: Boolean) {
        current.value = on
        store.save(on)
    }
}
