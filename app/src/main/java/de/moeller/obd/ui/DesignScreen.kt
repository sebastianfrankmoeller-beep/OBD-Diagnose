package de.moeller.obd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import de.moeller.obd.history.HistoryEntry
import de.moeller.obd.history.HistoryType
import de.moeller.obd.settings.AccentColor
import de.moeller.obd.settings.CornerStyle
import de.moeller.obd.settings.FontSize
import de.moeller.obd.settings.ThemeMode
import de.moeller.obd.settings.ThemeSettings
import org.json.JSONObject

@Composable
fun DesignScreen() {
    val store = App.instance.settings
    val t by store.theme.collectAsState()
    val original = remember { store.theme.value }

    // Beim Verlassen: Änderung mit Originalzustand in die Historie schreiben
    DisposableEffect(Unit) {
        onDispose {
            val now = store.theme.value
            if (now != original) App.instance.history.add(
                HistoryEntry(
                    profileId = null, type = HistoryType.SETTINGS, title = "Design geändert",
                    lines = listOf("Vorher: ${original.describe()}", "Nachher: ${now.describe()}"),
                    restore = JSONObject().put("theme", original.toJson())
                )
            )
        }
    }

    fun set(n: ThemeSettings) = store.setTheme(n)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard("Hell / Dunkel") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (m in ThemeMode.values()) FilterChip(t.mode == m, { set(t.copy(mode = m)) }, label = { Text(m.label) })
            }
        }
        SectionCard("Akzentfarbe") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (a in AccentColor.values()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { set(t.copy(accent = a)) }) {
                        val c = if (a == AccentColor.DYNAMIC) MaterialTheme.colorScheme.primary else Color(a.argb)
                        Box(Modifier.size(40.dp).background(c, CircleShape)
                            .border(if (t.accent == a) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape))
                        Text(a.label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Text("„Wie Hintergrundbild“ übernimmt die Farben deines Handys (Android 12+).", style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp))
        }
        SectionCard("Schriftgröße") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (f in FontSize.values()) FilterChip(t.fontSize == f, { set(t.copy(fontSize = f)) }, label = { Text(f.label) })
            }
        }
        SectionCard("Ecken") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (c in CornerStyle.values()) FilterChip(t.corners == c, { set(t.copy(corners = c)) }, label = { Text(c.label) })
            }
        }
        SectionCard("Weiteres") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Karten in Akzentfarbe tönen", Modifier.weight(1f))
                Switch(t.tintedCards, { set(t.copy(tintedCards = it)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Display während der Diagnose anlassen", Modifier.weight(1f))
                Switch(t.keepScreenOn, { set(t.copy(keepScreenOn = it)) })
            }
        }
        SectionCard("Vorschau") {
            Text("P0401", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Abgasrückführung – Durchfluss zu gering", style = MaterialTheme.typography.titleSmall)
            Badge("Mittel", severityColor(de.moeller.obd.dtc.Severity.MEDIUM))
        }
        TextButton(onClick = { set(ThemeSettings()) }, modifier = Modifier.fillMaxWidth()) { Text("Auf Standard zurücksetzen") }
        Text("Jede Design-Änderung landet beim Verlassen in der Historie und lässt sich dort zurücksetzen.",
            style = MaterialTheme.typography.bodySmall)
    }
}
