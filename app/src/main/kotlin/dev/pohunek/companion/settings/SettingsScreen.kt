package dev.pohunek.companion.settings

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pohunek.companion.R
import dev.pohunek.companion.config.resources
import dev.pohunek.companion.core.domain.config.TunableUnit
import dev.pohunek.companion.core.mvi.CollectEffect
import dev.pohunek.companion.core.ui.theme.PohunekTheme
import dev.pohunek.companion.monitoring.MonitoringNotifier
import dev.pohunek.companion.monitoring.MonitoringPauseReason

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onOpenAbout: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val logsContent = stringResource(R.string.settings_logs_content)
    val shareSubject = stringResource(R.string.settings_logs_share_subject)
    val shareTitle = stringResource(R.string.settings_logs_share_title)
    CollectEffect(viewModel.effect) { effect ->
        when (effect) {
            is SettingsEffect.ShareLogs -> context.startActivity(shareLogsIntent(effect.uri, logsContent, shareSubject, shareTitle))
        }
    }
    SettingsContent(state, viewModel::onEvent, onOpenAbout, onBack, modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsContent(
    state: SettingsState,
    onEvent: (SettingsEvent) -> Unit,
    onOpenAbout: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = PohunekTheme.spacing
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    TextButton(onClick = onBack, modifier = Modifier.testTag("Settings.back")) { Text(stringResource(R.string.settings_back)) }
                },
                actions = {
                    TextButton(onClick = {
                        onEvent(SettingsEvent.Save)
                    }, enabled = state.dirty && !state.saving, modifier = Modifier.testTag("Settings.save")) {
                        Text(stringResource(R.string.settings_save))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            // Outside the list, so a save from a row below the fold still reports its outcome on screen.
            Outcome(state.outcome)
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f).testTag("Settings.list"),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                item {
                    Row(Modifier.padding(horizontal = spacing.gutter), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        OutlinedButton(onClick = {
                            onEvent(SettingsEvent.ResetAll)
                        }, enabled = state.anyOverride && !state.saving, modifier = Modifier.testTag("Settings.resetAll")) {
                            Text(stringResource(R.string.settings_reset_all))
                        }
                    }
                }
                item { MonitoringSection(state, onEvent) }
                item { LogsSection(state, onEvent) }
                items(state.items, key = { it.tunable.key }) { item ->
                    TunableRow(item, state.saving, onEvent)
                    HorizontalDivider()
                }
                item {
                    Text(
                        stringResource(R.string.settings_about),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenAbout).padding(spacing.gutter).testTag("Settings.about"),
                    )
                }
            }
        }
    }
}

/**
 * The entry to the system's notification settings, which is where the per-kind channels are silenced: it says whether notifications are
 * allowed at all, and a tap anywhere on it opens those settings. [allowed] is the state of the notification permission.
 */
@Composable
private fun NotificationsEntry(allowed: Boolean) {
    val spacing = PohunekTheme.spacing
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        modifier = Modifier.fillMaxWidth().clickable { context.startActivity(notificationSettings(context)) }
            .testTag("Settings.notifications"),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_notifications_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.settings_notifications_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(if (allowed) R.string.settings_notifications_allowed else R.string.settings_notifications_off),
                style = MaterialTheme.typography.bodySmall,
                color = if (allowed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("Settings.notificationsStatus"),
            )
            if (!allowed) {
                Text(
                    stringResource(R.string.settings_monitoring_permission),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("Settings.monitoringPermission"),
                )
            }
        }
        TextButton(onClick = { context.startActivity(notificationSettings(context)) }) {
            Text(stringResource(R.string.settings_monitoring_permission_open))
        }
    }
}

