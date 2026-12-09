package dev.pohunek.companion.monitoring

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dev.pohunek.companion.MainActivity
import dev.pohunek.companion.core.domain.sessions.SessionKey

/**
 * The content intent of a needs-you notification: what a tap on it opens. It is explicit to [MainActivity], immutable, and it carries
 * the waiting session's host route and id and nothing else, so no session name or text reaches another app through it.
 *
 * The activity treats those extras as untrusted input; see [dev.pohunek.companion.core.domain.notify.NotificationTarget].
 */
object NotificationTap {
    /** Extra: the waiting session's host, as `HostRoute.toString` writes it. */
    const val EXTRA_HOST: String = "pohunek.needs_you.host"

    /** Extra: the id of the session that waits for the owner. */
    const val EXTRA_SESSION_ID: String = "pohunek.needs_you.session"

    /** Extra: true on the tap of the summary, which opens the list and attaches to no session. */
    const val EXTRA_LIST: String = "pohunek.needs_you.list"

    /** The tap that opens the terminal of [key]'s session. */
    fun session(context: Context, key: SessionKey): PendingIntent = pending(context, requestCode(key)) {
        putExtra(EXTRA_HOST, key.host)
        putExtra(EXTRA_SESSION_ID, key.sessionId)
    }

    /** The tap that opens the list alone: the one on the summary, which stands for several waiting sessions and attaches to none. */
    fun list(context: Context): PendingIntent = pending(context, REQUEST_LIST) {
        putExtra(EXTRA_LIST, true)
    }

    private fun pending(context: Context, requestCode: Int, extras: Intent.() -> Unit): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply(extras)
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /**
     * Two sessions need two tap targets, and a pending intent's identity leaves the extras out: the request code has to tell them
     * apart. It is the session key's hash, so the same session keeps its code across the notifier's cancels and reposts.
     */
    private fun requestCode(key: SessionKey): Int = (key.hashCode() and REQUEST_MASK) or REQUEST_SESSION
    private const val REQUEST_LIST = 4

    /** Marks a request code as one of a session's; the summary's stays below it. */
    private const val REQUEST_SESSION = 8

    /** Keeps the marked bit free in the hash; clearing the lowest bits or not makes no difference to how two keys spread. */
    private const val REQUEST_MASK = -8 // 0xffff_fff8
}
