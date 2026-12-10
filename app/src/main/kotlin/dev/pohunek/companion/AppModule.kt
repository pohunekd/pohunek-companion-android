package dev.pohunek.companion

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.util.AtomicFile
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dev.pohunek.companion.config.RuntimeConfig
import dev.pohunek.companion.config.SETTINGS_FILE
import dev.pohunek.companion.core.data.actions.SessionActionRunner
import dev.pohunek.companion.core.data.commands.SessionCommands
import dev.pohunek.companion.core.data.discovery.HostDiscovery
import dev.pohunek.companion.core.data.hosts.HostStore
import dev.pohunek.companion.core.data.hosts.HostsRepository
import dev.pohunek.companion.core.data.hosts.KnownHosts
import dev.pohunek.companion.core.data.layout.LayoutRepository
import dev.pohunek.companion.core.data.layout.LayoutStore
import dev.pohunek.companion.core.data.layout.RecentProjectsStore
import dev.pohunek.companion.core.data.live.HostLiveFactory
import dev.pohunek.companion.core.data.live.HostRegistry
import dev.pohunek.companion.core.data.live.LastSessionsStore
import dev.pohunek.companion.core.data.live.LocalNetworkGuardTransport
import dev.pohunek.companion.core.data.live.TcpHostTransport
import dev.pohunek.companion.core.data.log.HOST_KEY_SALT_BYTES
import dev.pohunek.companion.core.data.log.HostKeyer
import dev.pohunek.companion.core.data.log.JsonLineLog
import dev.pohunek.companion.core.data.log.LogMirror
import dev.pohunek.companion.core.data.log.RotatingLogFile
import dev.pohunek.companion.core.data.newsession.NewSessions
import dev.pohunek.companion.core.data.settings.MonitoringStore
import dev.pohunek.companion.core.data.settings.SettingsStore
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogLevel
import dev.pohunek.companion.core.domain.newsession.LaunchKeys
import dev.pohunek.companion.core.domain.newsession.launchKey
import dev.pohunek.companion.hosts.LocalNetworkPermission
import dev.pohunek.companion.live.LiveLoops
import dev.pohunek.companion.monitoring.LostHostMonitor
import dev.pohunek.companion.monitoring.LostHostNotifier
import dev.pohunek.companion.monitoring.MonitoringRestart
import dev.pohunek.companion.monitoring.MonitoringRun
import dev.pohunek.companion.monitoring.MonitoringServiceController
import dev.pohunek.companion.monitoring.MonitoringSetting
import dev.pohunek.companion.monitoring.NeedsYouMonitor
import dev.pohunek.companion.monitoring.NeedsYouNotifier
import dev.pohunek.companion.monitoring.OpenTerminal
import dev.pohunek.companion.settings.LogExporter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.time.Clock
import kotlin.time.TimeSource

/** Qualifier of the dispatcher that runs blocking I/O. */
val ioDispatcher = named("io")

/** Qualifier of the dispatcher that runs UI-thread work. */
val mainDispatcher = named("main")

/** Qualifier of the dispatcher that runs on the UI thread without re-dispatching when it is already there. */
val mainImmediateDispatcher = named("main-immediate")

/** The hosts live in this file of the app's private files directory. */
private const val HOSTS_FILE = "hosts.json"
private const val LAYOUT_FILE = "layout.json"
private const val LAST_SESSIONS_FILE = "last_sessions.json"
private const val RECENT_PROJECTS_FILE = "recent_projects.json"
private const val MONITORING_FILE = "monitoring.json"

/** The structured log lives in this directory and file of the app's private files directory. */
private const val LOG_DIRECTORY = "logs"
private const val LOG_FILE = "app.log"
private const val HOST_KEY_SALT_FILE = "host_key_salt"
private const val LOGCAT_TAG = "Pohunek"

