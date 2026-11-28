package de.moeller.obd.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import de.moeller.obd.session.ConnState

@Composable
fun StatusScreen() {
    val app = App.instance
    val session = app.session
    val state by session.state.collectAsState()
    val readiness by session.readiness.collectAsState()
    val vin by session.vin.collectAsState()
    val supported by session.supported.collectAsState()
    val connected = state is ConnState.Connected

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!connected) Text("Zuerst unter „Verbindung“ mit dem Adapter verbinden.")

        SectionCard("Fahrgestellnummer (FIN/VIN)") {
            val v = vin
            if (v == null) {
                Text(
                    if (connected) "Nicht ausgelesen. Manche Fahrzeuge (vor allem ältere) liefern die FIN nicht über OBD."
                    else "–",
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Text(v.vin, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                InfoRow("Hersteller", v.manufacturer)
                InfoRow("Herkunft", v.country)
            }
            if (connected) OutlinedButton(onClick = { session.readVin() }, modifier = Modifier.padding(top = 8.dp)) { Text("FIN erneut lesen") }
        }

        SectionCard("Bereit für die AU? (Abgastests)") {
            val r = readiness
            if (r == null) {
                Text(if (connected) "Wird gelesen …" else "–")
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (r.milOn) Icons.Filled.Warning else Icons.Filled.CheckCircle, null,
                        tint = if (r.milOn) WarnOrange else OkGreen
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (r.milOn) "Motorkontrollleuchte AN (${r.dtcCount} bestätigte Fehler)"
                        else "Motorkontrollleuchte aus (${r.dtcCount} bestätigte Fehler)",
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    "Motorart laut Steuergerät: ${if (r.diesel) "Diesel (Selbstzünder)" else "Benziner (Fremdzünder)"}",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                )
                for (m in r.monitors) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (m.complete) Icons.Filled.CheckCircle else Icons.Filled.Schedule, null,
                            tint = if (m.complete) OkGreen else WarnOrange
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(m.name, Modifier.weight(1f))
                        Text(if (m.complete) "abgeschlossen" else "nicht abgeschlossen",
                            color = if (m.complete) OkGreen else WarnOrange, style = MaterialTheme.typography.bodySmall)
                    }
                }
                val open = r.monitors.count { !it.complete }
                Text(
                    if (open == 0) "Alle Tests abgeschlossen – bereit für die Abgasuntersuchung (AU)."
                    else "$open Test(s) offen. Nach dem Löschen von Fehlern oder Abklemmen der Batterie einige Tage normal fahren " +
                        "(Stadt, Landstraße, Autobahn), bis alle Tests abgeschlossen sind.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)
                )
                OutlinedButton(onClick = { session.readReadiness() }, modifier = Modifier.padding(top = 8.dp)) { Text("Aktualisieren") }
            }
        }

        if (connected && isExpert()) SectionCard("Unterstützte Standard-PIDs") {
            Text(
                supported.sorted().joinToString(" ") { "%02X".format(it) }.ifEmpty { "keine Angabe" },
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
