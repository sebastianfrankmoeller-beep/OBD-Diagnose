package de.moeller.obd.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import de.moeller.obd.renault.RenaultEcus
import de.moeller.obd.scan.DidScan
import de.moeller.obd.scan.ScanRange
import de.moeller.obd.session.ConnState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Was der Nutzer herausfinden möchte. */
private data class FinderTopic(val title: String, val ecuCode: String, val howTo: String)

private val topics = listOf(
    FinderTopic("Follow-me-home (Licht bleibt nach dem Aussteigen an)", "26",
        "Stell die Funktion im Menü von Tacho oder Radio um. Gibt es dort keinen Punkt dafür, lässt sie sich so nicht herausfinden."),
    FinderTopic("Automatisch verriegeln beim Losfahren", "26",
        "Bei vielen Renault: Zündung an, die Taste für die Zentralverriegelung am Armaturenbrett etwa 5 Sekunden gedrückt halten, bis es klickt."),
    FinderTopic("Anzeige im Tacho (z. B. Einheit oder Sprache)", "51",
        "Stell im Menü des Tachos eine Anzeige um, zum Beispiel die Verbrauchseinheit."),
    FinderTopic("Andere Einstellung", "", "Stell die Einstellung im Auto um, so wie du es sonst auch machst.")
)

/** Steuergeräte, die im Assistenten wählbar sind, mit verständlichen Namen. */
private val finderEcus = listOf(
    "26" to "Bordnetz (Licht, Türen, Blinker, Wischer)",
    "51" to "Tacho / Kombiinstrument",
    "7A" to "Motor",
    "29" to "Klimaanlage",
    "13" to "Radio"
)

/** Wo gesucht wird, je Steuergerät. */
private fun rangesFor(code: String): List<ScanRange> = when (code) {
    "7A" -> listOf(ScanRange("Blöcke", "21", 0x00, 0xFF), ScanRange("2000–22FF", "22", 0x2000, 0x22FF))
    "26" -> listOf(ScanRange("Blöcke", "21", 0x00, 0xFF), ScanRange("0100–04FF", "22", 0x0100, 0x04FF),
        ScanRange("4000–41FF", "22", 0x4000, 0x41FF), ScanRange("6000–61FF", "22", 0x6000, 0x61FF))
    else -> listOf(ScanRange("Blöcke", "21", 0x00, 0xFF), ScanRange("0100–03FF", "22", 0x0100, 0x03FF),
        ScanRange("4000–40FF", "22", 0x4000, 0x40FF))
}

/** Zustand des Assistenten, überlebt Bildschirmwechsel. */
private object Finder {
    var step by mutableIntStateOf(0)          // 0 Auswahl, 1 Vorbereitung, 2 Messung 1, 3 Umstellen, 4 Messung 2, 5 Ergebnis
    var topic by mutableStateOf<FinderTopic?>(null)
    var ecuCode by mutableStateOf("26")
    var custom by mutableStateOf("")
    var before by mutableStateOf("")
    var after by mutableStateOf("")
    var progress by mutableFloatStateOf(0f)
    var error by mutableStateOf<String?>(null)
    var scan1: Map<String, String> = emptyMap()
    var scan2: Map<String, String> = emptyMap()
    var live: Set<String> = emptySet()
    var changes by mutableStateOf<List<Triple<String, String?, String?>>>(emptyList())
    var job: Job? = null

    val ecu: RenaultEcu? get() = RenaultEcus.trafic3.firstOrNull { it.code == ecuCode }
    val name: String get() = if (topic?.ecuCode?.isEmpty() == true) custom.ifBlank { "Einstellung" } else topic?.title ?: ""

    fun reset() { job?.cancel(); step = 0; topic = null; before = ""; after = ""; error = null; progress = 0f; changes = emptyList() }
}

