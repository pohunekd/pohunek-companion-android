package dev.pohunek.companion.live

import androidx.lifecycle.Lifecycle
import dev.pohunek.companion.NetworkMonitor
import dev.pohunek.companion.config.ConfigState
import dev.pohunek.companion.config.RuntimeConfig
import dev.pohunek.companion.core.data.hosts.KnownHosts
import dev.pohunek.companion.core.domain.live.LiveMode
import dev.pohunek.companion.core.domain.live.liveLoopsMode
import dev.pohunek.companion.demo.DemoMode
import dev.pohunek.companion.monitoring.MonitoringPause
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Owns the process's live loops: once the configuration was accepted, while the app is visible or background monitoring is on, it runs
 * the loops of [hosts] and the [network] monitor, and stops them otherwise. Every consumer behind the loops reads the configuration in
 * force, so none of them may start while it is invalid. The session list reads the registry the loops fill and never starts or stops
 * them; the monitoring service only asks for them to stay on. A pause the system put monitoring in ends them
 * too, so the connections close cleanly instead of being cut off when the service stops. The demo graph runs its
 * own registry in-process, so the real loops stay off while the demo is active.
 */
class LiveLoops(
    private val lifecycle: Lifecycle,
    private val monitoringOn: StateFlow<Boolean>,
    private val pause: StateFlow<MonitoringPause?>,
    private val runtime: RuntimeConfig,
    private val hosts: KnownHosts,
    private val network: NetworkMonitor,
    private val demo: DemoMode,
    private val main: CoroutineDispatcher,
) {
    private val scope = CoroutineScope(SupervisorJob() + main)

    private var started = false

    /** Starts following the rule; the loops then run until the process ends. Calling it again does nothing. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            val visible = lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }
            val accepted = runtime.state.map { it is ConfigState.Valid }
            combine(visible, monitoringOn, accepted, demo.active, pause) { appVisible, monitoring, configAccepted, inDemo, paused ->
                // A pause the system put monitoring in keeps nothing alive: it would only hold sockets open until the process is gone.
                liveLoopsMode(appVisible && !inDemo, monitoring && !inDemo && paused == null, configAccepted)
            }.distinctUntilChanged().collectLatest { mode -> if (mode != null) runLoops(mode) }
        }
    }

    /**
     * Runs until the rule stops holding or the mode changes; returning starts the loops again, so every start reconnects and re-seeds at
     * once with the intervals of [mode]. The hosts file is read here, not by a screen: a process the system restarted for the monitoring
     * service has no screen to read it.
     */
    private suspend fun runLoops(mode: LiveMode): Unit = coroutineScope {
        hosts.load()
        launch { network.run() }
        hosts.run(mode)
    }
}
