package de.moeller.obd.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.moeller.obd.App
import de.moeller.obd.dtc.DtcInfo
import de.moeller.obd.obd.Dtc
import de.moeller.obd.obd.DtcKind
import de.moeller.obd.session.ConnState
import de.moeller.obd.vehicle.VehicleProfile
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DtcScreen() {
    val app = App.instance
    val session = app.session
    val ctx = LocalContext.current
    val state by session.state.collectAsState()
    val dtcs by session.dtcs.collectAsState()
    val busy by session.dtcBusy.collectAsState()
    val activeId by app.profiles.activeId.collectAsState()
    val profilesList by app.profiles.profiles.collectAsState()
    val profile = profilesList.firstOrNull { it.id == activeId } ?: profilesList.firstOrNull()
    var confirmClear by remember { mutableStateOf(false) }
    val readiness by session.readiness.collectAsState()
    val connected = state is ConnState.Connected

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { session.readDtcs() }, enabled = connected && !busy) {
                    Icon(Icons.Filled.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Auslesen")
                }
                OutlinedButton(onClick = { confirmClear = true }, enabled = connected && !busy) {
                    Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(6.dp)); Text("Löschen")
                }
                if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
            }
            if (!connected) {
                Text("Zuerst unter „Verbindung“ mit dem Adapter verbinden.", Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }

        readiness?.let { r ->
            item {
                SectionCard {
                    val open = r.monitors.count { !it.complete }
                    Text(
                        (if (r.milOn) "Motorkontrollleuchte AN" else "Motorkontrollleuchte aus") +
                            " · Abgastests: " + (if (open == 0) "alle Tests abgeschlossen" else "$open Test(s) offen"),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        color = if (r.milOn) WarnOrange else MaterialTheme.colorScheme.onSurface
                    )
                    Text("Hier stehen nur die Fehler aus dem OBD-Standard (Abgas). Alle Renault-Steuergeräte (Airbag, ABS, UCH …) prüfst du unter „Steuergeräte“.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        val list = dtcs
        if (list != null) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (list.isEmpty()) "Keine Fehler gespeichert" else "${list.size} Fehlercode(s) gefunden",
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    if (list.isNotEmpty()) TextButton(onClick = { shareReport(ctx, list, profile) }) {
                        Icon(Icons.Filled.Share, null); Spacer(Modifier.width(4.dp)); Text("Teilen")
                    }
                }
                if (list.isEmpty()) Text(
                    "Im Motorsteuergerät (OBD-Standard) sind keine Fehler gespeichert. Herstellerspezifische Fehler aus " +
                        "Airbag, ABS oder Getriebe können trotzdem vorhanden sein.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            items(list, key = { it.code + it.kind.name }) { dtc ->
                DtcCard(dtc, app.dtcDb.lookup(dtc.code), profile)
            }
        }

        item {
            Text(
                "Gelöschte und frühere Fehler findest du jederzeit unter „Mehr“ → „Verlauf“, auch ohne Verbindung zum Auto.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Fehlerspeicher löschen?") },
            text = {
                Text(
                    "Löscht alle gespeicherten und ausstehenden Fehlercodes und setzt die Abgastests zurück (danach ein paar Tage normal fahren). " +
                        "Danach muss das Fahrzeug erst wieder einige Fahrzyklen fahren, bevor eine Abgasuntersuchung möglich ist. " +
                        "Die Ursache wird dadurch nicht behoben.\n\nMotor aus, Zündung an."
                )
            },
            confirmButton = { TextButton(onClick = { confirmClear = false; session.clearDtcs() }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Abbrechen") } }
        )
    }
}

@Composable
fun DtcCard(dtc: Dtc, info: DtcInfo, profile: VehicleProfile?) {
    val ctx = LocalContext.current
    val color = severityColor(info.severity)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dtc.code, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.width(10.dp))
                Badge(dtc.kind.label, MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Badge(info.severity.label, color)
            }
            Spacer(Modifier.height(6.dp))
            Text(info.title, style = MaterialTheme.typography.titleMedium)
            Text(info.system, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Text("Mögliche Ursachen", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            for (c in info.causes) Text("• $c", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(10.dp))
            Text("Dringlichkeit: ${info.severity.label}", style = MaterialTheme.typography.labelLarge, color = color, fontWeight = FontWeight.SemiBold)
            Text(info.severity.advice, style = MaterialTheme.typography.bodyMedium)
            if (dtc.kind == DtcKind.PENDING) Text(
                "Ausstehend heißt: Der Fehler wurde in diesem Fahrzyklus erkannt, aber noch nicht bestätigt.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)
            )
            if (dtc.kind == DtcKind.PERMANENT) Text(
                "Permanent heißt: Lässt sich nicht per Diagnose löschen, verschwindet erst nach Behebung und erfolgreichem Selbsttest.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)
            )
            de.moeller.obd.renault.RenaultHints.forCode(dtc.code)?.let { hint ->
                if (profile != null && de.moeller.obd.renault.RenaultEcus.isRenault(profile.make)) {
                    Spacer(Modifier.height(8.dp))
                    Text("Typisch beim Trafic", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(hint, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = { askClaude(ctx, dtc, info, profile) }) {
                Icon(Icons.Filled.QuestionAnswer, null); Spacer(Modifier.width(8.dp)); Text("Claude fragen")
            }
        }
    }
}

fun buildClaudeQuestion(dtc: Dtc, info: DtcInfo, profile: VehicleProfile?): String = buildString {
    append("Mein Fahrzeug: ")
    append(profile?.describe() ?: "unbekannt")
    if (!profile?.vin.isNullOrBlank()) append(", Fahrgestellnummer ").append(profile!!.vin)
    append(". Mein OBD-Diagnosegerät zeigt den Fehlercode ").append(dtc.code)
    append(" (").append(dtc.kind.label).append(")")
    if (!info.generic) append(", laut Datenbank: \"").append(info.title).append("\"")
    append(". Was bedeutet dieser Code genau bei meinem Fahrzeug, was sind die wahrscheinlichsten Ursachen, ")
    append("wie dringend ist es, kann ich weiterfahren, und was kann ich selbst prüfen, bevor ich in die Werkstatt fahre?")
}

fun askClaude(ctx: Context, dtc: Dtc, info: DtcInfo, profile: VehicleProfile?) =
    openClaude(ctx, buildClaudeQuestion(dtc, info, profile))

fun openClaude(ctx: Context, question: String) {
    val q = URLEncoder.encode(question, "UTF-8").replace("+", "%20")
    val uri = Uri.parse("https://claude.ai/new?q=$q")
    // Bevorzugt die Claude-App öffnen, sonst Browser
    val appIntent = Intent(Intent.ACTION_VIEW, uri).setPackage("com.anthropic.claude").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        ctx.startActivity(appIntent)
    } catch (_: Exception) {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun shareReport(ctx: Context, list: List<Dtc>, profile: VehicleProfile?) {
    val db = App.instance.dtcDb
    val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY)
    val text = buildString {
        append("OBD-Diagnose – Fehlerbericht vom ").append(fmt.format(Date())).append("\n")
        append("Fahrzeug: ").append(profile?.describe() ?: "unbekannt").append("\n")
        if (!profile?.vin.isNullOrBlank()) append("FIN: ").append(profile!!.vin).append("\n")
        append("\n")
        for (d in list) {
            val i = db.lookup(d.code)
            append(d.code).append(" (").append(d.kind.label).append(") – ").append(i.title)
            append(" – Dringlichkeit: ").append(i.severity.label).append("\n")
        }
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(Intent.createChooser(send, "Fehlerbericht teilen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
