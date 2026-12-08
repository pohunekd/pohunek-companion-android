package dev.pohunek.companion.monitoring

import dev.pohunek.companion.core.domain.sessions.SessionKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The session whose terminal is open in the app, if any. A session the owner is looking at is not posted as needing them, because the
 * terminal shows what it waits for; the terminal destination sets this while it is on screen.
 */
class OpenTerminal {
    private val current = MutableStateFlow<SessionKey?>(null)

    val open: StateFlow<SessionKey?> get() = current

    /** Called when a terminal screen appears, and with null when it leaves. Only one terminal is on screen at a time. */
    fun set(key: SessionKey?) {
        current.value = key
    }
}
