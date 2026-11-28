package de.moeller.obd.vehicle

/** Einfache Auswertung der Fahrgestellnummer (WMI = erste 3 Zeichen). */
object VinDecoder {
    private val wmi = mapOf(
        "VF1" to "Renault", "VF3" to "Peugeot", "VF7" to "Citroën", "VR3" to "Peugeot", "VR7" to "Citroën",
        "VF6" to "Renault Trucks", "VNE" to "Renault Trucks", "UU1" to "Dacia", "VSS" to "Seat", "VSK" to "Nissan (Spanien)",
        "WVW" to "Volkswagen", "WV1" to "VW Nutzfahrzeuge", "WV2" to "VW Nutzfahrzeuge", "WVG" to "Volkswagen SUV",
        "WAU" to "Audi", "WUA" to "Audi Sport", "TRU" to "Audi (Ungarn)", "WBA" to "BMW", "WBS" to "BMW M",
        "WBY" to "BMW i", "WMW" to "MINI", "WDD" to "Mercedes-Benz", "WDB" to "Mercedes-Benz", "W1K" to "Mercedes-Benz",
        "W1N" to "Mercedes-Benz SUV", "W1V" to "Mercedes-Benz Van", "WDF" to "Mercedes-Benz Van", "WME" to "smart",
        "WP0" to "Porsche", "WP1" to "Porsche SUV", "W0L" to "Opel", "W0V" to "Opel", "WF0" to "Ford (Deutschland)",
        "TMB" to "Škoda", "TMA" to "Hyundai (Tschechien)", "KMH" to "Hyundai", "KNA" to "Kia", "KNE" to "Kia (Europa)",
        "U5Y" to "Kia (Slowakei)", "SJN" to "Nissan (UK)", "JN1" to "Nissan", "JMZ" to "Mazda", "JTD" to "Toyota",
        "JT1" to "Toyota", "SB1" to "Toyota (UK)", "VNK" to "Toyota (Frankreich)", "JHM" to "Honda", "SHH" to "Honda (UK)",
        "JS3" to "Suzuki", "TSM" to "Suzuki (Ungarn)", "ZFA" to "Fiat", "ZFF" to "Ferrari", "ZAR" to "Alfa Romeo",
        "ZCF" to "Iveco", "YV1" to "Volvo", "YV4" to "Volvo SUV", "LRW" to "Tesla (China)", "5YJ" to "Tesla", "7SA" to "Tesla",
        "XP7" to "Tesla (Berlin)", "LGX" to "BYD", "LC0" to "BYD", "LJ1" to "JAC", "LVS" to "Ford (China)",
        "L6T" to "Geely", "LSJ" to "MG (SAIC)", "SAL" to "Land Rover", "SAJ" to "Jaguar", "SCC" to "Lotus",
        "VSE" to "Suzuki (Spanien)", "NM0" to "Ford (Türkei)", "NMT" to "Toyota (Türkei)", "MAT" to "Tata"
    )

    fun manufacturer(vin: String): String = wmi[vin.take(3).uppercase()] ?: "unbekannt (${vin.take(3)})"

    fun country(vin: String): String {
        val c = vin.firstOrNull()?.uppercaseChar() ?: return "unbekannt"
        val c2 = vin.getOrNull(1)?.uppercaseChar() ?: 'A'
        return when (c) {
            'W' -> "Deutschland"
            'V' -> if (c2 in 'F'..'R') "Frankreich" else if (c2 in 'S'..'W') "Spanien" else "Europa"
            'Z' -> "Italien"
            'S' -> if (c2 in 'A'..'M') "Großbritannien" else "Europa"
            'T' -> if (c2 in 'J'..'P') "Tschechien" else if (c2 in 'R'..'V') "Ungarn" else "Europa"
            'Y' -> if (c2 in 'S'..'W') "Schweden" else "Europa"
            'U' -> "Europa (Rumänien/Slowakei)"
            'X' -> "Europa / Russland"
            'J' -> "Japan"
            'K' -> "Südkorea"
            'L' -> "China"
            '1', '4', '5', '7' -> "USA"
            '2' -> "Kanada"
            '3' -> "Mexiko"
            'N' -> "Türkei"
            'M' -> "Indien / Thailand"
            else -> "unbekannt"
        }
    }
}
