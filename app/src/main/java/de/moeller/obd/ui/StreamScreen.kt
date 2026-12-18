package de.moeller.obd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StreamScreen() {
    val streamer = App.instance.streamer
    val saved by streamer.store.state.collectAsState()
    val status by streamer.status.collectAsState()
    val test by streamer.testResult.collectAsState()
    var repo by remember { mutableStateOf(saved.repo) }
    var token by remember { mutableStateOf(saved.token) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionCard("Fahrt an Claude übertragen") {
            Text(
                "Solange die Live-Daten laufen, werden alle Werte alle 2 Sekunden aufgezeichnet und alle ca. 15 Sekunden " +
                    "in ein privates GitHub-Repository hochgeladen. Dort kann Claude sie sofort auswerten. " +
                    "Eine Kopie jeder Fahrt bleibt zusätzlich auf dem Handy.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Übertragung aktiv", style = MaterialTheme.typography.titleSmall)
                    Text("Startet automatisch mit „Start“ in der Live-Ansicht", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(saved.enabled, { streamer.store.save(saved.copy(enabled = it, repo = repo, token = token)) })
            }
        }
        Spacer(Modifier.height(12.dp))
        SectionCard("Ziel") {
            OutlinedTextField(repo, { repo = it }, Modifier.fillMaxWidth(), label = { Text("Repository (Besitzer/Name)") }, singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), label = { Text("GitHub-Token") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation())
            Spacer(Modifier.height(4.dp))
            Text("Klassisches Token mit der Berechtigung „repo“. Gibt es das Repository noch nicht, legt die App es privat an.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                streamer.store.save(saved.copy(repo = repo, token = token))
                streamer.test()
            }, enabled = repo.isNotBlank() && token.isNotBlank()) { Text("Speichern und testen") }
            test?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall) }
        }
        Spacer(Modifier.height(12.dp))
        SectionCard("Status") {
            val time = SimpleDateFormat("HH:mm:ss", Locale.GERMANY)
            Text(if (status.active) "Fahrt läuft: ${status.driveId}" else "Keine Fahrt aktiv", style = MaterialTheme.typography.bodyMedium)
            Text("Hochgeladene Blöcke: ${status.uploaded}, wartend: ${status.pending}", style = MaterialTheme.typography.bodySmall)
            status.lastOk?.let { Text("Letzter Upload: ${time.format(Date(it))}", style = MaterialTheme.typography.bodySmall) }
            status.error?.let { Text("Fehler: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
