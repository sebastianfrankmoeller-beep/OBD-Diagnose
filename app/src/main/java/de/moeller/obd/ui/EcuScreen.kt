package de.moeller.obd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import de.moeller.obd.dashboard.DashWidget
import de.moeller.obd.dashboard.WidgetStyle
import de.moeller.obd.ddt.DdtEcu
import de.moeller.obd.ddt.DdtRequest
import de.moeller.obd.renault.EcuDtc
import de.moeller.obd.renault.FailureTypes
import de.moeller.obd.renault.RenaultEcu
import de.moeller.obd.renault.RenaultEcus
import de.moeller.obd.session.ConnState
import de.moeller.obd.session.LiveSources
import kotlinx.coroutines.launch

@Composable
fun EcuScreen(openMore: (String) -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val ecu = selected?.let { code -> RenaultEcus.trafic3.firstOrNull { it.code == code } }
    if (ecu != null) EcuDetail(ecu, onBack = { selected = null }, openMore = openMore)
    else EcuList(onOpen = { selected = it.code }, openMore = openMore)
}

@Composable
private fun EcuList(onOpen: (RenaultEcu) -> Unit, openMore: (String) -> Unit) {
    val app = App.instance
    val session = app.session
    val state by session.state.collectAsState()
    val results by session.ecuResults.collectAsState()
    val progress by session.ecuScanProgress.collectAsState()
    val busy by session.ecuBusy.collectAsState()
    val ddtFiles by app.ddt.files.collectAsState()
    val connected = state is ConnState.Connected

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionCard("Renault Trafic III – Steuergeräte") {
                Text(
                    "Prüft alle Steuergeräte deines Trafic (Motor, ABS/ESP, Airbag, Bordnetz, Tacho, Klima …) auf Fehler, " +
                        "auch die, die eine normale OBD-App nicht sieht.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { session.scanEcus() }, enabled = connected && !busy) {
                        Icon(Icons.Filled.Search, null); Spacer(Modifier.width(6.dp)); Text("Alle prüfen")
                    }
                    if (busy) {
                        Spacer(Modifier.width(12.dp))
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
                    }
                }
                progress?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                if (!connected) Text("Zuerst unter „Verbindung“ verbinden.", Modifier.padding(top = 6.dp))
            }
        }
        if (results.isNotEmpty()) {
            item {
                val found = results.values.count { it.reachable }
                val errs = results.values.sumOf { it.dtcs.size }
                Text("$found Steuergeräte gefunden, $errs Fehler", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        items(RenaultEcus.trafic3, key = { it.code }) { ecu ->
            val r = results[ecu.code]
            val files = ddtFiles.count { it.sendId.equals(ecu.tx, true) }
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(ecu) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val (icon, tint) = when {
                    r == null -> Icons.Filled.RemoveCircleOutline to MaterialTheme.colorScheme.onSurfaceVariant
                    !r.reachable -> Icons.Filled.RemoveCircleOutline to MaterialTheme.colorScheme.outline
                    r.dtcs.isNotEmpty() -> Icons.Filled.ErrorOutline to WarnOrange
                    else -> Icons.Filled.CheckCircle to OkGreen
                }
                Icon(icon, null, tint = tint)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(ecu.name, fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            r == null -> "nicht geprüft"
                            !r.reachable -> "nicht vorhanden / antwortet nicht"
                            r.dtcs.isEmpty() -> "OK, keine Fehler"
                            else -> "${r.dtcs.size} Fehler: " + r.dtcs.take(3).joinToString(", ") { it.display }
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (isExpert()) Text(ecu.shortName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
        }
        item {
            SectionCard("Messwerte") {
                Text(
                    "Tippe ein Steuergerät an. Unter „Messwerte“ findest du z. B. Rußbeladung des Partikelfilters, Raildruck, Batterie, " +
                        "Reifendruck oder den Kilometerstand im Tacho.",
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = { openMore("finder") }) { Text("Einstellung im Auto herausfinden") }
            }
        }
    }
}

@Composable
private fun EcuDetail(ecu: RenaultEcu, onBack: () -> Unit, openMore: (String) -> Unit) {
    val app = App.instance
    val session = app.session
    val ctx = LocalContext.current
    val state by session.state.collectAsState()
    val results by session.ecuResults.collectAsState()
    val busy by session.ecuBusy.collectAsState()
    val ddtFiles by app.ddt.files.collectAsState()
    val connected = state is ConnState.Connected
    val res = results[ecu.code]
    val files = ddtFiles.filter { it.sendId.equals(ecu.tx, true) }
    var fileId by rememberSaveable(ecu.code) { mutableStateOf(files.firstOrNull()?.id) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    val profile = app.profiles.active
    val expert = isExpert()
    if (!expert && tab > 1) tab = 0

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
            Column(Modifier.weight(1f)) {
                Text(ecu.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (expert) Text("${ecu.shortName} · CAN ${ecu.tx} → ${ecu.rx}", style = MaterialTheme.typography.labelSmall)
            }
            if (busy) CircularProgressIndicator(Modifier.size(22.dp).padding(end = 4.dp), strokeWidth = 3.dp)
        }
        TabRow(selectedTabIndex = tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Fehler") })
            Tab(tab == 1, { tab = 1 }, text = { Text("Messwerte") })
            if (expert) {
                Tab(tab == 2, { tab = 2 }, text = { Text("Codierung") })
                Tab(tab == 3, { tab = 3 }, text = { Text("Scanner") })
            }
        }
        if ((tab == 1 || tab == 2) && files.size > 1 && expert) {
            FlowRow(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (f in files) FilterChip(fileId == f.id, { fileId = f.id }, label = { Text(f.ecuName, maxLines = 1) })
            }
        }
        val ddtEcu: DdtEcu? = remember(fileId) { fileId?.let { app.ddt.load(it) } }
        when (tab) {
            0 -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { session.rereadEcu(ecu) }, enabled = connected && !busy) {
                        Icon(Icons.Filled.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Lesen")
                    }
                    OutlinedButton(onClick = { confirmClear = true }, enabled = connected && !busy && res?.reachable == true) {
                        Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(6.dp)); Text("Löschen")
                    }
                }
                when {
                    res == null -> Text("Noch nicht gelesen.")
                    !res.reachable -> Text("Steuergerät antwortet nicht. Entweder nicht verbaut oder Zündung aus.")
                    else -> {
                        if (expert) SectionCard("Kennung") {
                            Text(res.ident?.summary() ?: "–", style = MaterialTheme.typography.bodySmall)
                            Text("Protokoll: ${res.protocol?.name ?: "?"}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (res.dtcs.isEmpty()) Text("Keine Fehler gespeichert.", fontWeight = FontWeight.SemiBold)
                        for (d in res.dtcs) EcuDtcCard(ecu, d, profile)
                    }
                }
            }
            1 -> if (ddtEcu == null) NoDdt(openMore) else DdtReadList(ddtEcu, connected)
            2 -> if (ddtEcu == null || ddtEcu.writeRequests.isEmpty()) NoCoding(openMore) else CodingList(ddtEcu, connected)
            else -> DidScanner(ecu, connected)
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Fehler in ${ecu.name} löschen?") },
        text = { Text("Die aktuellen Fehler werden vorher im Verlauf gespeichert und bleiben dort nachvollziehbar. Die Ursache wird durch das Löschen nicht behoben.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; session.clearEcu(ecu) }) { Text("Löschen") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Abbrechen") } }
    )
}

@Composable
private fun NoDdt(openMore: (String) -> Unit) {
    Column(Modifier.padding(16.dp)) {
        Text("Für dieses Steuergerät sind noch keine Messwerte hinterlegt. Fehler lesen und löschen funktioniert trotzdem.")
        if (isExpert()) TextButton(onClick = { openMore("ddt") }) { Text("Eigene DDT-Datei laden") }
    }
}

@Composable
private fun NoCoding(openMore: (String) -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Für Codierungen gibt es keine freie, geprüfte Quelle.", fontWeight = FontWeight.SemiBold)
        Text("Die genauen Bytes für Einstellungen wie Follow-me-home oder Start-Stopp stehen nur in Renaults eigener Datenbank. " +
            "Auf Verdacht schreibe ich nichts ins Steuergerät, weil ein falsches Byte Funktionen lahmlegen kann.",
            style = MaterialTheme.typography.bodySmall)
        Text("So finden wir sie selbst: Im Tab „Scanner“ die UCH scannen, die Einstellung im Auto umstellen, erneut scannen und vergleichen. " +
            "Das geänderte Byte ist dann der Schalter. Mit einer eigenen DDT-Datei erscheinen die Codierungen hier mit Sicherung und Wiederherstellung.",
            style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { openMore("ddt") }) { Text("Eigene DDT-Datei laden") }
    }
}

@Composable
private fun EcuDtcCard(ecu: RenaultEcu, d: EcuDtc, profile: de.moeller.obd.vehicle.VehicleProfile?) {
    val ctx = LocalContext.current
    val info = App.instance.dtcDb.lookup(d.code)
    val color = severityColor(info.severity)
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(d.display, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.width(8.dp))
            Badge(if (d.active) "aktiv" else "gespeichert", if (d.active) WarnOrange else MaterialTheme.colorScheme.primary)
        }
        Text(info.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
        d.ftb?.let { Text("Fehlerart: ${FailureTypes.describe(it)}", style = MaterialTheme.typography.bodyMedium) }
        Text("Status: ${d.statusText}", style = MaterialTheme.typography.bodySmall)
        if (info.generic) Text(
            "Renault-spezifischer Code: Die genaue Bedeutung steht in der Renault-Dokumentation. „Claude fragen“ liefert eine Einschätzung.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        ) else {
            Text("Mögliche Ursachen", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            for (c in info.causes.take(5)) Text("• $c", style = MaterialTheme.typography.bodySmall)
        }
        Text("Dringlichkeit: ${info.severity.label} – ${info.severity.advice}", style = MaterialTheme.typography.bodySmall, color = color,
            modifier = Modifier.padding(top = 4.dp))
        de.moeller.obd.renault.RenaultHints.forCode(d.code)?.let {
            Text("Typisch beim Trafic: $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
        Text("Rohdaten: ${d.raw}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilledTonalButton(onClick = {
            val q = buildString {
                append("Mein Fahrzeug: ").append(profile?.describe() ?: "Renault Trafic III")
                if (!profile?.vin.isNullOrBlank()) append(", FIN ").append(profile!!.vin)
                append(". Im Steuergerät ").append(ecu.name).append(" (").append(ecu.shortName).append(") ist der Fehler ")
                append(d.display).append(" gespeichert")
                d.ftb?.let { append(", Fehlerart ").append("%02X".format(it)).append(" = ").append(FailureTypes.describe(it)) }
                append(", Status: ").append(d.statusText).append(". ")
                append("Was bedeutet das bei meinem Renault genau, was sind die wahrscheinlichsten Ursachen, wie dringend ist es und was kann ich selbst prüfen?")
            }
            openClaude(ctx, q)
        }, modifier = Modifier.padding(top = 8.dp)) {
            Icon(Icons.Filled.QuestionAnswer, null); Spacer(Modifier.width(8.dp)); Text("Claude fragen")
        }
    }
}

fun addToDashboard(key: String, style: WidgetStyle) {
    val app = App.instance
    val p = app.profiles.active ?: return
    val list = app.dashboards.get(p.id).toMutableList()
    if (list.isEmpty()) return
    val d = list[0]
    val bottom = d.widgets.maxOfOrNull { it.y + it.h } ?: 0
    list[0] = d.copy(widgets = d.widgets + DashWidget(source = key, style = style, x = 0, y = bottom))
    app.dashboards.set(p.id, list)
    app.session.message.value = "Zur Live-Ansicht „${d.name}“ hinzugefügt."
}

@Composable
private fun DdtReadList(ecu: DdtEcu, connected: Boolean) {
    val session = App.instance.session
    val results by session.ddtResults.collectAsState()
    var filter by rememberSaveable { mutableStateOf("") }
    val expert = isExpert()
    val quick = listOf("DPF", "Raildruck", "AGR", "Ladedruck", "Batterie", "Öl", "Temperatur", "Reifen", "Kilometer", "Tür", "Airbag")
        .filter { q -> ecu.readRequests.any { r -> r.received.any { it.name.contains(q, true) } } }
    val reqs = ecu.readRequests.filter { filter.isBlank() || it.name.contains(filter, true) || it.received.any { i -> i.name.contains(filter, true) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedTextField(filter, { filter = it }, label = { Text("Wert suchen") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            if (quick.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (q in quick) FilterChip(filter == q, { filter = if (filter == q) "" else q }, label = { Text(q) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${reqs.size} Einträge. Tippe auf „Lesen“, um den aktuellen Wert zu holen. Mit + legst du ihn auf die Live-Ansicht.",
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                if (reqs.size in 1..40) TextButton(onClick = { reqs.forEach { session.readDdt(ecu.id, it) } }, enabled = connected) { Text("Alle lesen") }
            }
        }
        items(reqs) { req ->
            val r = results["${ecu.id}/${req.name}"]
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(req.name.replace(" (ungeprüft)", ""), fontWeight = FontWeight.SemiBold)
                        if (req.name.endsWith("(ungeprüft)")) Text("bei deinem Modell noch ungeprüft", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (expert) Text("${req.sent} · ${req.received.size} Werte", style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = { session.readDdt(ecu.id, req) }, enabled = connected) { Text("Lesen") }
                }
                r?.error?.let { Text(if (expert) it else "Dieser Wert wird von deinem Auto nicht geliefert.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                r?.values?.forEach { (name, value) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = {
                            val d = ecu.data[name]
                            addToDashboard(LiveSources.ddtKey(ecu.id, req.name, name),
                                if (d?.scaled == true) WidgetStyle.GAUGE else WidgetStyle.NUMBER)
                        }) { Icon(Icons.Filled.Add, "Zur Live-Ansicht") }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodingList(ecu: DdtEcu, connected: Boolean) {
    var filter by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Pair<DdtRequest, String>?>(null) }
    val params = ecu.writeRequests.flatMap { r -> r.sendItems.map { r to it.name } }
        .filter { filter.isBlank() || it.second.contains(filter, true) || it.first.name.contains(filter, true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            SectionCard {
                Text(
                    "Vor jeder Änderung liest die App den Originalwert und speichert ihn im Verlauf. " +
                        "Von dort lässt sich jede Änderung per Auswahl zurücksetzen. Motor aus, Zündung an, " +
                        "Batterie geladen. Änderungen an der Beleuchtung können die Betriebserlaubnis berühren.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        item {
            OutlinedTextField(filter, { filter = it }, label = { Text("Parameter suchen (${params.size})") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        items(params) { (req, name) ->
            Column(Modifier.fillMaxWidth().clickable(enabled = connected) { editing = req to name }.padding(vertical = 8.dp)) {
                Text(name, fontWeight = FontWeight.SemiBold)
                Text(req.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
        }
    }
    editing?.let { (req, name) -> CodingDialog(ecu, req, name) { editing = null } }
}

@Composable
private fun CodingDialog(ecu: DdtEcu, req: DdtRequest, name: String, onDismiss: () -> Unit) {
    val session = App.instance.session
    val scope = rememberCoroutineScope()
    val data = ecu.data[name]
    var current by remember { mutableStateOf<String?>(null) }
    var newValue by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }

    LaunchedEffect(name) {
        working = true
        val r = session.readCodingValue(ecu.id, req, name)
        current = r.getOrNull()
        if (current != null) newValue = current!!
        status = r.exceptionOrNull()?.let { "Aktueller Wert nicht lesbar: ${it.message}" }
        working = false
    }

    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (data?.description?.isNotBlank() == true) Text(data.description, style = MaterialTheme.typography.bodySmall)
                Text("Aktuell: ${current ?: if (working) "wird gelesen …" else "unbekannt"}", fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 6.dp))
                if (data != null && data.lists.isNotEmpty()) {
                    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                        for ((_, text) in data.lists.toSortedMap()) {
                            Row(Modifier.fillMaxWidth().selectable(newValue == text) { newValue = text }, verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(newValue == text, { newValue = text })
                                Text(text)
                            }
                        }
                    }
                } else if (data != null) {
                    OutlinedTextField(newValue, { newValue = it },
                        label = { Text(if (data.scaled) "Neuer Wert ${data.unit}" else "Neuer Wert (hex)") }, singleLine = true)
                }
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
                if (working) CircularProgressIndicator(Modifier.padding(top = 8.dp).size(24.dp), strokeWidth = 3.dp)
            }
        },
        confirmButton = {
            TextButton(onClick = { confirm = true }, enabled = !working && newValue.isNotBlank() && newValue != current && data != null) {
                Text("Schreiben")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !working) { Text("Schließen") } }
    )

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Wirklich schreiben?") },
        text = { Text("$name: ${current ?: "?"} → $newValue\n\nDer Originalwert wird vorher automatisch gesichert und kann im Verlauf wiederhergestellt werden.") },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                working = true
                scope.launch {
                    val r = session.writeCoding(ecu.id, req, name, newValue)
                    status = r.getOrElse { "Fehler: ${it.message}" }
                    if (r.isSuccess) current = session.readCodingValue(ecu.id, req, name).getOrNull() ?: current
                    working = false
                }
            }) { Text("Ja, schreiben") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Abbrechen") } }
    )
}
