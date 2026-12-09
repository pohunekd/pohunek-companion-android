package dev.pohunek.companion.core.domain.newsession

import java.util.Random

/**
 * The metadata key that carries the launch key of one `session.new`. The daemon reserves and interprets no metadata key, so this is the
 * caller's convention.
 */
const val LAUNCH_METADATA_KEY: String = "launch"

/**
 * Bytes of randomness in a launch key; its hex form is 32 characters of `[0-9a-f]`, safe as a metadata value and without control
 * characters.
 */
const val LAUNCH_KEY_BYTES: Int = 16

/** Supplies the launch key of one submit; every call is a fresh key. */
fun interface LaunchKeys {
    fun next(): String
}

/**
 * A fresh launch key: [random]'s bytes as lowercase hex. The key is a correlation id, not a secret, but it never goes to the log next
 * to a name or a prompt: the lookup logs the session id and the error code only.
 */
fun launchKey(random: Random): String = ByteArray(LAUNCH_KEY_BYTES).also(random::nextBytes).joinToString("") { "%02x".format(it) }
