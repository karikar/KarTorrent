package hu.kartorrent

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.kartorrent.ui.ConnectionScreen
import hu.kartorrent.ui.DetailScreen
import hu.kartorrent.ui.MainScreen
import hu.kartorrent.ui.QbViewModel

class MainActivity : ComponentActivity() {

    private val vm: QbViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            App(vm)
        }
        // Elforgatáskor ne adjuk hozzá ugyanazt a torrentet újra.
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        vm.addExternal(uri)
    }
}

@Composable
private fun App(vm: QbViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    // A sötét mód a felhasználó választása; ha nincs, a rendszer beállítását követjük.
    val dark = s.darkTheme ?: isSystemInDarkTheme()

    // Üzenetek sorban, egymás után jelennek meg; a kulcs nélküli effekt nem szakítja meg őket.
    LaunchedEffect(Unit) {
        vm.events.collect { snackbar.showSnackbar(it) }
    }

    MaterialTheme(
        colorScheme = if (dark) darkColorScheme() else lightColorScheme(),
    ) {
        // A belső képernyők saját Scaffoldot használnak, ezért a gyökérnél nincs extra inset.
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbar) },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) {
                when {
                    !s.connected -> ConnectionScreen(vm)
                    s.selectedTorrent != null -> DetailScreen(vm)
                    else -> MainScreen(vm)
                }
            }
        }
    }
}
