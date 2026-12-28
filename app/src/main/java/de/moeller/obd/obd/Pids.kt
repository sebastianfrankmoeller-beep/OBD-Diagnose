package de.moeller.obd.obd

/**
 * Definition eines Live-Messwerts.
 * [command] ist der vollständige Befehl (z. B. "010C"), [formula] rechnet die Datenbytes um.
 */
data class PidDef(
    val key: String,
    val command: String,
    val pid: Int,
    val name: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val decimals: Int,
    val bytes: Int,
    val group: String,
    val formula: (IntArray) -> Double
)

object Pids {
    private fun A(b: IntArray) = b.getOrElse(0) { 0 }.toDouble()
    private fun B(b: IntArray) = b.getOrElse(1) { 0 }.toDouble()
    private fun AB(b: IntArray) = A(b) * 256 + B(b)

    private fun p(
        pid: Int, name: String, unit: String, min: Double, max: Double, dec: Int, bytes: Int,
        group: String, f: (IntArray) -> Double
    ) = PidDef("01%02X".format(pid), "01%02X".format(pid), pid, name, unit, min, max, dec, bytes, group, f)

    const val GROUP_ENGINE = "Motor"
    const val GROUP_FUEL = "Kraftstoff & Luft"
    const val GROUP_TEMP = "Temperaturen"
    const val GROUP_DRIVE = "Fahrt & Strecke"
    const val GROUP_ELECTRIC = "Elektrik"

    val standard: List<PidDef> = listOf(
        p(0x0C, "Drehzahl", "1/min", 0.0, 6000.0, 0, 2, GROUP_ENGINE) { AB(it) / 4 },
        p(0x0D, "Geschwindigkeit", "km/h", 0.0, 200.0, 0, 1, GROUP_DRIVE) { A(it) },
        p(0x04, "Motorlast (berechnet)", "%", 0.0, 100.0, 0, 1, GROUP_ENGINE) { A(it) * 100 / 255 },
        p(0x05, "Kühlmitteltemperatur", "°C", -40.0, 130.0, 0, 1, GROUP_TEMP) { A(it) - 40 },
        p(0x5C, "Öltemperatur", "°C", -40.0, 150.0, 0, 1, GROUP_TEMP) { A(it) - 40 },
        p(0x0F, "Ansauglufttemperatur", "°C", -40.0, 100.0, 0, 1, GROUP_TEMP) { A(it) - 40 },
        p(0x46, "Außentemperatur", "°C", -40.0, 60.0, 0, 1, GROUP_TEMP) { A(it) - 40 },
        p(0x3C, "Katalysatortemperatur B1S1", "°C", -40.0, 1000.0, 0, 2, GROUP_TEMP) { AB(it) / 10 - 40 },
        p(0x0B, "Saugrohrdruck (absolut)", "kPa", 0.0, 255.0, 0, 1, GROUP_FUEL) { A(it) },
        p(0x33, "Luftdruck (Umgebung)", "kPa", 0.0, 120.0, 0, 1, GROUP_FUEL) { A(it) },
        p(0x10, "Luftmasse (LMM)", "g/s", 0.0, 250.0, 1, 2, GROUP_FUEL) { AB(it) / 100 },
        p(0x11, "Drosselklappe", "%", 0.0, 100.0, 0, 1, GROUP_FUEL) { A(it) * 100 / 255 },
        p(0x49, "Fahrpedal D", "%", 0.0, 100.0, 0, 1, GROUP_DRIVE) { A(it) * 100 / 255 },
        p(0x4A, "Fahrpedal E", "%", 0.0, 100.0, 0, 1, GROUP_DRIVE) { A(it) * 100 / 255 },
        p(0x5A, "Fahrpedal relativ", "%", 0.0, 100.0, 0, 1, GROUP_DRIVE) { A(it) * 100 / 255 },
        p(0x06, "Kurzzeit-Gemischanpassung B1", "%", -25.0, 25.0, 1, 1, GROUP_FUEL) { (A(it) - 128) * 100 / 128 },
        p(0x07, "Langzeit-Gemischanpassung B1", "%", -25.0, 25.0, 1, 1, GROUP_FUEL) { (A(it) - 128) * 100 / 128 },
        p(0x08, "Kurzzeit-Gemischanpassung B2", "%", -25.0, 25.0, 1, 1, GROUP_FUEL) { (A(it) - 128) * 100 / 128 },
        p(0x09, "Langzeit-Gemischanpassung B2", "%", -25.0, 25.0, 1, 1, GROUP_FUEL) { (A(it) - 128) * 100 / 128 },
        p(0x0A, "Kraftstoffdruck", "kPa", 0.0, 765.0, 0, 1, GROUP_FUEL) { A(it) * 3 },
        p(0x23, "Raildruck", "bar", 0.0, 2000.0, 0, 2, GROUP_FUEL) { AB(it) * 10 / 100 },
        p(0x22, "Raildruck (relativ)", "kPa", 0.0, 5200.0, 0, 2, GROUP_FUEL) { AB(it) * 0.079 },
        p(0x0E, "Zündzeitpunkt", "°", -64.0, 64.0, 1, 1, GROUP_ENGINE) { A(it) / 2 - 64 },
        p(0x2C, "AGR Sollwert", "%", 0.0, 100.0, 0, 1, GROUP_ENGINE) { A(it) * 100 / 255 },
        p(0x2D, "AGR Abweichung", "%", -100.0, 100.0, 0, 1, GROUP_ENGINE) { (A(it) - 128) * 100 / 128 },
        p(0x43, "Motorlast (absolut)", "%", 0.0, 100.0, 0, 2, GROUP_ENGINE) { AB(it) * 100 / 255 },
        p(0x44, "Lambda Sollwert", "λ", 0.0, 2.0, 3, 2, GROUP_FUEL) { AB(it) * 2 / 65536 },
        p(0x61, "Drehmoment Fahrerwunsch", "%", -125.0, 130.0, 0, 1, GROUP_ENGINE) { A(it) - 125 },
        p(0x62, "Drehmoment Ist", "%", -125.0, 130.0, 0, 1, GROUP_ENGINE) { A(it) - 125 },
        p(0x63, "Referenzdrehmoment", "Nm", 0.0, 1000.0, 0, 2, GROUP_ENGINE) { AB(it) },
        p(0x5E, "Kraftstoffverbrauch", "l/h", 0.0, 30.0, 1, 2, GROUP_FUEL) { AB(it) / 20 },
        p(0x2F, "Tankfüllstand", "%", 0.0, 100.0, 0, 1, GROUP_FUEL) { A(it) * 100 / 255 },
        p(0x52, "Ethanolanteil", "%", 0.0, 100.0, 0, 1, GROUP_FUEL) { A(it) * 100 / 255 },
        p(0x42, "Steuergerätespannung", "V", 0.0, 16.0, 2, 2, GROUP_ELECTRIC) { AB(it) / 1000 },
        p(0x5B, "Hybridakku Ladestand", "%", 0.0, 100.0, 0, 1, GROUP_ELECTRIC) { A(it) * 100 / 255 },
        p(0x1F, "Laufzeit seit Motorstart", "s", 0.0, 7200.0, 0, 2, GROUP_DRIVE) { AB(it) },
        p(0x21, "Strecke mit Motorkontrollleuchte", "km", 0.0, 65535.0, 0, 2, GROUP_DRIVE) { AB(it) },
        p(0x31, "Strecke seit Fehlerlöschen", "km", 0.0, 65535.0, 0, 2, GROUP_DRIVE) { AB(it) },
        p(0x4D, "Zeit mit Motorkontrollleuchte", "min", 0.0, 65535.0, 0, 2, GROUP_DRIVE) { AB(it) },
        p(0x4E, "Zeit seit Fehlerlöschen", "min", 0.0, 65535.0, 0, 2, GROUP_DRIVE) { AB(it) },
        p(0x30, "Warmstarts seit Fehlerlöschen", "", 0.0, 255.0, 0, 1, GROUP_DRIVE) { A(it) },
        p(0xA6, "Kilometerstand", "km", 0.0, 999999.0, 1, 4, GROUP_DRIVE) {
            (A(it) * 16777216 + B(it) * 65536 + it.getOrElse(2) { 0 } * 256.0 + it.getOrElse(3) { 0 }) / 10
        }
    )

