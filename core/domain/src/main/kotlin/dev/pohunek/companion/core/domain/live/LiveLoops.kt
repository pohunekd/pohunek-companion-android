package dev.pohunek.companion.core.domain.live

/**
 * Whether the live loops run: once a configuration was accepted, while the app is visible or while
 * background monitoring is on. One application-scoped holder asks this rule and owns the loops, so
 * the session list and the monitoring service never start or stop them themselves. Nothing that
 * reads the configuration in force starts before it was accepted, so an invalid settings file shows
 * the configuration error screen instead of failing in a loop.
 */
fun liveLoopsRun(appVisible: Boolean, monitoringOn: Boolean, configAccepted: Boolean): Boolean = configAccepted && (appVisible || monitoringOn)
