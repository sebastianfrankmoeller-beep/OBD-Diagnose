package de.moeller.obd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import de.moeller.obd.history.HistoryEntry
import de.moeller.obd.history.HistoryType
import de.moeller.obd.vehicle.FuelType
import de.moeller.obd.vehicle.VehicleProfile
import org.json.JSONObject

/** Zeigt nur die hinterlegten Fahrzeuge. Neue Fahrzeuge kommen bei einem Autowechsel dazu. */
@Composable
fun VehiclesScreen() {
    val app = App.instance
    val repo = app.profiles
    val profiles by repo.profiles.collectAsState()
    val activeId by repo.activeId.collectAsState()
    var editing by remember { mutableStateOf<VehicleProfile?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (p in profiles) {
            SectionCard(modifier = Modifier.clickable { repo.setActive(p.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (p.id == activeId) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked, null,
                        tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(p.describe(), style = MaterialTheme.typography.bodySmall)
                        if (p.vin.isNotBlank()) Text("FIN ${p.vin}", style = MaterialTheme.typography.bodySmall)
                        p.adapter?.let { Text("Adapter: ${it.name} (${it.type.label})", style = MaterialTheme.typography.bodySmall) }
                    }
                    IconButton(onClick = { editing = p }) { Icon(Icons.Filled.Edit, "Bearbeiten") }
                }
            }
        }
        OutlinedButton(onClick = { editing = VehicleProfile(name = "") }) {
            Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("Fahrzeug hinzufügen")
        }
    }

    editing?.let { p ->
        val existing = profiles.firstOrNull { it.id == p.id }
        ProfileDialog(
            initial = p,
            canDelete = existing != null && profiles.size > 1,
            onDismiss = { editing = null },
            onSave = { np ->
                if (existing != null && existing != np) app.history.add(
                    HistoryEntry(
                        profileId = np.id, type = HistoryType.PROFILE, title = "Fahrzeug „${existing.name}“ bearbeitet",
                        lines = listOf("Vorher: ${existing.describe()}", "Nachher: ${np.describe()}"),
                        restore = JSONObject().put("profile", existing.toJson())
                    )
                )
                repo.save(np); repo.setActive(np.id); editing = null
            },
            onDelete = {
                app.history.add(
                    HistoryEntry(
                        profileId = p.id, type = HistoryType.PROFILE, title = "Fahrzeug „${p.name}“ gelöscht",
                        lines = listOf(p.describe()), restore = JSONObject().put("profile", p.toJson())
                    )
                )
                repo.delete(p.id); editing = null
            }
        )
    }
}

@Composable
fun ProfileDialog(
    initial: VehicleProfile, canDelete: Boolean,
    onDismiss: () -> Unit, onSave: (VehicleProfile) -> Unit, onDelete: () -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var make by remember { mutableStateOf(initial.make) }
    var model by remember { mutableStateOf(initial.model) }
    var year by remember { mutableStateOf(initial.year?.toString() ?: "") }
    var engine by remember { mutableStateOf(initial.engine) }
    var fuel by remember { mutableStateOf(initial.fuel) }
    var km by remember { mutableStateOf(initial.mileageKm?.toString() ?: "") }
    var vin by remember { mutableStateOf(initial.vin) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.name.isBlank()) "Neues Fahrzeug" else "Fahrzeug bearbeiten") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(make, { make = it }, label = { Text("Marke") }, singleLine = true)
                OutlinedTextField(model, { model = it }, label = { Text("Modell") }, singleLine = true)
                OutlinedTextField(year, { year = it.filter { c -> c.isDigit() }.take(4) }, label = { Text("Baujahr") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(engine, { engine = it }, label = { Text("Motor (z. B. 1.6 dCi, 125 PS)") }, singleLine = true)
                Text("Antrieb", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (f in FuelType.values()) FilterChip(fuel == f, { fuel = f }, label = { Text(f.label) })
                }
                OutlinedTextField(km, { km = it.filter { c -> c.isDigit() }.take(7) }, label = { Text("Kilometerstand") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(vin, { vin = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(17) },
                    label = { Text("FIN (wird automatisch ausgelesen)") }, singleLine = true)
                if (canDelete) TextButton(onClick = onDelete) { Text("Fahrzeug löschen", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(initial.copy(
                    name = name.ifBlank { listOf(make, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Fahrzeug" } },
                    make = make.trim(), model = model.trim(), year = year.toIntOrNull(), engine = engine.trim(),
                    fuel = fuel, mileageKm = km.toIntOrNull(), vin = vin
                ))
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
