package dev.pohunek.companion.core.domain.live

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
 * Whether the demo graph's live loops run: once a configuration was accepted, while the demo is active and the app is visible. The
 * demo has no background monitoring, so hiding the app stops its loops too, and the real loops stay off while it is active, so the two
 * owners never run at the same time.
 */
fun demoLoopsRun(appVisible: Boolean, inDemo: Boolean, configAccepted: Boolean): Boolean =
    liveLoopsRun(appVisible = appVisible && inDemo, monitoringOn = false, configAccepted = configAccepted)
