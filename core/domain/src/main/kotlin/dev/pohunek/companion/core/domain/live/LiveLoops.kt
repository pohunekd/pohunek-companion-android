package dev.pohunek.companion.core.domain.live

/**
 * Whether the live loops run: while the app is visible, or while background monitoring is on. One
 * application-scoped holder asks this rule and owns the loops, so the session list and the
 * monitoring service never start or stop them themselves.
 */
fun liveLoopsRun(appVisible: Boolean, monitoringOn: Boolean): Boolean = appVisible || monitoringOn
