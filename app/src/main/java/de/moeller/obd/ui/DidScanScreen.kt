package de.moeller.obd.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import de.moeller.obd.renault.RenaultEcu
import de.moeller.obd.scan.DidScan
import de.moeller.obd.scan.ScanRange
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun asciiOf(hex: String): String {
    val b = hex.chunked(2).drop(3).mapNotNull { it.toIntOrNull(16) }
    val s = b.map { if (it in 0x20..0x7E) it.toChar() else '·' }.joinToString("")
    return if (b.count { it in 0x20..0x7E } >= 4 && b.count { it in 0x20..0x7E } * 2 >= b.size) s else ""
}

@Composable
fun DidScanner(ecu: RenaultEcu, connected: Boolean) {
    val app = App.instance
    val session = app.session
    val ctx = LocalContext.current
    val state by session.scanState.collectAsState()
    val allScans by app.didScans.scans.collectAsState()
    val ddtFiles by app.ddt.files.collectAsState()
    val scans = allScans.filter { it.tx.equals(ecu.tx, true) }
    var selected by remember { mutableStateOf(setOf(ScanRange.presets[0], ScanRange.presets[1])) }
    var customFrom by remember { mutableStateOf("") }
    var customTo by remember { mutableStateOf("") }
    var openScan by remember { mutableStateOf<Long?>(null) }
    var compareWith by remember { mutableStateOf<Long?>(null) }

    // Bekannte Kennungen aus eingebauten/importierten Datensätzen
    val known = remember(ddtFiles, ecu.tx) {
        ddtFiles.filter { it.sendId.equals(ecu.tx, true) }.flatMap { f ->
            app.ddt.load(f.id)?.readRequests?.map { it.sent.uppercase() to it.name } ?: emptyList()
        }.toMap()
    }
    val running = state.running && state.tx.equals(ecu.tx, true)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard("DID-Scanner") {
                Text("Fragt alle Kennungen im gewählten Bereich ab und speichert jede Antwort. So findest du heraus, welche Werte dein Trafic wirklich liefert. " +
                    "Tipp zum Finden von Einstellungen: scannen, Einstellung im Auto ändern (z. B. Follow-me-home im Menü), erneut scannen und beide Scans vergleichen. " +
                    "Der Scanner liest nur, er schreibt nichts.", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                    for (r in ScanRange.presets) FilterChip(r in selected, { selected = if (r in selected) selected - r else selected + r },
                        label = { Text(r.label) }, enabled = !running)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(customFrom, { customFrom = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(4) },
                        label = { Text("Von (hex)") }, singleLine = true, modifier = Modifier.weight(1f), enabled = !running)
                    OutlinedTextField(customTo, { customTo = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(4) },
                        label = { Text("Bis (hex)") }, singleLine = true, modifier = Modifier.weight(1f), enabled = !running)
                }
                val custom = run {
                    val a = customFrom.toIntOrNull(16); val b = customTo.toIntOrNull(16)
                    if (a != null && b != null && b >= a && customFrom.length == 4) ScanRange("Eigener Bereich $customFrom–$customTo", "22", a, b) else null
                }
                val ranges = selected.toList() + listOfNotNull(custom)
                val total = ranges.sumOf { it.count }
                Text("$total Kennungen, ca. ${(total * 0.08 / 60).let { if (it < 1) "unter 1" else "%.0f".format(it) }} Minuten. Zündung an, Motor aus reicht.",
                    style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    if (running) OutlinedButton(onClick = { session.cancelScan() }) { Text("Abbrechen") }
                    else Button(onClick = { session.scanDids(ecu, ranges, app.didScans) }, enabled = connected && ranges.isNotEmpty() && !state.running) {
                        Text("Scan starten")
                    }
                }
                if (running) {
                    LinearProgressIndicator(progress = { if (state.total > 0) state.done.toFloat() / state.total else 0f },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    Text("${state.done} / ${state.total} · ${state.current} · ${state.hits.size} Antworten", style = MaterialTheme.typography.labelSmall)
                } else if (state.tx.equals(ecu.tx, true) && state.total > 0) {
                    Text((state.error ?: "Fertig.") + " ${state.hits.size} Antworten gefunden.", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        if (running && state.hits.isNotEmpty()) {
            item { Text("Live gefunden", fontWeight = FontWeight.SemiBold) }
            items(state.hits.entries.toList().takeLast(30).reversed(), key = { "live" + it.key }) { (k, v) -> HitRow(k, v, known[k]) }
        }
        item { Text("Gespeicherte Scans (${scans.size})", fontWeight = FontWeight.SemiBold) }
        items(scans, key = { it.id }) { s ->
            val isOpen = openScan == s.id
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(s.time)), fontWeight = FontWeight.SemiBold)
                        Text("${s.hits.size} Antworten · ${s.range}", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "DID-Scan ${s.ecuName}")
                            putExtra(Intent.EXTRA_TEXT, app.didScans.exportText(s))
                        }
                        ctx.startActivity(Intent.createChooser(send, "Scan teilen"))
                    }) { Icon(Icons.Filled.Share, "Teilen") }
                    IconButton(onClick = { app.didScans.delete(s.id) }) { Icon(Icons.Filled.Delete, "Löschen") }
                }
                Row {
                    TextButton(onClick = { openScan = if (isOpen) null else s.id; compareWith = null }) { Text(if (isOpen) "Zuklappen" else "Anzeigen") }
                    val older = scans.filter { it.time < s.time }
                    if (older.isNotEmpty()) TextButton(onClick = { openScan = s.id; compareWith = older.first().id }) { Text("Mit vorherigem vergleichen") }
                }
                if (isOpen) {
                    val other = scans.firstOrNull { it.id == compareWith }
                    if (other != null) CompareView(other, s, known)
                    else {
                        val unknown = s.hits.keys.count { it !in known }
                        Text("${s.hits.size - unknown} bekannt, $unknown noch ohne Beschreibung", style = MaterialTheme.typography.labelSmall)
                        for ((k, v) in s.hits) HitRow(k, v, known[k])
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun HitRow(cmd: String, hex: String, knownName: String?) {
    Column(Modifier.padding(vertical = 3.dp)) {
        Row {
            Text(cmd, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
            Text("  " + (knownName ?: "neu, noch unbekannt"), style = MaterialTheme.typography.labelSmall,
                color = if (knownName == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1)
        }
        Text(hex.chunked(2).joinToString(" "), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        asciiOf(hex).takeIf { it.isNotBlank() }?.let { Text("Text: $it", style = MaterialTheme.typography.labelSmall) }
    }
}

@Composable
private fun CompareView(old: DidScan, new: DidScan, known: Map<String, String>) {
    val diff = App.instance.didScans.diff(old, new)
    val fmt = SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY)
    Text("Vergleich ${fmt.format(Date(old.time))} → ${fmt.format(Date(new.time))}: ${diff.size} Unterschiede",
        fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
    if (diff.isEmpty()) Text("Keine Unterschiede.", style = MaterialTheme.typography.bodySmall)
    for ((k, a, b) in diff) Column(Modifier.padding(vertical = 3.dp)) {
        Text("$k  ${known[k] ?: ""}", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
        Text("vorher:  " + (a?.chunked(2)?.joinToString(" ") ?: "keine Antwort"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        Text("nachher: " + (b?.chunked(2)?.joinToString(" ") ?: "keine Antwort"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        if (a != null && b != null && a.length == b.length) {
            val bytes = a.chunked(2).zip(b.chunked(2)).withIndex().filter { it.value.first != it.value.second }.map { it.index + 1 }
            Text("geänderte Bytes: ${bytes.joinToString()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}
