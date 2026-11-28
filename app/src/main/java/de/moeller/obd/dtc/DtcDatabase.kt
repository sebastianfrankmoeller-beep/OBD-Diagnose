package de.moeller.obd.dtc

import android.content.Context

enum class Severity(val label: String, val advice: String) {
    LOW(
        "Niedrig",
        "Kein akuter Handlungsbedarf. Beobachten und bei der nächsten Gelegenheit prüfen lassen."
    ),
    MEDIUM(
        "Mittel",
        "Zeitnah prüfen lassen. Weiterfahren ist meist möglich, Verbrauch und Abgaswerte können aber leiden."
    ),
    HIGH(
        "Hoch",
        "Bald in die Werkstatt. Nur schonend weiterfahren, sonst drohen Folgeschäden (z. B. an Katalysator, Turbolader oder Motor)."
    ),
    CRITICAL(
        "Kritisch",
        "Nicht weiterfahren: sicher anhalten und Motor abstellen. Es drohen schwere Schäden oder ein Sicherheitsrisiko."
    )
}

data class DtcInfo(
    val code: String,
    val title: String,
    val system: String,
    val causes: List<String>,
    val severity: Severity,
    /** true, wenn der Code herstellerspezifisch ist und die Bedeutung nur allgemein bekannt ist. */
    val generic: Boolean = false
)

/**
 * Deutsche Fehlercode-Datenbank.
 * Quelle 1: assets/dtc_de.txt (handgepflegt, Format CODE|Titel|Ursache;Ursache|Stufe 1-4)
 * Quelle 2: generierte Familien (Zylinder, Lambdasonden, Kommunikation)
 * Quelle 3: Einordnung nach Code-Struktur als Rückfall
 */
class DtcDatabase(context: Context) {

    private val entries: Map<String, DtcInfo> by lazy { load(context) }

