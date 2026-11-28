package de.moeller.obd.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.net.Uri
import de.moeller.obd.App
import de.moeller.obd.ddt.DdtZipEntry
import de.moeller.obd.renault.RenaultEcus
import kotlinx.coroutines.launch

@Composable
fun DdtScreen() {
    val app = App.instance
    val repo = app.ddt
    val files by repo.files.collectAsState()
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf<String?>(null) }
    var zipUri by remember { mutableStateOf<Uri?>(null) }
    var zipEntries by remember { mutableStateOf<List<DdtZipEntry>?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var link by remember { mutableStateOf(repo.lastUrl) }

    fun downloadAndImport(url: String) {
        if (url.isBlank()) { info = "Bitte zuerst einen Link einfügen."; return }
        working = "Lade herunter …"; info = null
        scope.launch {
            runCatching {
                val file = repo.download(url) { done, total ->
                    working = if (total > 0) "Lade herunter … ${done * 100 / total} % (${done / 1048576} MB)" else "Lade herunter … ${done / 1048576} MB"
                }
                repo.lastUrl = url.trim()
                val uri = Uri.fromFile(file)
                if (file.name.endsWith(".zip")) {
                    working = "Datenbank wird gelesen …"
                    val all = repo.readZipIndex(uri)
                    val chosen = repo.traficSelection(all, RenaultEcus.trafic3.map { it.code }.toSet())
                    if (chosen.isEmpty()) throw IllegalStateException("Keine Trafic-III-Steuergeräte (X82) in der Datenbank gefunden.")
                    val n = repo.importFromZip(uri, chosen) { k -> working = "Importiere Trafic-Steuergeräte: $k / ${chosen.size}" }
                    file.delete()
                    "$n Trafic-Steuergeräte-Dateien automatisch importiert."
                } else {
                    val f = repo.importSingle(uri); file.delete()
                    "${f.ecuName} importiert."
                }
            }.onSuccess { info = it }.onFailure { info = "Fehler: ${it.message}" }
            working = null
        }
    }

    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        zipUri = uri
        working = "ecu.zip wird gelesen …"
        scope.launch {
            runCatching { repo.readZipIndex(uri) }
                .onSuccess { zipEntries = it; info = null }
                .onFailure { info = "Fehler: ${it.message}" }
            working = null
        }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        working = "Dateien werden importiert …"
        scope.launch {
            var ok = 0; val errors = mutableListOf<String>()
            for (u in uris) runCatching { repo.importSingle(u) }.onSuccess { ok++ }.onFailure { errors += "${repo.displayName(u)}: ${it.message}" }
            info = "$ok Datei(en) importiert." + if (errors.isNotEmpty()) "\n" + errors.joinToString("\n") else ""
            working = null
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard("Eigene Renault-Datenbank (optional)") {
                Text(
                    "Die Steuergeräte-Beschreibungen (Messwerte, Codierparameter) stammen aus der DDT-Datenbank von Renault. " +
                        "Sie ist urheberrechtlich geschützt und wird deshalb nicht mit der App ausgeliefert. " +
                        "Füge den Link zu deiner ecu.zip ein (direkter Download, Google Drive, Dropbox oder OneDrive). " +
                        "Die App lädt sie herunter und importiert die Trafic-III-Steuergeräte automatisch. Danach funktioniert alles offline.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(link, { link = it }, label = { Text("Link zur ecu.zip") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Button(onClick = { downloadAndImport(link) }, enabled = working == null, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text(if (files.isEmpty()) "Herunterladen und für Trafic importieren" else "Neu laden / aktualisieren")
                }
                Text("Oder vom Handy:", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { pickZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")) },
                        enabled = working == null) { Text("ecu.zip importieren") }
                    OutlinedButton(onClick = { pickFiles.launch(arrayOf("text/xml", "application/xml", "application/json", "*/*")) },
                        enabled = working == null) { Text("XML/JSON-Dateien") }
                }
                working?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text("  $it")
                    }
                }
                info?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
            }
        }
        item {
            SectionCard("Eingebaut: Trafic-Datensatz") {
                Text("Ohne eigene Datenbank nutzt die App einen eingebauten Datensatz mit über 500 Messwerten für Motor, ABS/ESP, Kombi, UCH, Klima, Airbag, Lenkung und USM, " +
                    "z. B. DPF-Rußbeladung, Raildruck, AGR, Batterie, Reifendruck und Kilometerstand. Quelle: OBDb (github.com/OBDb), Lizenz CC BY-SA 4.0, " +
                    "von mir übersetzt. Werte mit „(allg.)“ stammen aus der allgemeinen Renault-Sammlung und sind am Trafic noch ungeprüft. Mit dem DID-Scanner findest du heraus, was dein Auto wirklich liefert.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        item { Text("Datensätze: ${files.size}", fontWeight = FontWeight.SemiBold) }
        items(files, key = { it.id }) { f ->
            val ecu = RenaultEcus.byTx(f.sendId)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.ecuName, fontWeight = FontWeight.SemiBold)
                    Text("${ecu?.name ?: "Adresse ${f.address}"} · CAN ${f.sendId.ifBlank { "?" }} · ${f.reads} Messwert-Abfragen · ${f.writes} Codierungen",
                        style = MaterialTheme.typography.bodySmall)
                }
                if (!repo.isBuiltin(f.id)) IconButton(onClick = { repo.delete(f.id) }) { Icon(Icons.Filled.Delete, "Löschen") }
            }
            HorizontalDivider()
        }
    }

    val entries = zipEntries
    val uri = zipUri
    if (entries != null && uri != null) ZipSelectDialog(entries, onDismiss = { zipEntries = null }) { chosen ->
        zipEntries = null
        working = "Importiere ${chosen.size} Dateien …"
        scope.launch {
            runCatching { repo.importFromZip(uri, chosen) { n -> working = "Importiert: $n / ${chosen.size}" } }
                .onSuccess { info = "$it Steuergeräte-Dateien importiert." }
                .onFailure { info = "Fehler: ${it.message}" }
            working = null
        }
    }
}

