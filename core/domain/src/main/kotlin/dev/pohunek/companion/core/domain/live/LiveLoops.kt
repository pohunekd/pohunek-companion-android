package dev.pohunek.companion.core.domain.live

/**
 * Which intervals and which liveness signal the live loops run with: the foreground ones while a screen is visible, the background
 * ones while only the monitoring service keeps the loops alive.
 */
enum class LiveMode { Foreground, Background }

/**
 * Whether the live loops run: once a configuration was accepted, while the app is visible or while
 * background monitoring is on. One application-scoped holder asks this rule and owns the loops, so
 * the session list and the monitoring service never start or stop them themselves. Nothing that
 * reads the configuration in force starts before it was accepted, so an invalid settings file shows
 * the configuration error screen instead of failing in a loop.
 */
fun liveLoopsRun(appVisible: Boolean, monitoringOn: Boolean, configAccepted: Boolean): Boolean =
    liveLoopsMode(appVisible, monitoringOn, configAccepted) != null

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

/**
 * Whether the demo graph's live loops run: once a configuration was accepted, while the demo is active and the app is visible. The
 * demo has no background monitoring, so hiding the app stops its loops too, and the real loops stay off while it is active, so the two
 * owners never run at the same time.
 */
fun demoLoopsRun(appVisible: Boolean, inDemo: Boolean, configAccepted: Boolean): Boolean =
    liveLoopsRun(appVisible = appVisible && inDemo, monitoringOn = false, configAccepted = configAccepted)
