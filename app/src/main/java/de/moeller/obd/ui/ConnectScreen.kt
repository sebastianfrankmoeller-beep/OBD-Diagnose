package de.moeller.obd.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import de.moeller.obd.session.ConnState
import de.moeller.obd.transport.AdapterTarget
import de.moeller.obd.transport.TransportType

@Composable
fun ConnectScreen() {
    val app = App.instance
    val session = app.session
    val ctx = LocalContext.current
    val state by session.state.collectAsState()
    val activeId by app.profiles.activeId.collectAsState()
    val profilesList by app.profiles.profiles.collectAsState()
    val profile = profilesList.firstOrNull { it.id == activeId } ?: profilesList.firstOrNull()
    val battery by session.battery.collectAsState()
    val log by session.log.collectAsState()

    var type by rememberSaveable { mutableStateOf(profile?.adapter?.type ?: TransportType.BLUETOOTH_LE) }
    var host by rememberSaveable { mutableStateOf("192.168.0.10") }
    var port by rememberSaveable { mutableStateOf("35000") }
    var scanning by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var showLog by remember { mutableStateOf(false) }
    val bleDevices = remember { mutableStateListOf<AdapterTarget>() }
    var permsGranted by remember { mutableStateOf(DeviceScanner.hasPermissions(ctx)) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        permsGranted = res.values.all { it }
        if (permsGranted) pendingAction?.invoke() else scanError = "Ohne Bluetooth-Berechtigung kann kein Adapter gefunden werden."
        pendingAction = null
    }

    fun withPerms(action: () -> Unit) {
        if (DeviceScanner.hasPermissions(ctx)) { permsGranted = true; action() }
        else { pendingAction = action; permLauncher.launch(DeviceScanner.requiredPermissions()) }
    }

    fun startScan() = withPerms {
        bleDevices.clear()
        scanError = null
        scanning = true
        DeviceScanner.startBleScan(ctx, 8000, onFound = { d ->
            if (bleDevices.none { it.address == d.address }) {
                if (DeviceScanner.looksLikeObd(d.name)) bleDevices.add(0, d) else bleDevices.add(d)
            }
        }, onDone = { err -> scanning = false; scanError = err })
    }

    DisposableEffect(Unit) { onDispose { DeviceScanner.stopBleScan(ctx) } }
    LaunchedEffect(type) { if (type == TransportType.BLUETOOTH_LE && bleDevices.isEmpty() && permsGranted && state !is ConnState.Connected) startScan() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Status
        SectionCard {
            when (val s = state) {
                is ConnState.Connected -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, null, tint = OkGreen)
                        Spacer(Modifier.width(8.dp))
                        Text("Verbunden", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    InfoRow("Fahrzeug", profile?.name ?: "–")
                    InfoRow("Adapter", s.adapter)
                    if (isExpert()) {
                        InfoRow("ELM-Version", s.elmVersion)
                        InfoRow("Protokoll", s.protocol)
                    }
                    InfoRow("Batterie", battery?.let { formatValue(it, 1) + " V" } ?: "–")
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { session.disconnect() }) { Text("Trennen") }
                }
                is ConnState.Connecting -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(s.step)
                    }
                }
                is ConnState.Failed -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(8.dp))
                        Text("Verbindung fehlgeschlagen", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(s.message, Modifier.padding(top = 6.dp))
                }
                ConnState.Disconnected -> {
                    Text("Nicht verbunden", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Adapter in die OBD-Buchse stecken, Zündung einschalten und unten den Adapter wählen.",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }

        if (state !is ConnState.Connected && state !is ConnState.Connecting) {
            // Zuletzt genutzter Adapter
            profile?.adapter?.let { last ->
                Button(onClick = { withPerms { session.connect(last) } }, modifier = Modifier.fillMaxWidth()) {
                    Text("Verbinden mit ${last.name} (${last.type.label})")
                }
            }

            SectionCard("Verbindungsart") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (t in listOf(TransportType.BLUETOOTH_LE, TransportType.BLUETOOTH_CLASSIC, TransportType.WIFI, TransportType.DEMO)) {
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                when (type) {
                    TransportType.BLUETOOTH_LE -> {
                        Text(
                            "Für Bluetooth-LE-Adapter wie Veepeak OBDCheck BLE, Vgate iCar Pro BLE oder OBDLink CX. " +
                                "Nicht in den Android-Einstellungen koppeln, sondern hier suchen.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { startScan() }, enabled = !scanning) {
                                Text(if (scanning) "Suche läuft …" else "Nach Adaptern suchen")
                            }
                            if (scanning) {
                                Spacer(Modifier.width(12.dp))
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            }
                        }
                        scanError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp)) }
                        for (d in bleDevices) DeviceRow(d, DeviceScanner.looksLikeObd(d.name)) {
                            DeviceScanner.stopBleScan(ctx); scanning = false
                            session.connect(d)
                        }
                        if (!scanning && bleDevices.isEmpty() && scanError == null && permsGranted) {
                            Text("Keine Geräte gefunden. Zündung an? Bluetooth und Standort eingeschaltet?",
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                    TransportType.BLUETOOTH_CLASSIC -> {
                        Text(
                            "Für klassische Bluetooth-Adapter (z. B. Vgate iCar Pro, OBDLink MX+). Den Adapter zuerst in den " +
                                "Android-Bluetooth-Einstellungen koppeln (PIN meist 1234 oder 0000).",
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) {
                            Text("Bluetooth-Einstellungen öffnen")
                        }
                        if (!permsGranted) {
                            OutlinedButton(onClick = { withPerms { } }) { Text("Bluetooth-Berechtigung erteilen") }
                        } else {
                            val paired = remember(permsGranted) { DeviceScanner.pairedDevices(ctx) }
                            if (paired.isEmpty()) Text("Keine gekoppelten Geräte.", style = MaterialTheme.typography.bodySmall)
                            for (d in paired) DeviceRow(d, DeviceScanner.looksLikeObd(d.name)) { session.connect(d) }
                        }
                    }
                    TransportType.WIFI -> {
                        Text(
                            "Handy zuerst mit dem WLAN des Adapters verbinden (z. B. \"WiFi_OBDII\"). Meist 192.168.0.10, Port 35000.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(host, { host = it }, label = { Text("IP-Adresse") }, singleLine = true, modifier = Modifier.weight(2f))
                            OutlinedTextField(
                                port, { port = it.filter { c -> c.isDigit() } }, label = { Text("Port") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            session.connect(AdapterTarget(TransportType.WIFI, "WLAN-Adapter", host.trim(), port.toIntOrNull() ?: 35000))
                        }) {
                            Icon(Icons.Filled.Wifi, null); Spacer(Modifier.width(8.dp)); Text("Verbinden")
                        }
                    }
                    TransportType.DEMO -> {
                        Text(
                            "Simuliertes Diesel-Fahrzeug mit Fehlercodes und Live-Daten, um die App ohne Auto auszuprobieren.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { session.connect(AdapterTarget(TransportType.DEMO, "Demo-Fahrzeug")) }) {
                            Text("Demo starten")
                        }
                    }
                }
            }
        }

        SectionCard("Hinweise") {
            Text(
                "Empfohlene Adapter: OBDLink MX+ oder Vgate iCar Pro. Billige ELM327-Klone (v2.1) verursachen oft " +
                    "Verbindungsabbrüche und sind fürs Codieren tabu. Der Standardteil funktioniert bei Benzinern ab 2001 " +
                    "und Dieseln ab 2004.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        TextButton(onClick = { showLog = !showLog }) { Text(if (showLog) "Kommunikationsprotokoll ausblenden" else "Kommunikationsprotokoll anzeigen") }
        if (showLog) {
            SectionCard {
                Text(
                    log.takeLast(80).joinToString("\n").ifEmpty { "Noch keine Kommunikation." },
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun DeviceRow(d: AdapterTarget, highlight: Boolean, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Bluetooth, null, tint = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name, fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal)
                Text(d.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Verbinden", color = MaterialTheme.colorScheme.primary)
        }
        HorizontalDivider()
    }
}
