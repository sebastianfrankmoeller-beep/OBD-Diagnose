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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import de.moeller.obd.dashboard.parseDashboards
import de.moeller.obd.history.HistoryEntry
import de.moeller.obd.history.HistoryType
import de.moeller.obd.settings.ThemeSettings
import de.moeller.obd.vehicle.VehicleProfile
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HistFilter(val label: String, val types: Set<HistoryType>) {
    ALL("Alles", HistoryType.values().toSet()),
    ERRORS("Fehler", setOf(HistoryType.DTC_SCAN)),
    CLEARED("Gelöscht", setOf(HistoryType.DTC_CLEAR)),
    CHANGES("Änderungen", setOf(HistoryType.CODING, HistoryType.SETTINGS, HistoryType.DASHBOARD, HistoryType.PROFILE))
}

/** Stellt einen Eintrag auf den Originalzustand zurück. Codierungen brauchen eine Verbindung. */
suspend fun restoreEntry(e: HistoryEntry): Result<String> {
    val app = App.instance
    val o = e.restore ?: return Result.failure(IllegalStateException("Keine Sicherung"))
    return runCatching {
        when (e.type) {
            HistoryType.SETTINGS -> {
                app.settings.setTheme(ThemeSettings.fromJson(o.getJSONObject("theme")))
                app.history.markRestored(e.id); "Design zurückgesetzt"
            }
            HistoryType.DASHBOARD -> {
                app.dashboards.set(o.getString("profileId"), parseDashboards(o.getString("json")))
                app.history.markRestored(e.id); "Live-Ansicht zurückgesetzt"
            }
            HistoryType.PROFILE -> {
                app.profiles.save(VehicleProfile.fromJson(o.getJSONObject("profile")))
                app.history.markRestored(e.id); "Fahrzeug zurückgesetzt"
            }
            HistoryType.CODING -> app.session.restoreCoding(e).getOrThrow()
            else -> throw IllegalStateException("Nicht wiederherstellbar")
        }
    }
}

@Composable
fun HistoryScreen() {
    val app = App.instance
    val entries by app.history.entries.collectAsState()
    val activeId by app.profiles.activeId.collectAsState()
    val profiles by app.profiles.profiles.collectAsState()
    var filter by remember { mutableStateOf(HistFilter.ALL) }
    var onlyActive by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmRestore by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val fmt = remember { SimpleDateFormat("EE dd.MM.yyyy, HH:mm", Locale.GERMANY) }

    val shown = entries.filter { it.type in filter.types && (!onlyActive || it.profileId == null || it.profileId == activeId) }
    val restorable = selected.mapNotNull { id -> entries.firstOrNull { it.id == id } }.filter { it.type.restorable && !it.restored && it.restore != null }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Alle Auslesungen, Löschungen und Änderungen – dauerhaft gespeichert und auch ohne Auto einsehbar.",
                style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (f in HistFilter.values()) FilterChip(filter == f, { filter = f }, label = { Text(f.label) })
                FilterChip(onlyActive, { onlyActive = !onlyActive }, label = {
                    Text(if (onlyActive) "Nur ${profiles.firstOrNull { it.id == activeId }?.name ?: "aktuelles Fahrzeug"}" else "Alle Fahrzeuge")
                })
            }
            if (selected.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Button(onClick = { confirmRestore = true }, enabled = restorable.isNotEmpty()) {
                    Icon(Icons.AutoMirrored.Filled.Undo, null); Spacer(Modifier.width(6.dp)); Text("Auf Original (${restorable.size})")
                }
                TextButton(onClick = { confirmDelete = true }) { Text("Löschen") }
                TextButton(onClick = { selected = emptySet() }) { Text("Abwählen") }
            }
            result?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
            if (shown.isEmpty()) Text("Noch keine Einträge.", modifier = Modifier.padding(top = 12.dp))
        }
        items(shown, key = { it.id }) { e ->
            val isSel = e.id in selected
            SectionCard(modifier = Modifier.clickable { selected = if (isSel) selected - e.id else selected + e.id }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(isSel, { selected = if (it) selected + e.id else selected - e.id })
                    Column(Modifier.weight(1f)) {
                        Text(fmt.format(Date(e.time)), style = MaterialTheme.typography.labelSmall)
                        Text(e.title, fontWeight = FontWeight.SemiBold)
                    }
                    Badge(e.type.label, when (e.type) {
                        HistoryType.DTC_CLEAR -> WarnOrange
                        HistoryType.DTC_SCAN -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.tertiary
                    })
                }
                for (l in e.lines.take(30)) Text(l, style = MaterialTheme.typography.bodySmall, fontFamily = if (l.startsWith("Original")) FontFamily.Monospace else null)
                if (e.lines.size > 30) Text("… und ${e.lines.size - 30} weitere", style = MaterialTheme.typography.bodySmall)
                if (e.restored) Text("Auf Original zurückgesetzt am ${e.restoredAt?.let { fmt.format(Date(it)) } ?: "?"}",
                    color = OkGreen, style = MaterialTheme.typography.bodySmall)
                else if (e.type.restorable && e.restore != null) Text("Kann auf den Originalzustand zurückgesetzt werden" +
                    if (e.type == HistoryType.CODING) " (Verbindung zum Auto nötig)" else "",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (confirmRestore) AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text("${restorable.size} Änderung(en) zurücksetzen?") },
        text = { Text(restorable.joinToString("\n") { "• " + it.title } + "\n\nDie Änderungen werden von der neuesten zur ältesten zurückgenommen.") },
        confirmButton = {
            TextButton(onClick = {
                confirmRestore = false
                val list = restorable.sortedByDescending { it.time }
                scope.launch {
                    val msgs = list.map { e -> e.title + ": " + restoreEntry(e).fold({ it }, { "Fehler – ${it.message}" }) }
                    result = msgs.joinToString("\n")
                    selected = emptySet()
                }
            }) { Text("Zurücksetzen") }
        },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Abbrechen") } }
    )

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("${selected.size} Einträge aus der Historie löschen?") },
        text = { Text("Gelöschte Einträge und ihre Sicherungen sind danach weg. Das Fahrzeug selbst wird nicht verändert.") },
        confirmButton = { TextButton(onClick = { app.history.delete(selected); selected = emptySet(); confirmDelete = false }) { Text("Löschen") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } }
    )
}