/** Koin bindings owned by the application shell. */
val appModule = module {
    single<CoroutineDispatcher>(ioDispatcher) { Dispatchers.IO }
    single<CoroutineDispatcher>(mainDispatcher) { Dispatchers.Main }
    single<CoroutineDispatcher>(mainImmediateDispatcher) { Dispatchers.Main.immediate }
    single { HostStore(AtomicFile(File(get<Context>().filesDir, HOSTS_FILE)), get(ioDispatcher)) }
    single<Clock> { Clock.systemUTC() }
    single { HostsRepository(get(), get()) }
    single { LayoutStore(AtomicFile(File(get<Context>().filesDir, LAYOUT_FILE)), get(ioDispatcher)) }
    single { LayoutRepository(get(), get(), get()) }
    single { RecentProjectsStore(AtomicFile(File(get<Context>().filesDir, RECENT_PROJECTS_FILE)), get(ioDispatcher), get()) }
    single { SettingsStore(AtomicFile(File(get<Context>().filesDir, SETTINGS_FILE)), get(ioDispatcher)) }
    single { MonitoringStore(AtomicFile(File(get<Context>().filesDir, MONITORING_FILE)), get(ioDispatcher)) }
    single { MonitoringSetting(get(), get()) }
    // The system's pause of background monitoring: the service records it, the controller and the live loops read it.
    single { MonitoringRun(get()) }
    // One source for the tunables: consumers read the value in force whenever they use it.
    single { RuntimeConfig(get<Context>().resources, get()) }
    single {
        val context = get<Context>()
        val runtime = get<RuntimeConfig>()
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val onWriteFailure: (IOException) -> Unit = { failure -> Log.w(LOGCAT_TAG, "cannot write the log: ${failure.message}") }
        // The salt lives outside the exported log directory and outside Auto Backup. Without it the keys stay valid for this process only.
        val logFile = RotatingLogFile(File(context.filesDir, LOG_DIRECTORY), LOG_FILE) { runtime.logMaxBytes() }
        // Lines written under another salt (or the unsalted keys of older versions) are removed when a salt is created.
        val hostKeyer = try {
            HostKeyer.loadOrCreate(File(context.noBackupFilesDir, HOST_KEY_SALT_FILE), SecureRandom(), logFile::clear)
        } catch (failure: IOException) {
            Log.w(LOGCAT_TAG, "host key salt unavailable, host keys are valid for this process only: ${failure.message}")
            HostKeyer(ByteArray(HOST_KEY_SALT_BYTES).also(SecureRandom()::nextBytes))
        }
        JsonLineLog(
            logFile,
            get(),
            hostKeyer,
            if (debuggable) LogMirror { level, _, line -> Log.println(level.priority(), LOGCAT_TAG, line) } else null,
            onWriteFailure,
        )
    } bind AppLog::class
    single { LogExporter(get(), get(), get(ioDispatcher)) }
    // The process lifecycle: the live loops run while the app is visible or background monitoring is on.
    single<Lifecycle> { ProcessLifecycleOwner.get().lifecycle }
    // One owner of the live loops for the process: the session list and the monitoring service read the registry it runs.
    single { LiveLoops(get(), get<MonitoringSetting>().on, get<MonitoringRun>().paused, get(), get(), get(), get(), get(mainImmediateDispatcher)) }
    // The monitoring service runs while the switch is on: started while the app is visible, kept in the foreground after that.
    single { MonitoringServiceController(get(), get(), get(), get(), get(), get(), get()) }
    single { MonitoringRestart(get(), get()) }
    // The notifications of the sessions that need the owner: one watcher for the process, so the service and its summary agree.
    single { OpenTerminal() }
    single { NeedsYouNotifier(get()) }
    single { NeedsYouMonitor(get(), get(), get(), get(), get(), get(), get(), get()) }
    // The notification about a host background monitoring lost: one watcher for the process, like the needs-you one.
    single { LostHostNotifier(get()) }
    single { LostHostMonitor(get(), get(), get(), get(), get(), get()) }
    // One registry for the process: the session list and the hosts screen read the same loops.
    single {
        val runtime = get<RuntimeConfig>()
        val io = get<CoroutineDispatcher>(ioDispatcher)
        val context = get<Context>()
        HostRegistry(
            HostLiveFactory(
                { runtime.current().live },
                TimeSource.Monotonic,
                get(),
                { route, live, intervals ->
                    LocalNetworkGuardTransport(
                        route,
                        TcpHostTransport(
                            route,
                            runtime.current().client,
                            io,
                            live.notificationPageSize,
                            live.listPaging,
                            intervals.heartbeat,
                        ),
                        { LocalNetworkPermission.granted(context) },
                    )
                },
            ),
            get(),
        )
    }
    single { LastSessionsStore(AtomicFile(File(get<Context>().filesDir, LAST_SESSIONS_FILE)), get(ioDispatcher), get()) }
    single { NetworkMonitor(get<Context>().getSystemService(ConnectivityManager::class.java), get(), get()) }
    // One discovery for the process: the hosts screen shows what the session list's foreground period found.
    single {
        val runtime = get<RuntimeConfig>()
        HostDiscovery({ runtime.current().client }, { runtime.current().discovery }, get(ioDispatcher), get())
    }
    single {
        val runtime = get<RuntimeConfig>()
        KnownHosts(get(), get(), get(), { runtime.current().live }, discover = true)
    }
    single {
        val runtime = get<RuntimeConfig>()
        SessionCommands({ runtime.current().client }, get(ioDispatcher), get())
    }
    single {
        val runtime = get<RuntimeConfig>()
        NewSessions(
            { runtime.current().client },
            { runtime.current().newSession.client },
            { runtime.current().live.listPaging },
            { runtime.current().newSession.launchLookup },
            get(ioDispatcher),
            get(),
        )
    }
    // One generator for the process; every submit draws a fresh launch key from the secure random.
    single<LaunchKeys> {
        val random = SecureRandom()
        LaunchKeys { launchKey(random) }
    }
    single {
        val runtime = get<RuntimeConfig>()
        SessionActionRunner({ runtime.current().actionClient }, get(ioDispatcher), get())
    }
}

private fun LogLevel.priority(): Int = when (this) {
    LogLevel.Debug -> Log.DEBUG
    LogLevel.Info -> Log.INFO
    LogLevel.Warn -> Log.WARN
    LogLevel.Error -> Log.ERROR
}