    private fun load(context: Context): Map<String, DtcInfo> {
        val map = HashMap<String, DtcInfo>(1024)
        generateFamilies(map)
        runCatching {
            context.assets.open("dtc_de.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    val l = line.trim()
                    if (l.isEmpty() || l.startsWith("#")) return@forEach
                    val parts = l.split("|")
                    if (parts.size < 4) return@forEach
                    val code = parts[0].trim().uppercase()
                    map[code] = DtcInfo(
                        code = code,
                        title = parts[1].trim(),
                        system = systemOf(code),
                        causes = parts[2].split(";").map { it.trim() }.filter { it.isNotEmpty() },
                        severity = sev(parts[3].trim().toIntOrNull() ?: 2)
                    )
                }
            }
        }
        return map
    }

    fun lookup(code: String): DtcInfo {
        val c = code.uppercase()
        entries[c]?.let { return it }
        return fallback(c)
    }

    val size: Int get() = entries.size

    companion object {
        fun sev(n: Int) = when (n) {
            1 -> Severity.LOW
            2 -> Severity.MEDIUM
            3 -> Severity.HIGH
            else -> Severity.CRITICAL
        }

        fun isManufacturerSpecific(code: String): Boolean {
            if (code.length < 5) return false
            val d = code[1]
            return when (code[0]) {
                'P' -> d == '1' || d == '3' && code[2] < 'A'
                'B', 'C' -> d == '1' || d == '2'
                'U' -> d == '1' || d == '2'
                else -> false
            }
        }

        fun systemOf(code: String): String {
            if (code.length < 5) return "Unbekannt"
            return when (code[0]) {
                'P' -> when (code[2]) {
                    '0', '1', '2' -> "Motor: Kraftstoff- und Luftzumessung"
                    '3' -> "Motor: Zündung / Verbrennungsaussetzer"
                    '4' -> "Abgasnachbehandlung / Emissionen"
                    '5' -> "Geschwindigkeit, Leerlauf, Zusatzeingänge"
                    '6' -> "Motorsteuergerät und Ausgänge"
                    '7', '8', '9' -> "Getriebe"
                    'A' -> "Hybrid- / Elektroantrieb"
                    'B', 'C' -> "Hybrid- / Elektroantrieb"
                    else -> "Antrieb"
                }
                'B' -> "Karosserie (Airbag, Komfort, Licht, Klima)"
                'C' -> "Fahrwerk (ABS, ESP, Lenkung, Bremsen)"
                'U' -> "Netzwerk / Kommunikation zwischen Steuergeräten"
                else -> "Unbekannt"
            }
        }

        private fun fallback(code: String): DtcInfo {
            val manuf = isManufacturerSpecific(code)
            val system = systemOf(code)
            val title = if (manuf) "Herstellerspezifischer Fehler im Bereich $system"
            else "Fehler im Bereich $system"
            val causes = buildList {
                if (manuf) add("Die genaue Bedeutung legt der Hersteller fest – nutze „Claude fragen“ für eine fahrzeugbezogene Erklärung")
                add("Sensor oder Stellglied in diesem Bereich defekt")
                add("Kabel, Stecker oder Masseverbindung beschädigt oder korrodiert")
                if (code.startsWith("U")) add("Steuergerät ohne Spannung, CAN-Bus gestört oder schwache Batterie")
            }
            val severity = when {
                code.startsWith("C") || code.startsWith("B0") -> Severity.HIGH
                else -> Severity.MEDIUM
            }
            return DtcInfo(code, title, system, causes, severity, generic = true)
        }

        private val cylWords = listOf("", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12")

        private fun put(map: MutableMap<String, DtcInfo>, code: String, title: String, causes: List<String>, s: Int) {
            map[code] = DtcInfo(code, title, systemOf(code), causes, sev(s))
        }

        private fun generateFamilies(map: MutableMap<String, DtcInfo>) {
            // Verbrennungsaussetzer
            for (n in 1..12) put(
                map, "P03%02d".format(n), "Verbrennungsaussetzer Zylinder ${cylWords[n]} erkannt",
                listOf(
                    "Zündkerze verschlissen oder defekt (Benziner)",
                    "Zündspule Zylinder $n defekt (Benziner)",
                    "Einspritzdüse Zylinder $n undicht oder verstopft",
                    "Kompressionsverlust (Ventile, Kolbenringe, Zylinderkopfdichtung)",
                    "Falschluft oder Kabelschaden"
                ), 3
            )
            // Einspritzventile Stromkreis
            for (n in 1..12) put(
                map, "P02%02d".format(n), "Einspritzventil Zylinder $n – Stromkreis gestört",
                listOf("Einspritzventil Zylinder $n defekt", "Kabelbruch oder Stecker korrodiert", "Endstufe im Motorsteuergerät defekt"), 3
            )
            // Einspritzventile niedrig / hoch / Beitrag (P0261 ... P0284)
            for (n in 1..8) {
                val base = 261 + (n - 1) * 3
                put(map, "P0%03d".format(base), "Einspritzventil Zylinder $n – Stromkreis Spannung zu niedrig",
                    listOf("Kurzschluss nach Masse", "Einspritzventil defekt", "Kabelbaum beschädigt"), 3)
                put(map, "P0%03d".format(base + 1), "Einspritzventil Zylinder $n – Stromkreis Spannung zu hoch",
                    listOf("Kurzschluss nach Plus", "Einspritzventil defekt", "Kabelbaum beschädigt"), 3)
                put(map, "P0%03d".format(base + 2), "Zylinder $n – Beitrag/Laufruhe unplausibel",
                    listOf("Einspritzdüse Zylinder $n verschlissen oder verkokt", "Mengenabweichung (Injektor-Korrekturwerte)", "Kompressionsverlust Zylinder $n"), 3)
            }
            // Zündspulen
            for (n in 1..12) put(
                map, "P03%02d".format(50 + n), "Zündspule Zylinder $n – Primär-/Sekundärstromkreis gestört",
                listOf("Zündspule Zylinder $n defekt", "Zündkerze verschlissen", "Stecker oder Kabel beschädigt", "Endstufe im Steuergerät"), 3
            )
            // Glühkerzen
            for (n in 1..8) put(
                map, "P067$n", "Glühkerze Zylinder $n – Stromkreis gestört",
                listOf("Glühkerze Zylinder $n durchgebrannt", "Stecker an der Glühkerze lose oder korrodiert", "Glühzeitsteuergerät defekt"), 2
            )
            // Lambdasonden
            val o2 = listOf(130 to "Bank 1, Sonde 1 (vor Kat)", 136 to "Bank 1, Sonde 2 (nach Kat)", 142 to "Bank 1, Sonde 3",
                150 to "Bank 2, Sonde 1 (vor Kat)", 156 to "Bank 2, Sonde 2 (nach Kat)", 162 to "Bank 2, Sonde 3")
            for ((b, pos) in o2) {
                val c = listOf("Lambdasonde defekt oder gealtert", "Kabel/Stecker der Sonde beschädigt", "Abgasleck vor der Sonde")
                put(map, "P0%03d".format(b), "Lambdasonde $pos – Stromkreis gestört", c, 2)
                put(map, "P0%03d".format(b + 1), "Lambdasonde $pos – Spannung zu niedrig", c + "Falschluft / mageres Gemisch", 2)
                put(map, "P0%03d".format(b + 2), "Lambdasonde $pos – Spannung zu hoch", c + "Kurzschluss nach Plus / fettes Gemisch", 2)
                put(map, "P0%03d".format(b + 3), "Lambdasonde $pos – reagiert zu langsam", c + "Sonde verrußt oder verölt", 2)
                put(map, "P0%03d".format(b + 4), "Lambdasonde $pos – keine Aktivität", c, 2)
                put(map, "P0%03d".format(b + 5), "Lambdasondenheizung $pos – Stromkreis gestört",
                    listOf("Heizelement der Sonde defekt", "Sicherung oder Relais der Sondenheizung", "Kabelschaden"), 2)
            }
            // Kommunikation verloren
            val modules = listOf(
                "0100" to "Motorsteuergerät" to 3, "0101" to "Getriebesteuergerät" to 3, "0102" to "Verteilergetriebe" to 2,
                "0103" to "Gangwahlmodul" to 2, "0104" to "Tempomat-Steuergerät" to 1, "0105" to "Einspritz-Steuergerät" to 3,
                "0106" to "Glühzeitsteuergerät" to 2, "0107" to "Drosselklappen-Steuergerät" to 3, "0109" to "Kraftstoffpumpen-Steuergerät" to 3,
                "0110" to "Antriebsmotor-Steuergerät A" to 3, "0111" to "Batteriemanagement A" to 3, "0114" to "Allrad-Steuergerät" to 2,
                "0121" to "ABS-Steuergerät" to 3, "0122" to "Fahrdynamikregelung (ESP)" to 3, "0123" to "Gierratensensor" to 3,
                "0124" to "Querbeschleunigungssensor" to 2, "0126" to "Lenkwinkelsensor" to 3, "0128" to "Elektrische Parkbremse" to 3,
                "0129" to "Bremssystem-Steuergerät" to 3, "0131" to "Servolenkung" to 3, "0132" to "Niveauregulierung" to 2,
                "0140" to "Bordnetzsteuergerät (BCM)" to 2, "0141" to "Bordnetzsteuergerät A" to 2, "0151" to "Airbag-Steuergerät" to 3,
                "0155" to "Kombiinstrument" to 2, "0164" to "Klimaanlage" to 1, "0168" to "Wegfahrsperre / Zugangssystem" to 2,
                "0184" to "Radio / Infotainment" to 1, "0198" to "Telematik-Steuergerät" to 1, "0212" to "Lenksäulenmodul" to 2,
                "0293" to "Hybrid-/Antriebssteuergerät" to 3
            )
            for ((pair, s) in modules) {
                val (num, name) = pair
                put(map, "U$num", "Kommunikation mit $name verloren",
                    listOf("$name ohne Spannung (Sicherung, Masse)", "CAN-Bus-Leitung unterbrochen oder Stecker korrodiert",
                        "Schwache Batterie / Spannungseinbruch beim Starten", "$name defekt"), s)
            }
        }
    }
}
