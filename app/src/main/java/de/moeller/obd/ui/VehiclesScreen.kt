package de.moeller.obd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DirectionsCar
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
import de.moeller.obd.BuildConfig
import de.moeller.obd.modules.ModuleRegistry
import de.moeller.obd.vehicle.FuelType
import de.moeller.obd.vehicle.VehicleProfile

@Composable
fun VehiclesScreen() {
    val app = App.instance
    val repo = app.profiles
    val profiles by repo.profiles.collectAsState()
    val activeId by repo.activeId.collectAsState()
    var editing by remember { mutableStateOf<VehicleProfile?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionCard("Fahrzeugprofile") {
            for (p in profiles) {
                Row(
                    Modifier.fillMaxWidth().clickable { repo.setActive(p.id) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (p.id == activeId) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked, null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        Text(p.describe(), style = MaterialTheme.typography.bodySmall)
                        if (p.vin.isNotBlank()) Text("FIN ${p.vin}", style = MaterialTheme.typography.bodySmall)
                        p.adapter?.let { Text("Adapter: ${it.name} (${it.type.label})", style = MaterialTheme.typography.bodySmall) }
                    }
                    IconButton(onClick = { editing = p }) { Icon(Icons.Filled.Edit, "Bearbeiten") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { editing = VehicleProfile(name = "") }) {
                    Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("Fahrzeug")
                }
                OutlinedButton(onClick = { editing = VehicleProfile.traficTemplate() }) {
                    Icon(Icons.Filled.DirectionsCar, null); Spacer(Modifier.width(6.dp)); Text("Vorlage Trafic")
                }
            }
        }

        SectionCard("Marken-Module") {
            Text(
                "Herstellerspezifische Daten (vor allem für Elektroautos) werden als Module ergänzt.",
                style = MaterialTheme.typography.bodySmall
            )
            for (m in ModuleRegistry.brandModules) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.displayName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Badge(m.status.label, MaterialTheme.colorScheme.secondary)
                }
                Text(m.description, style = MaterialTheme.typography.bodySmall)
                Text(m.features.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionCard("Codierung") {
            for (c in ModuleRegistry.codingModules) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.displayName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Badge("in Vorbereitung", MaterialTheme.colorScheme.secondary)
                }
                Text(c.description, style = MaterialTheme.typography.bodySmall)
                Text(c.features.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "Hinweis: Änderungen an der Beleuchtung können die Betriebserlaubnis berühren.",
                    style = MaterialTheme.typography.bodySmall, color = WarnOrange, modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        Text(
            "OBD-Diagnose ${BuildConfig.VERSION_NAME} · ${app.dtcDb.size} Fehlercodes in der deutschen Datenbank · werbefrei",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    editing?.let { p ->
        ProfileDialog(
            initial = p,
            canDelete = profiles.any { it.id == p.id } && profiles.size > 1,
            onDismiss = { editing = null },
            onSave = { repo.save(it); repo.setActive(it.id); editing = null },
            onDelete = { repo.delete(p.id); editing = null }
        )
    }
}

@Composable
private fun ProfileDialog(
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
                OutlinedTextField(
                    year, { year = it.filter { c -> c.isDigit() }.take(4) }, label = { Text("Baujahr") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                OutlinedTextField(engine, { engine = it }, label = { Text("Motor (z. B. 1.6 dCi, 125 PS)") }, singleLine = true)
                Text("Antrieb", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (f in FuelType.values()) FilterChip(fuel == f, { fuel = f }, label = { Text(f.label) })
                }
                OutlinedTextField(
                    km, { km = it.filter { c -> c.isDigit() }.take(7) }, label = { Text("Kilometerstand") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                OutlinedTextField(vin, { vin = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(17) },
                    label = { Text("FIN (wird automatisch ausgelesen)") }, singleLine = true)
                if (canDelete) TextButton(onClick = onDelete) { Text("Fahrzeug löschen", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    initial.copy(
                        name = name.ifBlank { listOf(make, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Fahrzeug" } },
                        make = make.trim(), model = model.trim(), year = year.toIntOrNull(), engine = engine.trim(),
                        fuel = fuel, mileageKm = km.toIntOrNull(), vin = vin
                    )
                )
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