    /**
     * Abgas-Werte (Diesel). Wo die Byte-Belegung nicht gesichert ist, wird der Rohwert (erste zwei Bytes,
     * A·256+B) aufgezeichnet und später ausgewertet.
     */
    val exhaust: List<PidDef> = listOf(
        p(0x78, "Abgastemperatur B1S1", "°C", -40.0, 1000.0, 0, 3, GROUP_TEMP) { (B(it) * 256 + (it.getOrElse(2) { 0 })) / 10 - 40 },
        p(0x7A, "DPF Differenzdruck (Rohwert A·256+B)", "roh", 0.0, 65535.0, 0, 2, GROUP_ENGINE) { AB(it) },
        p(0x7C, "DPF Temperatur (Rohwert A·256+B)", "roh", 0.0, 65535.0, 0, 2, GROUP_TEMP) { AB(it) },
        // PID 83: Byte A = Statusbits, danach je zwei Bytes pro Sensor (65535 = kein gültiger Wert)
        p(0x83, "NOx Sensor 1 (65535 = ungültig)", "ppm", 0.0, 3000.0, 0, 5, GROUP_ENGINE) { B(it) * 256 + it.getOrElse(2) { 0 } },
        PidDef("0183_2", "0183", 0x83, "NOx Sensor 2 (65535 = ungültig)", "ppm", 0.0, 3000.0, 0, 5, GROUP_ENGINE) {
            (it.getOrElse(3) { 0 } * 256 + it.getOrElse(4) { 0 }).toDouble()
        },
        p(0x83, "NOx Statusbyte", "", 0.0, 255.0, 0, 1, GROUP_ENGINE) { A(it) }.copy(key = "0183_s"),
        p(0x9B, "AdBlue-Füllstand", "%", 0.0, 100.0, 0, 4, GROUP_FUEL) { it.getOrElse(3) { 0 } * 100 / 255.0 }
    )

    /** Batteriespannung direkt am Adapter (ATRV), funktioniert immer. */
    val battery = PidDef("ATRV", "ATRV", -1, "Batteriespannung (Adapter)", "V", 10.0, 15.5, 1, 0, GROUP_ELECTRIC) { 0.0 }

    fun byKey(key: String): PidDef? = if (key == battery.key) battery else (standard + exhaust).firstOrNull { it.key == key }

    val defaultSelection = listOf("ATRV", "010C", "010D", "0105", "0104", "010B", "0142", "0110")
}
