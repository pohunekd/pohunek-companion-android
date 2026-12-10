package dev.pohunek.companion.core.domain.live

/**
 * Whether the demo graph's live loops run: once a configuration was accepted, while the demo is active and the app is visible. The
 * demo has no background monitoring, so hiding the app stops its loops too, and the real loops stay off while it is active, so the two
 * owners never run at the same time.
 */
fun demoLoopsRun(appVisible: Boolean, inDemo: Boolean, configAccepted: Boolean): Boolean =
    liveLoopsMode(appVisible = appVisible && inDemo, monitoringOn = false, configAccepted = configAccepted) != null
