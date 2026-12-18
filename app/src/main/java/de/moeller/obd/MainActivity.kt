package de.moeller.obd

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import de.moeller.obd.session.ConnState
import de.moeller.obd.ui.ConnectScreen
import de.moeller.obd.ui.DtcScreen
import de.moeller.obd.ui.EcuScreen
import de.moeller.obd.ui.LiveScreen
import de.moeller.obd.ui.MoreScreen
import de.moeller.obd.ui.ObdTheme

private data class Tab(val title: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Verbindung", Icons.Filled.Bluetooth),
    Tab("Fehler", Icons.Filled.ErrorOutline),
    Tab("Live", Icons.Filled.Speed),
    Tab("Steuergeräte", Icons.Filled.Memory),
    Tab("Mehr", Icons.Filled.MoreHoriz)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ObdTheme { MainScaffold(this) } }
    }

    fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

@Composable
private fun MainScaffold(activity: MainActivity) {
    val app = App.instance
    val session = app.session
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var moreSub by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val msg by session.message.collectAsState()
    val state by session.state.collectAsState()
    val theme by app.settings.theme.collectAsState()
    val activeId by app.profiles.activeId.collectAsState()
    val profiles by app.profiles.profiles.collectAsState()
    val profileName = profiles.firstOrNull { it.id == activeId }?.name

    LaunchedEffect(theme.keepScreenOn) { activity.keepScreenOn(theme.keepScreenOn) }
    LaunchedEffect(msg) {
        msg?.let {
            snackbar.showSnackbar(it)
            session.message.value = null
        }
    }
    // Fahrt-Modus: Fehlerspeicher und Steuergeräte nur im Expertenmodus (dafür nimmt Basti Car Scanner)
    val expert = theme.expert
    LaunchedEffect(expert) { if (!expert && (tab == 1 || tab == 3)) tab = 0 }
    LaunchedEffect(state) {
        if (state is ConnState.Connected && expert) session.readDtcs()
    }
    BackHandler(enabled = tab != 0 || moreSub != null) {
        if (moreSub != null) moreSub = null else tab = 0
    }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Text(if (tab == 0 || profileName == null) "OBD-Diagnose" else "${tabs[tab].title} · $profileName", maxLines = 1)
            })
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    if (!expert && (i == 1 || i == 3)) return@forEachIndexed
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i; if (i == 4) moreSub = null },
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
                3 -> EcuScreen(openMore = { sub -> moreSub = sub; tab = 4 })
                else -> MoreScreen(moreSub) { moreSub = it }
            }
        }
    }
}
