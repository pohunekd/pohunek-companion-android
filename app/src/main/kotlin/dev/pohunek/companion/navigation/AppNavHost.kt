// Navigation host adapted from opencode-mobile's AppNavHost (MIT), see THIRD_PARTY_NOTICES.md.
package dev.pohunek.companion.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.pohunek.companion.config.RuntimeConfig
import dev.pohunek.companion.core.data.hosts.KnownHosts
import dev.pohunek.companion.core.data.live.HostRegistry
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.debug
import dev.pohunek.companion.demo.DemoMode
import dev.pohunek.companion.demo.demoGraph
import dev.pohunek.companion.hosts.HostsScreen
import dev.pohunek.companion.hosts.HostsViewModel
import dev.pohunek.companion.monitoring.NotificationTapRequest
import dev.pohunek.companion.newsession.NewSessionScreen
import dev.pohunek.companion.newsession.NewSessionViewModel
import dev.pohunek.companion.sessions.GoneSessionNote
import dev.pohunek.companion.sessions.SessionListScreen
import dev.pohunek.companion.sessions.SessionListViewModel
import dev.pohunek.companion.sessions.TerminalScreen
import dev.pohunek.companion.settings.AboutScreen
import dev.pohunek.companion.settings.SettingsScreen
import dev.pohunek.companion.settings.SettingsViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.koin.mp.KoinPlatform

@Composable
fun AppNavHost(
    runtime: RuntimeConfig,
    tap: NotificationTapRequest?,
    onTapHandled: () -> Unit,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    var sessionGone by remember { mutableStateOf(false) }
    NotificationTapEffect(tap, onTapHandled, navController) { sessionGone = true }
    NavHost(navController = navController, startDestination = StartDestination, modifier = modifier) {
        composable<StartDestination> {
            val koin = remember { KoinPlatform.getKoin() }
            val demo = remember { koin.get<DemoMode>().active.value }
            val graph = if (demo) demoGraph else null
            val viewModel: SessionListViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        SessionListViewModel(
                            koin.get(graph), koin.get(graph), koin.get(graph), koin.get(graph), koin.get(), koin.get(), koin.get(),
                            runtime.configs.map { it.display }.distinctUntilChanged(),
                            demo,
                        )
                    }
                },
            )
            val detailValueMaxChars by remember { runtime.configs.map { it.display.detailValueMaxChars }.distinctUntilChanged() }
                .collectAsStateWithLifecycle(runtime.current().display.detailValueMaxChars)
            SessionListScreen(
                viewModel,
                detailValueMaxChars,
                sessionGone = if (sessionGone) GoneSessionNote(onDismiss = { sessionGone = false }) else null,
                onOpenTerminal = { route, sessionId ->
                    // Single-top: a double tap on a row must not stack two terminals.
                    navController.navigate(TerminalDestination(route.toString(), sessionId)) { launchSingleTop = true }
                },
                onOpenHosts = { navController.navigate(HostsDestination) { launchSingleTop = true } },
                onOpenSettings = { navController.navigate(SettingsDestination) { launchSingleTop = true } },
                onOpenNewSession = { host, project, group -> navController.openNewSession(host, project, group) },
            )
        }
        composable<NewSessionDestination> { entry ->
            val destination = entry.toRoute<NewSessionDestination>()
            val koin = remember { KoinPlatform.getKoin() }
            val viewModel: NewSessionViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { NewSessionViewModel(koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), runtime::current, koin.get(), destination) }
                },
            )
            NewSessionScreen(
                viewModel,
                onOpenTerminal = { route, sessionId ->
                    // The terminal replaces the form, so back from the terminal returns to the list.
                    navController.navigate(TerminalDestination(route.toString(), sessionId)) {
                        popUpTo<NewSessionDestination> { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onClose = { navController.popBackStack() },
            )
        }
        composable<HostsDestination> {
            val koin = remember { KoinPlatform.getKoin() }
            val factory = viewModelFactory { initializer { HostsViewModel(koin.get(), koin.get(), koin.get(), koin.get(), koin.get()) } }
            val viewModel: HostsViewModel = viewModel(factory = factory)
            HostsScreen(viewModel, onBack = { navController.popBackStack() }, onDemoChanged = {
                navController.navigate(StartDestination) {
                    popUpTo<StartDestination> { inclusive = true }
                    launchSingleTop = true
                }
            })
        }
        composable<SettingsDestination> {
            val viewModel = settingsViewModel(runtime)
            SettingsScreen(
                viewModel,
                onOpenAbout = { navController.navigate(AboutDestination) { launchSingleTop = true } },
                onBack = { navController.popBackStack() },
            )
        }
        composable<AboutDestination> { AboutScreen(onBack = { navController.popBackStack() }) }
        composable<TerminalDestination> { entry ->
            val destination = entry.toRoute<TerminalDestination>()
            // The attach settings are read when a terminal is opened.
            TerminalScreen(runtime.current(), destination.route, destination.sessionId, onBack = { navController.popBackStack() })
        }
    }
}

/** The settings form, built from the graph: its tunables, the log exporter and the background-monitoring switch. */
@Composable
private fun settingsViewModel(runtime: RuntimeConfig): SettingsViewModel {
    val koin = remember { KoinPlatform.getKoin() }
    return viewModel(
        factory = viewModelFactory {
            initializer { SettingsViewModel(runtime, koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get()) }
        },
    )
}

/**
 * Acts on the tap the activity handed in. It opens the tapped session's terminal, or the list when that session is gone or the extras
 * name nothing. The list is the root of the back stack in every case: Back returns to it from the terminal, and a tap replaces an open
 * terminal or a form instead of stacking on top of them.
 */
@Composable
private fun NotificationTapEffect(
    tap: NotificationTapRequest?,
    onHandled: () -> Unit,
    navController: NavHostController,
    onSessionGone: () -> Unit,
) {
    val koin = remember { KoinPlatform.getKoin() }
    LaunchedEffect(tap) {
        val request = tap ?: return@LaunchedEffect
        val graph = if (koin.get<DemoMode>().active.value) demoGraph else null
        val known: KnownHosts = koin.get(graph)
        val registry: HostRegistry = koin.get(graph)
        val outcome = resolveTap(request, known, registry, koin.get<RuntimeConfig>().current().notificationTapWait)
        koin.get<AppLog>().debug("notify.tap", listOf(LogField.state(outcome.logState())))
        when (outcome) {
            is TapOutcome.OpenSession -> navController.navigate(TerminalDestination(outcome.route.toString(), outcome.sessionId)) {
                popUpTo<StartDestination> { inclusive = false }
                launchSingleTop = true
            }

            TapOutcome.SessionGone -> {
                onSessionGone()
                navController.backToList()
            }

            TapOutcome.OpenList -> navController.backToList()
        }
        onHandled()
    }
}

/** Pops everything above the session list, which the tap's outcome leaves as the screen the app shows. */
private fun NavHostController.backToList() {
    popBackStack<StartDestination>(inclusive = false)
}

/** Opens the new-session form on top of the list. */
private fun NavHostController.openNewSession(host: String?, project: String?, group: String?) {
    navigate(NewSessionDestination(host, project, group)) { launchSingleTop = true }
}

/** The closed name of [TapOutcome] for the `state` field of the `notify.tap` log line. */
private fun TapOutcome.logState(): String = when (this) {
    is TapOutcome.OpenSession -> "open_session"
    TapOutcome.SessionGone -> "session_gone"
    TapOutcome.OpenList -> "open_list"
}
