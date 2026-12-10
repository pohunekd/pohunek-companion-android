package dev.pohunek.companion.demo

import androidx.lifecycle.Lifecycle
import dev.pohunek.companion.config.ConfigState
import dev.pohunek.companion.config.RuntimeConfig
import dev.pohunek.companion.core.data.hosts.KnownHosts
import dev.pohunek.companion.core.domain.live.LiveMode
import dev.pohunek.companion.core.domain.live.demoLoopsRun
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Owns the demo graph's live loops: while the demo is active and the app is visible, it runs the loops of the demo [hosts], and stops
 * them when the demo ends or the app goes to the background. The demo has no background monitoring and its transport never leaves the
 * process, so a hidden app needs no loop. [dev.pohunek.companion.live.LiveLoops] keeps the real loops off while the demo is active, so
 * the rules of the two owners exclude each other. Without this owner the demo registry stays empty and the list never leaves its
 * loading state.
 */
class DemoLoops(
    private val lifecycle: Lifecycle,
    private val demo: DemoMode,
    private val runtime: RuntimeConfig,
    private val hosts: KnownHosts,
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
            combine(visible, demo.active, accepted) { appVisible, inDemo, configAccepted ->
                demoLoopsRun(appVisible, inDemo, configAccepted)
            }.distinctUntilChanged().collectLatest { run -> if (run) runLoops() }
        }
    }

    /** Runs until the rule stops holding; returning starts the loops again, so every start seeds the list at once. */
    private suspend fun runLoops() {
        hosts.load()
        hosts.run(LiveMode.Foreground)
    }
}
