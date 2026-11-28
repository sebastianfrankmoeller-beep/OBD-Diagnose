package de.moeller.obd.modules

import de.moeller.obd.obd.ObdService
import de.moeller.obd.obd.PidDef
import de.moeller.obd.vehicle.VehicleProfile

enum class ModuleStatus(val label: String) {
    AVAILABLE("verfügbar"),
    PLANNED("in Vorbereitung")
}

/** Ein herstellerspezifischer Messwert, z. B. Akkugesundheit (SoH). */
data class ModuleValue(val name: String, val value: String, val unit: String = "")

/**
 * Schnittstelle für Marken-Module (z. B. BYD Atto 3, VW ID, Hyundai/Kia, Renault Zoe).
 * Ein Modul liefert zusätzliche Messwerte über herstellerspezifische Anfragen
 * (meist Mode 22 / UDS an bestimmte Steuergeräte) über [ObdService.requestFrom].
 */
interface BrandModule {
    val id: String
    val displayName: String
    val description: String
    val status: ModuleStatus
    val features: List<String>

    /** Passt das Modul zu diesem Fahrzeug? */
    fun matches(profile: VehicleProfile): Boolean

    /** Zusätzliche Live-PIDs dieses Moduls. */
    fun extraPids(): List<PidDef> = emptyList()

    /** Liest alle Modulwerte (z. B. Akku-Daten). */
    suspend fun readValues(obd: ObdService): List<ModuleValue> = emptyList()
}

/** Ein codierbarer Parameter, z. B. Follow-me-home-Dauer. */
data class CodingParameter(
    val id: String,
    val name: String,
    val ecu: String,
    val options: List<String>,
    val currentValue: String? = null,
    /** Hinweis, z. B. wenn die Änderung die Betriebserlaubnis berühren kann. */
    val warning: String? = null
)

/** Gesicherte Originalwerte eines Steuergeräts vor einer Codierung. */
data class CodingBackup(
    val vehicleVin: String,
    val ecu: String,
    val time: Long,
    val rawBlocks: Map<String, String>
)

/**
 * Schnittstelle für Codier-Module (geplant: Renault Trafic auf Basis DDT4All).
 * Jede Schreibaktion muss vorher [backup] aufrufen; [restore] stellt den Originalzustand her.
 */
interface CodingModule {
    val id: String
    val displayName: String
    val status: ModuleStatus

    fun matches(profile: VehicleProfile): Boolean
    suspend fun listParameters(obd: ObdService): List<CodingParameter>
    suspend fun backup(obd: ObdService, ecu: String): CodingBackup
    suspend fun write(obd: ObdService, parameter: CodingParameter, value: String): Boolean
    suspend fun restore(obd: ObdService, backup: CodingBackup): Boolean
}