@Composable
private fun ZipSelectDialog(entries: List<DdtZipEntry>, onDismiss: () -> Unit, onImport: (List<DdtZipEntry>) -> Unit) {
    val projects = remember(entries) {
        entries.flatMap { it.projects }.filter { it.startsWith("X82") }.distinct().sorted().ifEmpty { listOf("X82") }
    }
    var project by remember { mutableStateOf(projects.firstOrNull() ?: "X82") }
    var q by remember { mutableStateOf("") }
    val canCodes = RenaultEcus.trafic3.map { it.code }.toSet()
    val forProject = entries.filter { project in it.projects && !it.protocol.contains("KWP", true) }
    val shown = forProject.filter { q.isBlank() || it.ecuName.contains(q, true) || it.group.contains(q, true) }
    var selected by remember(project) { mutableStateOf(forProject.filter { it.address in canCodes }.map { it.href }.toSet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Steuergeräte auswählen") },
        text = {
            Column {
                Text("${entries.size} Dateien in der Datenbank. Für den Trafic III vorgewählt: ${selected.size}.", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (p in projects) FilterChip(project == p, { project = p }, label = { Text(p) })
                }
                Text("X82 = Trafic III, PH2 = ab Facelift 2019", style = MaterialTheme.typography.labelSmall)
                OutlinedTextField(q, { q = it }, label = { Text("Filter") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row {
                    TextButton(onClick = { selected = selected + shown.map { it.href } }) { Text("Alle sichtbaren") }
                    TextButton(onClick = { selected = emptySet() }) { Text("Keine") }
                }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(shown, key = { it.href }) { e ->
                        Row(Modifier.fillMaxWidth().clickable { selected = if (e.href in selected) selected - e.href else selected + e.href },
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(e.href in selected, { selected = if (it) selected + e.href else selected - e.href })
                            Column {
                                Text(e.ecuName, style = MaterialTheme.typography.bodyMedium)
                                Text("${e.group} · Adresse ${e.address}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onImport(entries.filter { it.href in selected }) }, enabled = selected.isNotEmpty()) {
                Text("${selected.size} importieren")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
