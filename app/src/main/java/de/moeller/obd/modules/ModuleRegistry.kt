package de.moeller.obd.modules

import de.moeller.obd.vehicle.FuelType
import de.moeller.obd.vehicle.VehicleProfile

/** Platzhalter für geplante Marken-Module, die über die Schnittstelle später angedockt werden. */
private class PlannedBrandModule(
    override val id: String,
    override val displayName: String,
    override val description: String,
    override val features: List<String>,
    private val makes: List<String>,
    private val models: List<String> = emptyList()
) : BrandModule {
    override val status = ModuleStatus.PLANNED
    override fun matches(profile: VehicleProfile): Boolean {
        val make = profile.make.lowercase()
        val model = profile.model.lowercase()
        return makes.any { make.contains(it) } && (models.isEmpty() || models.any { model.contains(it) })
    }
}

data class PlannedCodingInfo(val id: String, val displayName: String, val description: String, val features: List<String>)

object ModuleRegistry {
    private val evFeatures = listOf(
        "Akkugesundheit (SoH)", "Exakter Ladestand (SoC)", "Zellspannungen min/max",
        "Akkutemperaturen", "Ladeleistung", "Reichweite und Verbrauch"
    )

    val brandModules: List<BrandModule> = listOf(
        PlannedBrandModule(
            "byd", "BYD (Atto 3)", "Erstes Marken-Modul. Werte werden am echten Atto 3 getestet, " +
                "sobald das Auto da ist.", evFeatures, listOf("byd"), listOf()
        ),
        PlannedBrandModule("vw_id", "VW ID-Familie", "ID.3, ID.4, ID.5, ID. Buzz (MEB)", evFeatures,
            listOf("volkswagen", "vw", "cupra", "skoda", "škoda", "audi"), listOf("id", "born", "enyaq", "q4")),
        PlannedBrandModule("hyundai_kia", "Hyundai / Kia", "Ioniq 5/6, EV6, Kona/Niro Elektro", evFeatures,
            listOf("hyundai", "kia"), listOf("ioniq", "ev6", "ev9", "kona", "niro", "soul")),
        PlannedBrandModule("renault_ev", "Renault Zoe / Megane E-Tech", "Zoe Ph1/Ph2, Megane E-Tech, Scenic E-Tech", evFeatures,
            listOf("renault"), listOf("zoe", "e-tech", "megane e", "scenic e"))
    )

    val codingModules: List<PlannedCodingInfo> = listOf(
        PlannedCodingInfo(
            "trafic_coding", "Codierung Renault Trafic (DDT4All)",
            "Komfortfunktionen am Trafic III anpassen. Vor jeder Änderung werden die Originalwerte automatisch gesichert " +
                "und lassen sich per Knopfdruck wiederherstellen. Für Codierungen wird ein hochwertiger Adapter " +
                "(z. B. OBDLink MX+) empfohlen.",
            listOf("Follow-me-home-Dauer", "Start-Stopp Standardverhalten", "Automatische Sicherung und Wiederherstellung")
        )
    )

    fun moduleFor(profile: VehicleProfile): BrandModule? =
        if (profile.moduleId.isNotBlank()) brandModules.firstOrNull { it.id == profile.moduleId }
        else if (profile.fuel == FuelType.ELEKTRO || profile.fuel == FuelType.HYBRID) brandModules.firstOrNull { it.matches(profile) }
        else null
}
