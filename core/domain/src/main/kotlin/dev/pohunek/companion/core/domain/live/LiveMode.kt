package dev.pohunek.companion.core.domain.live

/**
 * Which intervals and which liveness signal the live loops run with: the foreground ones while a screen is visible, the background
 * ones while only the monitoring service keeps the loops alive.
 */
enum class LiveMode { Foreground, Background }

/**
 * The mode the live loops run in, or null when they do not run: a visible screen is the [LiveMode.Foreground] whatever monitoring
 * does, monitoring alone is the [LiveMode.Background], and an unaccepted configuration runs nothing. A change of the answer restarts
 * the loops, which reconnects and re-seeds once, so returning to the foreground both restores the foreground intervals and corrects
 * what the background missed.
 */
fun liveLoopsMode(appVisible: Boolean, monitoringOn: Boolean, configAccepted: Boolean): LiveMode? = when {
    !configAccepted -> null
    appVisible -> LiveMode.Foreground
    monitoringOn -> LiveMode.Background
    else -> null
}
