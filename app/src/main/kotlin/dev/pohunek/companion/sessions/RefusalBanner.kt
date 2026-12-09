package dev.pohunek.companion.sessions

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import dev.pohunek.companion.R
import dev.pohunek.companion.core.ui.theme.PohunekTheme

@Composable
internal fun RefusalBanner(refusal: AttachRefusal, onDismiss: () -> Unit) {
    val spacing = PohunekTheme.spacing
    Row(
        Modifier.fillMaxWidth().padding(horizontal = spacing.gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(refusalMessage(refusal)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f).testTag("SessionList.refusal"),
        )
        TextButton(onClick = onDismiss, modifier = Modifier.testTag("SessionList.refusalDismiss")) {
            Text(stringResource(R.string.session_list_refusal_dismiss))
        }
    }
}

private fun refusalMessage(refusal: AttachRefusal): Int = when (refusal) {
    AttachRefusal.External -> R.string.attach_refusal_external
    AttachRefusal.Starting -> R.string.attach_refusal_starting
    AttachRefusal.Ended -> R.string.attach_refusal_ended
    AttachRefusal.HostUnreachable -> R.string.attach_refusal_host_unreachable
}

/** The note that the tapped session is gone; null while the list shows no such note. */
data class GoneSessionNote(val onDismiss: () -> Unit)

/** The tap opened a session the host no longer lists; the list says so and nothing attaches. */
@Composable
internal fun GoneSessionBanner(onDismiss: () -> Unit) {
    val spacing = PohunekTheme.spacing
    Row(
        Modifier.fillMaxWidth().padding(horizontal = spacing.gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.session_list_session_gone),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f).testTag("SessionList.sessionGone"),
        )
        TextButton(onClick = onDismiss, modifier = Modifier.testTag("SessionList.sessionGoneDismiss")) {
            Text(stringResource(R.string.session_list_refusal_dismiss))
        }
    }
}

/** The outcome of the last resume: a failure or refusal in the error colour, a started session as plain information. */
@Composable
internal fun ResumeNoteBanner(note: ResumeNote, onDismiss: () -> Unit) {
    val spacing = PohunekTheme.spacing
    val text = when (note) {
        is ResumeNote.Started -> stringResource(R.string.resume_started, note.name)
        is ResumeNote.Refused -> note.sentence
        is ResumeNote.Failed ->
            note.hostLabel?.let { stringResource(R.string.resume_failed_on_host, note.sessionId, it, note.detail) }
                ?: stringResource(R.string.resume_failed, note.sessionId, note.detail)
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = spacing.gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (note is ResumeNote.Started) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f).testTag("SessionList.resumeNote"),
        )
        TextButton(onClick = onDismiss, modifier = Modifier.testTag("SessionList.resumeNoteDismiss")) {
            Text(stringResource(R.string.session_list_refusal_dismiss))
        }
    }
}

/** What the last group write did not reach, in the error colour; the daemon's reason is untrusted text already cleaned by the command. */
@Composable
internal fun GroupNoteBanner(note: GroupWriteNote, onDismiss: () -> Unit) {
    val spacing = PohunekTheme.spacing
    val reason = note.reason ?: stringResource(R.string.group_write_not_connected)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = spacing.gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.group_write_failed, note.failed, note.total, note.hostLabel, reason),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f).testTag("SessionList.groupNote"),
        )
        TextButton(onClick = onDismiss, modifier = Modifier.testTag("SessionList.groupNoteDismiss")) {
            Text(stringResource(R.string.session_list_refusal_dismiss))
        }
    }
}
