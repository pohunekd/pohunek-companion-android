// Koin start-up adapted from opencode-mobile's OpenCodeApplication (MIT), see THIRD_PARTY_NOTICES.md.
package dev.pohunek.companion

import android.app.Application
import dev.pohunek.companion.core.data.di.dataModule
import dev.pohunek.companion.demo.DemoLoops
import dev.pohunek.companion.demo.demoModule
import dev.pohunek.companion.live.LiveLoops
import dev.pohunek.companion.monitoring.MonitoringRestart
import dev.pohunek.companion.monitoring.MonitoringServiceController
import dev.pohunek.companion.monitoring.MonitoringSetting
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class PohunekApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val koin = startKoin {
            androidContext(this@PohunekApplication)
            modules(dataModule, appModule, demoModule)
        }.koin
        // Read before the first screen and before a monitoring service may be started.
        val monitoring = koin.get<MonitoringSetting>()
        monitoring.load()
        // The live loops outlive every screen: they run while the app is visible or background monitoring is on.
        koin.get<LiveLoops>().start()
        // The demo graph's loops have the same one owner, so the list shows the synthetic sessions while the demo is active.
        koin.get<DemoLoops>().start()
        // The monitoring service follows the switch and the app's visibility; it starts with the first visible moment.
        koin.get<MonitoringServiceController>().start()
        // A process killed while monitoring was on ends the service without a callback; the reason the system recorded is logged here.
        if (monitoring.on.value) koin.get<MonitoringRestart>().logLastExit()
    }
}