/** The background-monitoring switch, with the reason it is off when it cannot be turned on. */
@Composable
private fun MonitoringSection(state: SettingsState, onEvent: (SettingsEvent) -> Unit) {
    if (!state.monitoring.shown) return
    val spacing = PohunekTheme.spacing
    val context = LocalContext.current
    // Re-read on every return, so a permission turned off in the system settings shows here at once.
    var allowed by remember { mutableStateOf(MonitoringNotifier.allowed(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = MonitoringNotifier.allowed(context) }
    // Monitoring is only visible through its notifications, so the switch asks for the permission before it turns on. A refusal still
    // turns monitoring on: the service notification then cannot show, which the line below says.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onEvent(SettingsEvent.SetMonitoring(true))
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = spacing.gutter), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_monitoring_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.settings_monitoring_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.monitoring.on,
                onCheckedChange = { on ->
                    when {
                        !on -> onEvent(SettingsEvent.SetMonitoring(false))
                        MonitoringNotifier.allowed(context) -> onEvent(SettingsEvent.SetMonitoring(true))
                        else -> askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                enabled = state.monitoring.enabled,
                modifier = Modifier.testTag("Settings.monitoring"),
            )
        }
        NotificationsEntry(allowed)
        state.monitoring.pause?.let { pause ->
            val line = when (pause.reason) {
                MonitoringPauseReason.DAILY_LIMIT -> R.string.settings_monitoring_paused
                MonitoringPauseReason.START_REFUSED -> R.string.settings_monitoring_refused
            }
            Text(
                stringResource(
                    line,
                    DateUtils.getRelativeTimeSpanString(pause.at.toEpochMilli(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("Settings.monitoringPaused"),
            )
        }
        if (!state.monitoring.enabled) {
            Text(
                stringResource(R.string.settings_monitoring_no_hosts),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("Settings.monitoringUnavailable"),
            )
        }
        state.monitoring.problem?.let {
            Text(
                stringResource(R.string.settings_storage_failed, it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("Settings.monitoringError"),
            )
        }
    }
}

@Composable
private fun LogsSection(state: SettingsState, onEvent: (SettingsEvent) -> Unit) {
    val spacing = PohunekTheme.spacing
    Column(Modifier.fillMaxWidth().padding(horizontal = spacing.gutter), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text(stringResource(R.string.settings_logs_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.settings_logs_content),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("Settings.logsContent"),
        )
        OutlinedButton(onClick = { onEvent(SettingsEvent.ExportLogs) }, enabled = !state.exporting, modifier = Modifier.testTag("Settings.exportLogs")) {
            Text(stringResource(if (state.exporting) R.string.settings_logs_exporting else R.string.settings_logs_export))
        }
        when (val note = state.exportNote) {
            null -> Unit
            ExportNote.Empty -> Text(stringResource(R.string.settings_logs_empty), modifier = Modifier.testTag("Settings.exportEmpty"))
            is ExportNote.Failed -> Text(
                stringResource(R.string.settings_logs_failed, note.reason),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("Settings.exportError"),
            )
        }
    }
}

/** The share sheet for the exported file: one stream, the description of its content as the message text, and a read grant for that URI only. */
private fun shareLogsIntent(uri: Uri, content: String, subject: String, title: String): Intent {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = LOG_EXPORT_MIME_TYPE
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, content)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, title)
}

/** The system screen of this app's notifications, where a refused permission is granted. */
private fun notificationSettings(context: Context): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

@Composable
private fun Outcome(outcome: SaveOutcome?) {
    val spacing = PohunekTheme.spacing
    when (outcome) {
        null -> Unit
        is SaveOutcome.Saved -> Text(
            stringResource(if (outcome.restartedConnections) R.string.settings_saved_restarted else R.string.settings_saved_running),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = spacing.gutter, vertical = spacing.sm).testTag("Settings.saved"),
        )
        is SaveOutcome.Refused -> Column(Modifier.padding(horizontal = spacing.gutter, vertical = spacing.sm).testTag("Settings.refusal")) {
            Text(stringResource(R.string.settings_refused), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
            outcome.lines.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
        is SaveOutcome.StorageFailed -> Text(
            stringResource(R.string.settings_storage_failed, outcome.reason),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = spacing.gutter, vertical = spacing.sm).testTag("Settings.storageError"),
        )
    }
}

@Composable
private fun TunableRow(item: TunableItem, saving: Boolean, onEvent: (SettingsEvent) -> Unit) {
    val spacing = PohunekTheme.spacing
    val key = item.tunable.key
    val unit = unitLabel(item.tunable.unit)
    Column(Modifier.fillMaxWidth().padding(horizontal = spacing.gutter), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(key, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace, modifier = Modifier.testTag("Settings.key.$key"))
        Text(stringResource(item.tunable.resources().help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = item.text,
            onValueChange = { onEvent(SettingsEvent.Edit(item.tunable, it)) },
            singleLine = true,
            enabled = !saving,
            isError = item.error != null,
            suffix = unit?.let { { Text(it) } },
            supportingText = {
                Text(
                    item.error ?: stringResource(R.string.settings_default, item.default.toString(), unit.orEmpty()).trim(),
                    modifier = Modifier.testTag(if (item.error != null) "Settings.error.$key" else "Settings.default.$key"),
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().testTag("Settings.value.$key"),
        )
        if (item.text.trim() != item.default.toString()) {
            TextButton(onClick = { onEvent(SettingsEvent.Reset(item.tunable)) }, enabled = !saving, modifier = Modifier.testTag("Settings.reset.$key")) {
                Text(stringResource(R.string.settings_reset))
            }
        }
    }
}

@Composable
private fun unitLabel(unit: TunableUnit): String? = when (unit) {
    TunableUnit.Milliseconds -> stringResource(R.string.unit_ms)
    TunableUnit.Seconds -> stringResource(R.string.unit_secs)
    TunableUnit.Bytes -> stringResource(R.string.unit_bytes)
    TunableUnit.Characters -> stringResource(R.string.unit_chars)
    TunableUnit.Count -> null
}
