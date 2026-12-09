package dev.pohunek.companion.monitoring

import android.content.Intent
import android.os.Bundle

/**
 * The tap extras of the intent that started or resumed [dev.pohunek.companion.MainActivity], as they were read. A notification tap is
 * untrusted input: the values are taken as they are and the app decides what they may open; see
 * [dev.pohunek.companion.core.domain.notify.NotificationTarget].
 *
 * @see NotificationTap for what the app itself puts in them.
 */
data class NotificationTapRequest(val host: String?, val sessionId: String?, val list: Boolean = false) {
    companion object {
        /**
         * The tap [intent] carries; null for the app's own launch or any other intent, which hold no tap extras. The bundle comes from
         * outside the app, so one that cannot be read at all is no tap either, never a crash.
         */
        fun read(intent: Intent?): NotificationTapRequest? = intent?.tappedExtras()?.let { extras ->
            if (extras.getBoolean(NotificationTap.EXTRA_LIST)) {
                NotificationTapRequest(null, null, list = true)
            } else {
                // A typed read warns and answers null for an extra of another type, so only a string can be a route or an id.
                extras.getString(NotificationTap.EXTRA_HOST)?.let { host ->
                    NotificationTapRequest(host, extras.getString(NotificationTap.EXTRA_SESSION_ID))
                }
            }
        }

        /** The bundle of [this] intent, or null when it comes from outside the app and cannot be read at all. */
        @Suppress("TooGenericExceptionCaught", "SwallowedException") // Untrusted input: an unreadable bundle is not a tap.
        private fun Intent.tappedExtras(): Bundle? = try {
            extras
        } catch (unreadable: RuntimeException) {
            null
        }
    }
}
