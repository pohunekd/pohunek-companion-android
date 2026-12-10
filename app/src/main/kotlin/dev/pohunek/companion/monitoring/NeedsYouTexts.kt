package dev.pohunek.companion.monitoring

import android.content.Context
import dev.pohunek.companion.R
import dev.pohunek.companion.core.domain.notify.NeedsYouNotice
import dev.pohunek.companion.core.domain.notify.needsYouChannel
import dev.pohunek.companion.core.domain.sessions.HostedSession
import dev.pohunek.companion.core.domain.sessions.clipDisplay
import dev.pohunek.companion.core.domain.sessions.sessionDisplayName

/**
 * The words of a needs-you notification, built from what the session list already shows: the session's display name as the title,
 * the host and the wait as the text. The names come from daemon metadata, so they are sanitized by the list's own rules and cut to
 * [maxChars].
 */
class NeedsYouTexts(private val context: Context, private val maxChars: Int) {
    fun notice(session: HostedSession): NeedsYouNotice = NeedsYouNotice(
        key = session.key,
        waitingSince = session.session.waitingSince,
        title = clipDisplay(sessionDisplayName(session.session.info), maxChars),
        text = clipDisplay(
            context.getString(R.string.needs_you_notification_text, session.hostLabel, context.getString(R.string.needs_you_notification_wait)),
            maxChars,
        ),
        channel = needsYouChannel(session.session.info, session.session.attentionKinds),
    )
}
