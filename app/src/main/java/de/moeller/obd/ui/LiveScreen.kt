package de.moeller.obd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import de.moeller.obd.obd.PidDef
import de.moeller.obd.obd.Pids
import de.moeller.obd.session.ConnState

@Composable
fun LiveScreen() {
    val app = App.instance
    val session = app.session
    val state by session.state.collectAsState()
    val live by session.live.collectAsState()
    val running by session.liveRunning.collectAsState()
    val supported by session.supported.collectAsState()
    val activeId by app.profiles.activeId.collectAsState()
    val profilesList by app.profiles.profiles.collectAsState()
    val profile = profilesList.firstOrNull { it.id == activeId } ?: profilesList.firstOrNull()
    val connected = state is ConnState.Connected

    val selection: List<String> = (profile?.livePids?.takeIf { it.isNotEmpty() } ?: Pids.defaultSelection)
        .filter { it == Pids.battery.key || supported.isEmpty() || (Pids.byKey(it)?.pid ?: -1) in supported }
    var chartKey by remember { mutableStateOf<String?>(null) }
    var showPicker by remember { mutableStateOf(false) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(span = { GridItemSpan(2) }) {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!running) {
                        Button(onClick = { session.startLive(selection) }, enabled = connected) {
                            Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Start")
                        }
                    } else {
                        Button(onClick = { session.stopLive() }) {
                            Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(6.dp)); Text("Stopp")
                        }
                    }
                    OutlinedButton(onClick = { showPicker = true }) {
                        Icon(Icons.Filled.Tune, null); Spacer(Modifier.width(6.dp)); Text("Werte wählen")
                    }
                }
                if (!connected) Text("Zuerst unter „Verbindung“ mit dem Adapter verbinden.", Modifier.padding(top = 8.dp))
                else if (supported.isNotEmpty()) Text(
                    "Dein Fahrzeug meldet ${supported.size} unterstützte Standard-Messwerte. Tippe auf eine Anzeige für das Diagramm.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)
                )
            }
        }

        val ck = chartKey
        val chartDef = ck?.let { Pids.byKey(it) }
        if (chartDef != null) {
            item(span = { GridItemSpan(2) }) {
                SectionCard(chartDef.name, Modifier.clickable { chartKey = null }) {
                    val sample = live[chartDef.key]
                    Text(
                        "${formatValue(sample?.value, chartDef.decimals)} ${chartDef.unit}",
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold
                    )
                    LineChart(sample?.history ?: emptyList(), Modifier.fillMaxWidth(), chartDef.decimals, chartDef.unit)
                    Text("Antippen zum Schließen", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        items(selection.mapNotNull { Pids.byKey(it) }, key = { it.key }) { def ->
            val sample = live[def.key]
            Gauge(
                def.name, sample?.value, def.unit, def.min, def.max, def.decimals,
                Modifier.clickable { chartKey = if (chartKey == def.key) null else def.key }
            )
        }
    }

    if (showPicker) {
        PidPicker(
            available = buildList {
                add(Pids.battery)
                addAll(Pids.standard.filter { supported.isEmpty() || it.pid in supported })
            },
            selected = profile?.livePids?.takeIf { it.isNotEmpty() } ?: Pids.defaultSelection,
            onDismiss = { showPicker = false },
            onSave = { keys ->
                showPicker = false
                app.profiles.updateActive { it.copy(livePids = keys) }
                if (running) session.startLive(keys)
            }
        )
    }
}

@Composable
private fun PidPicker(available: List<PidDef>, selected: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    var sel by remember { mutableStateOf(selected.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Messwerte wählen") },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                val groups = available.groupBy { it.group }
                for ((group, defs) in groups) {
                    item { Text(group, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp)) }
                    items(defs, key = { it.key }) { d ->
                        Row(
                            Modifier.fillMaxWidth().clickable { sel = if (d.key in sel) sel - d.key else sel + d.key },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(d.key in sel, onCheckedChange = { sel = if (it) sel + d.key else sel - d.key })
                            Text("${d.name} (${d.unit.ifEmpty { "–" }})")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                // Reihenfolge wie in der Liste beibehalten
                onSave(available.map { it.key }.filter { it in sel })
            }) { Text("Übernehmen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
