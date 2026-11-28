package de.moeller.obd.renault

import de.moeller.obd.elm.Elm327
import de.moeller.obd.obd.Dtc

/** Fehler eines einzelnen Steuergeräts, inkl. Fehlerart und Status. */
data class EcuDtc(
    val code: String,
    val ftb: Int?,
    val status: Int,
    val raw: String
) {
    val display: String get() = if (ftb != null) "%s-%02X".format(code, ftb) else code
    val active: Boolean get() = status and 0x01 != 0
    val confirmed: Boolean get() = status and 0x08 != 0
    val pending: Boolean get() = status and 0x04 != 0
    val warningLamp: Boolean get() = status and 0x80 != 0
    val statusText: String get() = buildList {
        if (active) add("aktiv") else add("nicht aktiv (gespeichert)")
        if (confirmed) add("bestätigt")
        if (pending) add("ausstehend")
        if (warningLamp) add("Warnleuchte an")
    }.joinToString(", ")
}

data class EcuIdent(
    val partNumber: String? = null,
    val supplier: String? = null,
    val software: String? = null,
    val hardware: String? = null,
    val vin: String? = null,
    val raw2180: String? = null
) {
    fun summary(): String = listOfNotNull(
        partNumber?.let { "Teilenr. $it" }, supplier?.let { "Lieferant $it" },
        software?.let { "Software $it" }, hardware?.let { "Hardware $it" }
    ).joinToString(" · ").ifEmpty { raw2180?.let { "Kennung $it" } ?: "keine Kennung" }
}

enum class DiagProtocol { UDS, KWP }

data class EcuScanResult(
    val ecu: RenaultEcu,
    val reachable: Boolean,
    val protocol: DiagProtocol? = null,
    val ident: EcuIdent? = null,
    val dtcs: List<EcuDtc> = emptyList(),
    val error: String? = null
)

/**
 * Herstellerspezifische Diagnose für Renault-Steuergeräte über ELM327.
 * Unterstützt UDS (neuere Steuergeräte) und KWP2000-über-CAN (ältere Renault-Steuergeräte).
 */
class RenaultDiag(private val elm: Elm327) {

    private fun hex(b: List<Int>) = b.joinToString(" ") { "%02X".format(it) }

    private fun ascii(b: List<Int>): String? {
        val s = b.filter { it in 0x20..0x7E }.map { it.toChar() }.joinToString("").trim()
        return s.ifEmpty { null }
    }

    private suspend fun readDid(did: String): List<Int>? {
        val r = elm.request("22$did") ?: return null
        val d = did.chunked(2).map { it.toInt(16) }
        return if (r.size > 3 && r[0] == 0x62 && r[1] == d[0] && r[2] == d[1]) r.drop(3) else null
    }

    suspend fun scan(ecu: RenaultEcu): EcuScanResult {
        elm.setTarget(ecu.tx, ecu.rx)
        // Erreichbarkeit: Tester Present (3E 00), dann Identifikation
        val tp = elm.request("3E00", 1500) ?: elm.request("3E01", 1500)
        if (tp == null || tp.isEmpty()) return EcuScanResult(ecu, false)
        var protocol: DiagProtocol? = null
        var ident: EcuIdent? = null
        val part = readDid("F187")
        if (part != null) {
            protocol = DiagProtocol.UDS
            ident = EcuIdent(
                partNumber = ascii(part),
                supplier = readDid("F18A")?.let { ascii(it) },
                software = readDid("F195")?.let { ascii(it) } ?: readDid("F194")?.let { ascii(it) },
                hardware = readDid("F193")?.let { ascii(it) } ?: readDid("F191")?.let { ascii(it) },
                vin = readDid("F190")?.let { ascii(it) }
            )
        } else {
            val r = elm.request("2180", 2000)
            if (r != null && r.firstOrNull() == 0x61) {
                protocol = DiagProtocol.KWP
                ident = EcuIdent(raw2180 = hex(r.drop(2)), partNumber = ascii(r.drop(2).take(10)))
            }
        }
        val dtcs = runCatching { readDtcs(protocol) }.getOrDefault(emptyList())
        return EcuScanResult(ecu, true, protocol, ident, dtcs)
    }

    suspend fun readDtcs(protocol: DiagProtocol?): List<EcuDtc> {
        if (protocol != DiagProtocol.KWP) {
            val r = elm.request("1902AF", 4000)
            if (r != null && r.firstOrNull() == 0x59) {
                val list = mutableListOf<EcuDtc>()
                var i = 3
                while (i + 3 < r.size) {
                    val a = r[i]; val b = r[i + 1]; val ftb = r[i + 2]; val st = r[i + 3]
                    if (a != 0 || b != 0 || ftb != 0) list += EcuDtc(Dtc.decode(a, b), ftb, st, hex(r.subList(i, i + 4)))
                    i += 4
                }
                return list
            }
            if (protocol == DiagProtocol.UDS) return emptyList()
        }
        // KWP2000: ReadStatusOfDTC (17 FF 00) bzw. ReadDTCByStatus (18 02 FF 00)
        for (cmd in listOf("17FF00", "1802FF00")) {
            val r = elm.request(cmd, 4000) ?: continue
            if (r.isEmpty() || (r[0] != 0x57 && r[0] != 0x58)) continue
            val list = mutableListOf<EcuDtc>()
            var i = 2
            while (i + 2 < r.size) {
                val a = r[i]; val b = r[i + 1]; val st = r[i + 2]
                if (a != 0 || b != 0) list += EcuDtc(Dtc.decode(a, b), null, kwpStatusToUds(st), hex(r.subList(i, i + 3)))
                i += 3
            }
            return list
        }
        return emptyList()
    }

    /** KWP-Statusbyte grob auf UDS-Bits abbilden (Bit 0 aktiv, Bit 3 gespeichert). */
    private fun kwpStatusToUds(st: Int): Int {
        var s = 0x08
        if (st and 0x40 != 0 || st and 0x01 != 0) s = s or 0x01
        if (st and 0x80 != 0) s = s or 0x80
        return s
    }

    suspend fun clearDtcs(ecu: RenaultEcu, protocol: DiagProtocol?): Boolean {
        elm.setTarget(ecu.tx, ecu.rx)
        val cmds = if (protocol == DiagProtocol.KWP) listOf("14FF00", "14FFFFFF") else listOf("14FFFFFF", "14FF00")
        for (c in cmds) {
            val r = elm.request(c, 6000)
            if (r != null && r.firstOrNull() == 0x54) return true
        }
        return false
    }

    /** Startet eine erweiterte Diagnosesitzung (für Schreibzugriffe). */
    suspend fun startExtendedSession(): Boolean {
        for (c in listOf("10C0", "1003")) {
            val r = elm.request(c, 3000)
            if (r != null && r.firstOrNull() == 0x50) return true
        }
        return false
    }

    suspend fun endSession() {
        elm.request("1001", 2000)
    }
}