@Composable
fun SettingFinder() {
    val app = App.instance
    val state by app.session.state.collectAsState()
    val connected = state is ConnState.Connected
    val ctx = LocalContext.current
    val f = Finder

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (f.step > 0) Text("Schritt ${minOf(f.step, 5)} von 5", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary)
        when (f.step) {
            0 -> {
                SectionCard("Was möchtest du herausfinden?") {
                    Text("Der Assistent findet heraus, wo dein Trafic eine Einstellung speichert. Dafür misst er zweimal: " +
                        "einmal vorher und einmal, nachdem du die Einstellung im Auto umgestellt hast. Die App ändert dabei nichts am Auto.",
                        style = MaterialTheme.typography.bodySmall)
                }
                for (t in topics) Row(Modifier.fillMaxWidth().clickable { f.topic = t; if (t.ecuCode.isNotEmpty()) f.ecuCode = t.ecuCode },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(f.topic == t, { f.topic = t; if (t.ecuCode.isNotEmpty()) f.ecuCode = t.ecuCode })
                    Text(t.title)
                }
                if (f.topic?.ecuCode?.isEmpty() == true) {
                    OutlinedTextField(f.custom, { f.custom = it }, label = { Text("Welche Einstellung?") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Text("Wo gehört sie hin?", fontWeight = FontWeight.SemiBold)
                    for ((code, label) in finderEcus) Row(Modifier.fillMaxWidth().clickable { f.ecuCode = code },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(f.ecuCode == code, { f.ecuCode = code }); Text(label)
                    }
                }
                Button(onClick = { f.step = 1 }, enabled = f.topic != null && (f.topic?.ecuCode?.isNotEmpty() == true || f.custom.isNotBlank()),
                    modifier = Modifier.fillMaxWidth()) { Text("Weiter") }
            }
            1 -> {
                SectionCard("Vorbereitung") {
                    Text("1. Adapter einstecken und unter „Verbindung“ verbinden.\n2. Zündung an, Motor aus.\n3. Schreib kurz auf, wie „${f.name}“ gerade eingestellt ist.",
                        style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedTextField(f.before, { f.before = it }, label = { Text("Jetzt eingestellt (z. B. „aus“)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                if (!connected) Text("Noch nicht mit dem Auto verbunden.", color = MaterialTheme.colorScheme.error)
                Button(onClick = { startScan(1) }, enabled = connected, modifier = Modifier.fillMaxWidth()) { Text("Erste Messung starten") }
                TextButton(onClick = { f.step = 0 }) { Text("Zurück") }
            }
            2, 4 -> {
                SectionCard(if (f.step == 2) "Erste Messung läuft" else "Zweite Messung läuft") {
                    Text("Bitte nichts am Auto verändern und die App offen lassen. Das dauert ein paar Minuten.",
                        style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(progress = { f.progress }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
                    Text("${(f.progress * 100).toInt()} %", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                }
                f.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { startScan(if (f.step == 2) 1 else 2) }, enabled = connected) { Text("Nochmal versuchen") }
                }
                TextButton(onClick = { f.reset() }) { Text("Abbrechen") }
            }
            3 -> {
                SectionCard("Jetzt umstellen") {
                    Icon(Icons.Filled.CheckCircle, null, tint = OkGreen)
                    Text("Erste Messung fertig. Stell jetzt „${f.name}“ im Auto um.", fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp))
                    Text(f.topic?.howTo ?: "", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                    Text("Zündung dabei anlassen. Danach kurz warten, bis das Auto die Änderung übernommen hat.",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
                OutlinedTextField(f.after, { f.after = it }, label = { Text("Jetzt eingestellt (z. B. „an“)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Button(onClick = { startScan(2) }, enabled = connected, modifier = Modifier.fillMaxWidth()) { Text("Zweite Messung starten") }
                TextButton(onClick = { f.reset() }) { Text("Abbrechen") }
            }
            else -> Result(ctx)
        }
    }
}

private fun startScan(nr: Int) {
    val f = Finder
    val app = App.instance
    val ecu = f.ecu ?: return
    val cmds = rangesFor(ecu.code).flatMap { it.commands() }
    f.error = null; f.progress = 0f; f.step = if (nr == 1) 2 else 4
    f.job = app.session.scope.launch {
        try {
            if (nr == 1) {
                val a = app.session.readDidList(ecu, cmds) { d, t -> f.progress = d.toFloat() / t * 0.85f }
                // Kontrollmessung: Werte, die sich von selbst ändern (z. B. Spannungen), aussortieren
                val b = app.session.readDidList(ecu, a.keys.toList()) { d, t -> f.progress = 0.85f + d.toFloat() / t * 0.15f }
                f.scan1 = a
                f.live = a.keys.filter { a[it] != b[it] }.toSet()
                f.step = 3
            } else {
                val a = app.session.readDidList(ecu, cmds) { d, t -> f.progress = d.toFloat() / t * 0.9f }
                val changed = (f.scan1.keys + a.keys).filter { f.scan1[it] != a[it] && it !in f.live }
                val again = if (changed.isEmpty()) emptyMap() else app.session.readDidList(ecu, changed) { d, t -> f.progress = 0.9f + d.toFloat() / t * 0.1f }
                f.scan2 = a
                f.changes = changed.filter { a[it] == again[it] }.sorted().map { Triple(it, f.scan1[it], a[it]) }
                val now = System.currentTimeMillis()
                val note = "${f.name}: vorher „${f.before}“, nachher „${f.after}“"
                app.didScans.add(DidScan(now - 1, now - 1, app.profiles.active?.id, ecu.tx, ecu.name, "Assistent: vorher", f.scan1, note))
                app.didScans.add(DidScan(now, now, app.profiles.active?.id, ecu.tx, ecu.name, "Assistent: nachher", a, note))
                f.step = 5
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            f.error = e.message ?: "Unbekannter Fehler"
        }
    }
}

private fun reportText(): String {
    val f = Finder
    val ecu = f.ecu
    return buildString {
        appendLine("Hallo Claude, ich habe mit dem Assistenten in meiner OBD-Diagnose-App eine Einstellung an meinem Renault Trafic III (2016) gemessen.")
        appendLine("Bitte baue daraus einen Schalter in die App (mit Sicherung und Zurücksetzen).")
        appendLine()
        appendLine("Einstellung: ${f.name}")
        appendLine("Vorher: ${f.before.ifBlank { "?" }} · Nachher: ${f.after.ifBlank { "?" }}")
        appendLine("Steuergerät: ${ecu?.name} (Sende-ID ${ecu?.tx}, Antwort-ID ${ecu?.rx})")
        appendLine("Geänderte Stellen: ${f.changes.size}")
        for ((k, a, b) in f.changes) {
            appendLine("$k")
            appendLine("  vorher:  ${a ?: "keine Antwort"}")
            appendLine("  nachher: ${b ?: "keine Antwort"}")
        }
        appendLine("Antworten gesamt: ${f.scan2.size}, sich selbst ändernde Werte aussortiert: ${f.live.size}")
    }
}

@Composable
private fun Result(ctx: android.content.Context) {
    val f = Finder
    var details by remember { mutableStateOf(false) }
    val n = f.changes.size
    SectionCard("Ergebnis") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (n in 1..3) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline, null,
                tint = if (n in 1..3) OkGreen else WarnOrange)
            Spacer(Modifier.width(8.dp))
            Text(when {
                n == 0 -> "Keine Änderung gefunden"
                n <= 3 -> "Treffer gefunden"
                else -> "Mehrere Änderungen gefunden"
            }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Text(when {
            n == 0 -> "Das Auto hat die Einstellung an keiner der geprüften Stellen gespeichert. Entweder liegt sie in einem anderen " +
                "Steuergerät, oder das Auto übernimmt sie erst nach „Zündung aus und wieder an“. Probier es gern nochmal und wähle " +
                "bei „Andere Einstellung“ einen anderen Bereich."
            n == 1 -> "Dein Trafic hat die Änderung an genau einer Stelle gespeichert. Das ist mit hoher Wahrscheinlichkeit der Schalter für „${f.name}“."
            n <= 3 -> "Dein Trafic hat die Änderung an $n Stellen gespeichert. Eine davon ist sehr wahrscheinlich der Schalter für „${f.name}“."
            else -> "Es haben sich $n Stellen geändert. Das sind zu viele, um sicher zu sein. Schick mir das Ergebnis trotzdem, ich werte es aus."
        }, style = MaterialTheme.typography.bodyMedium)
        if (n > 0) Text("Schick mir das Ergebnis, dann baue ich daraus einen Schalter in die App, mit Sicherung und Zurücksetzen.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        Text("Du kannst die Einstellung im Auto jetzt wieder zurückstellen.", style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 6.dp))
    }
    Button(onClick = {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Trafic: ${f.name}")
            putExtra(Intent.EXTRA_TEXT, reportText())
        }
        ctx.startActivity(Intent.createChooser(send, "Ergebnis teilen"))
    }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Share, null); Spacer(Modifier.width(8.dp)); Text("Ergebnis teilen (z. B. an Claude)")
    }
    OutlinedButton(onClick = { openClaude(ctx, reportText()) }, modifier = Modifier.fillMaxWidth()) { Text("Direkt in Claude öffnen") }
    TextButton(onClick = { details = !details }) { Text(if (details) "Technische Details ausblenden" else "Technische Details anzeigen") }
    if (details) SectionCard {
        Text(reportText(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    }
    OutlinedButton(onClick = { f.reset() }, modifier = Modifier.fillMaxWidth()) { Text("Neue Einstellung herausfinden") }
}
