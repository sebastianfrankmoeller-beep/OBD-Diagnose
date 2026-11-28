package de.moeller.obd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import de.moeller.obd.BuildConfig

private data class MoreItem(val id: String, val title: String, val subtitle: String, val icon: ImageVector)

private val items = listOf(
    MoreItem("vehicles", "Fahrzeuge", "Deine hinterlegten Fahrzeuge", Icons.Filled.DirectionsCar),
    MoreItem("history", "Historie", "Fehler, Löschungen, Änderungen – mit Zurücksetzen", Icons.Filled.History),
    MoreItem("status", "Fahrzeugstatus", "Readiness, Fahrgestellnummer, unterstützte Werte", Icons.Filled.FactCheck),
    MoreItem("design", "Design", "Farben, Hell/Dunkel, Schriftgröße, Ecken", Icons.Filled.Palette),
    MoreItem("ddt", "Renault-Daten", "Eingebauter Trafic-Datensatz, eigene DDT-Dateien", Icons.Filled.Storage),
    MoreItem("about", "Über", "Version und Hinweise", Icons.Filled.Info)
)

@Composable
fun MoreScreen(sub: String?, onSub: (String?) -> Unit) {
    if (sub == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            for (it in items) {
                Row(Modifier.fillMaxWidth().clickable { onSub(it.id) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(it.icon, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(it.title, style = MaterialTheme.typography.titleMedium)
                        Text(it.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider()
            }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onSub(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
            Text(items.firstOrNull { it.id == sub }?.title ?: "", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        when (sub) {
            "vehicles" -> VehiclesScreen()
            "history" -> HistoryScreen()
            "status" -> StatusScreen()
            "design" -> DesignScreen()
            "ddt" -> DdtScreen()
            else -> AboutScreen()
        }
    }
}

@Composable
private fun AboutScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionCard("OBD-Diagnose ${BuildConfig.VERSION_NAME}") {
            Text("Werbefreie Diagnose-App, spezialisiert auf Renault (Trafic III). ${App.instance.dtcDb.size} Fehlercodes in der deutschen Datenbank.",
                style = MaterialTheme.typography.bodySmall)
            Text("Steuergeräte-Adressen nach DDT4All (GPL-3). Eingebaute Trafic-Messwerte: OBDb (github.com/OBDb), Lizenz CC BY-SA 4.0, ins Deutsche übersetzt und umgewandelt; der umgewandelte Datensatz steht ebenfalls unter CC BY-SA 4.0. Die Renault-DDT-Datenbank wird nicht mitgeliefert.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            Text("Codierungen auf eigene Verantwortung. Vor jeder Änderung wird automatisch eine Sicherung angelegt. " +
                "Änderungen an der Beleuchtung können die Betriebserlaubnis berühren.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
