package dev.pohunek.companion.settings

import android.net.Uri
import dev.pohunek.companion.core.domain.config.Tunable
import java.time.Instant

/** One tunable in the form: [text] is what is entered, [saved] the value in force, [error] why the entered text is refused. */
data class TunableItem(
    val tunable: Tunable,
    val default: Long,
    val saved: Long,
    val text: String,
    val error: String? = null,
)

/** What the last Save did. */
sealed interface SaveOutcome {
    data object Saved : SaveOutcome

    /** Nothing was saved; each line names a setting and the rule it breaks. */
    data class Refused(val lines: List<String>) : SaveOutcome

    data class StorageFailed(val reason: String) : SaveOutcome
}

/** The background-monitoring switch: absent in demo mode, where the service never runs, and disabled while no host is configured. */
data class MonitoringState(
    val shown: Boolean = false,
    val on: Boolean = false,
    val enabled: Boolean = false,
    /**
     * When Android ended the service at its daily time limit, or null while it did not; the switch stays on and the section says that
     * the system paused monitoring until the app is opened again.
     */
    val pausedAt: Instant? = null,
    /** Why the last change of the switch could not be stored, when it could not. */
    val problem: String? = null,
)

data class SettingsState(
    val items: List<TunableItem> = emptyList(),
    val monitoring: MonitoringState = MonitoringState(),
    val outcome: SaveOutcome? = null,
    val saving: Boolean = false,
    val exporting: Boolean = false,
    val exportNote: ExportNote? = null,
) {
    /** True when an entered text differs from the value in force. */
    val dirty: Boolean get() = items.any { it.text.trim() != it.saved.toString() }

    /** True when a value in force or an entered text is not the default. */
    val anyOverride: Boolean get() = items.any { it.text.trim() != it.default.toString() || it.saved != it.default }
}

/** Why the last Export logs produced no share. */
sealed interface ExportNote {
    data object Empty : ExportNote

    data class Failed(val reason: String) : ExportNote
}

sealed interface SettingsEvent {
    data class Edit(val tunable: Tunable, val text: String) : SettingsEvent

    /** The owner turned background monitoring on or off. */
    data class SetMonitoring(val on: Boolean) : SettingsEvent

    data class Reset(val tunable: Tunable) : SettingsEvent

    data object ResetAll : SettingsEvent

    data object Save : SettingsEvent

    data object ExportLogs : SettingsEvent
}

sealed interface SettingsEffect {
    /** The log is copied to the export file at [uri]; the screen opens the share sheet for it. */
    data class ShareLogs(val uri: Uri) : SettingsEffect
}
