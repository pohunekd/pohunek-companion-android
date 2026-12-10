package dev.pohunek.companion.monitoring

import android.content.Context
import dev.pohunek.companion.R
import dev.pohunek.companion.core.domain.notify.LostHostNotice
import dev.pohunek.companion.core.domain.notify.MonitoredHost
import dev.pohunek.companion.core.domain.notify.downFor
import dev.pohunek.companion.core.domain.sessions.clipDisplay

/**
 * The words of a lost-host notification: the host as the session list names it, and how long monitoring has not reached it when the
 * notification was posted. Both texts are cut to [maxChars].
 */
class LostHostTexts(private val context: Context, private val maxChars: Int) {
    fun notice(host: MonitoredHost): LostHostNotice {
        val minutes = host.downFor.inWholeMinutes.coerceAtLeast(1)
        return LostHostNotice(
            route = host.route,
            title = host.title,
            text = clipDisplay(context.getString(R.string.lost_host_notification_text, minutes), maxChars),
        )
    }
}
