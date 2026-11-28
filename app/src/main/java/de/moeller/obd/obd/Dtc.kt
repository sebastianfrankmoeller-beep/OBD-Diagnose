package de.moeller.obd.obd

enum class DtcKind(val label: String) {
    STORED("gespeichert"),
    PENDING("ausstehend"),
    PERMANENT("permanent")
}

data class Dtc(val code: String, val kind: DtcKind) {
    companion object {
        /** Wandelt zwei Rohbytes in einen Code wie P0401 um. */
        fun decode(a: Int, b: Int): String {
            val letter = "PCBU"[(a shr 6) and 0x03]
            val d1 = (a shr 4) and 0x03
            val d2 = a and 0x0F
            return "%c%d%X%02X".format(letter, d1, d2, b)
        }
    }
}

/** Status der Abgas-Überwachungen (Mode 01, PID 01). */
data class Readiness(
    val milOn: Boolean,
    val dtcCount: Int,
    val diesel: Boolean,
    val monitors: List<Monitor>
)

data class Monitor(val name: String, val complete: Boolean)

/** Fahrgestellnummer und abgeleitete Infos. */
data class VinInfo(val vin: String, val manufacturer: String, val country: String)
