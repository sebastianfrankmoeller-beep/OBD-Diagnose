package de.moeller.obd

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import de.moeller.obd.session.ConnState
import de.moeller.obd.ui.ConnectScreen
import de.moeller.obd.ui.DtcScreen
import de.moeller.obd.ui.LiveScreen
import de.moeller.obd.ui.ObdTheme
import de.moeller.obd.ui.StatusScreen
import de.moeller.obd.ui.VehiclesScreen

private data class Tab(val title: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Verbindung", Icons.Filled.Bluetooth),
    Tab("Fehler", Icons.Filled.ErrorOutline),
    Tab("Live", Icons.Filled.Speed),
    Tab("Status", Icons.Filled.FactCheck),
    Tab("Fahrzeug", Icons.Filled.DirectionsCar)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Display bleibt während der Diagnose an
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { ObdTheme { MainScaffold() } }
    }
}

@androidx.compose.runtime.Composable
private fun MainScaffold() {
    val session = App.instance.session
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val msg by session.message.collectAsState()
    val state by session.state.collectAsState()
    val activeId by App.instance.profiles.activeId.collectAsState()
    val profiles by App.instance.profiles.profiles.collectAsState()
    val profileName = profiles.firstOrNull { it.id == activeId }?.name

    LaunchedEffect(msg) {
        msg?.let {
            snackbar.showSnackbar(it)
            session.message.value = null
        }
    }
    // Nach erfolgreicher Verbindung direkt zu den Fehlern wechseln
    LaunchedEffect(state) {
        if (state is ConnState.Connected && tab == 0) {
            session.readDtcs()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Text(
                    when {
                        tab == 0 -> "OBD-Diagnose"
                        profileName != null -> "${tabs[tab].title} · $profileName"
                        else -> tabs[tab].title
                    }
                )
            })
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, null) },
                        label = { Text(t.title, maxLines = 1) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> ConnectScreen()
                1 -> DtcScreen()
                2 -> LiveScreen()
                3 -> StatusScreen()
                else -> VehiclesScreen()
            }
        }
    }
}
