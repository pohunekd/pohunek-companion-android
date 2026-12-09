// Edge-to-edge activity shell adapted from opencode-mobile's MainActivity (MIT), see THIRD_PARTY_NOTICES.md.
package dev.pohunek.companion

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pohunek.companion.config.ApplyResult
import dev.pohunek.companion.config.ConfigState
import dev.pohunek.companion.config.RuntimeConfig
import dev.pohunek.companion.core.ui.theme.PohunekTheme
import dev.pohunek.companion.monitoring.NotificationTap
import dev.pohunek.companion.monitoring.NotificationTapRequest
import dev.pohunek.companion.navigation.AppNavHost
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

class MainActivity : ComponentActivity() {
    /**
     * The tap on a needs-you notification that started or resumed the activity, until the navigation host has acted on it; null when
     * nothing was tapped. The extras are taken out of the intent once it is read, so a recreation of the same intent — a rotation, or the
     * system restarting the activity from its saved state — is no tap, while a tap that arrives for a process the system had killed is
     * still read: it comes in as the intent the activity starts with.
     */
    private var tap by mutableStateOf<NotificationTapRequest?>(null)

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        tap = NotificationTapRequest.read(intent)
        consumeTap()
        setContent {
            PohunekTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .semantics { testTagsAsResourceId = true },
                ) {
                    val runtime = remember { KoinPlatform.getKoin().get<RuntimeConfig>() }
                    val scope = rememberCoroutineScope()
                    var discardFailure by remember { mutableStateOf<String?>(null) }
                    when (val state = runtime.state.collectAsStateWithLifecycle().value) {
                        is ConfigState.Valid -> AppNavHost(runtime, tap, onTapHandled = { tap = null })
                        is ConfigState.Invalid -> ConfigErrorScreen(
                            state,
                            discardFailure,
                            onDiscardSaved = { scope.launch { discardFailure = (runtime.apply(emptyMap()) as? ApplyResult.StorageFailed)?.reason } },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        tap = NotificationTapRequest.read(intent)
        consumeTap()
    }

    /** Takes the tap extras out of the activity's intent, so that the same intent read again opens nothing. */
    private fun consumeTap() {
        intent?.removeExtra(NotificationTap.EXTRA_HOST)
        intent?.removeExtra(NotificationTap.EXTRA_SESSION_ID)
        intent?.removeExtra(NotificationTap.EXTRA_LIST)
    }
}
