package de.moeller.obd.renault

/**
 * Steuergeräte des Renault Trafic III (X82) mit Diagnose-CAN-IDs.
 * Quelle der Adressen: DDT4All, resources/projects.json (GPL-3), Tabelle "All".
 * Nicht jedes Fahrzeug hat alle Steuergeräte, der Scan zeigt, welche antworten.
 */
data class RenaultEcu(
    val code: String,
    val shortName: String,
    val name: String,
    val tx: String,
    val rx: String
)

object RenaultEcus {
    val trafic3: List<RenaultEcu> = listOf(
        RenaultEcu("7A", "ECM", "Motorsteuergerät", "7E0", "7E8"),
        RenaultEcu("6E", "AT", "Getriebesteuergerät (EDC)", "7E1", "7E9"),
        RenaultEcu("01", "ABS-VDC", "ABS / ESP", "740", "760"),
        RenaultEcu("2C", "Airbag", "Airbag-Steuergerät", "752", "772"),
        RenaultEcu("26", "UCH", "Bordnetzsteuergerät (UCH)", "745", "765"),
        RenaultEcu("51", "TDB", "Kombiinstrument", "743", "763"),
        RenaultEcu("29", "HVAC", "Klimaanlage", "744", "764"),
        RenaultEcu("1A", "Heizung", "Zusatzheizung", "711", "731"),
        RenaultEcu("04", "EPS", "Servolenkung", "742", "762"),
        RenaultEcu("0E", "Einparkhilfe", "Einparkhilfe", "74E", "76E"),
        RenaultEcu("08", "TPMS", "Reifendruckkontrolle", "758", "778"),
        RenaultEcu("13", "Audio", "Radio / Audio", "712", "732"),
        RenaultEcu("58", "Navi", "Navigation / R-Link / Media Nav", "747", "767"),
        RenaultEcu("27", "USM", "Motorraum-Sicherungsbox (UPC/USM)", "74D", "76D"),
        RenaultEcu("0F", "Freisprech", "Freisprecheinrichtung", "750", "770")
    )

    fun byTx(tx: String): RenaultEcu? = trafic3.firstOrNull { it.tx.equals(tx, ignoreCase = true) }

    fun isRenault(make: String) = make.contains("renault", ignoreCase = true) || make.contains("dacia", ignoreCase = true)
}
