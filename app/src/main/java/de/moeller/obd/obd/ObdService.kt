package de.moeller.obd.obd

import de.moeller.obd.elm.Elm327
import de.moeller.obd.vehicle.VinDecoder

/**
 * Höhere OBD-II-Funktionen (SAE J1979) auf Basis des ELM327.
 * Marken-Module können über [elm] eigene Anfragen (z. B. Mode 22 / UDS) stellen.
 */
class ObdService(val elm: Elm327) {

    private var supportedCache: Set<Int>? = null

    /** Liest die unterstützten PIDs aus Mode 01 (0100, 0120, ... 01C0). */
    suspend fun supportedPids(): Set<Int> {
        supportedCache?.let { return it }
        val result = mutableSetOf<Int>()
        var base = 0
        while (base <= 0xC0) {
            val r = elm.query("01%02X".format(base))
            if (!r.ok) break
            var any = false
            for (m in r.messages) {
                if (m.size < 6 || m[0] != 0x41 || m[1] != base) continue
                val mask = (m[2].toLong() shl 24) or (m[3].toLong() shl 16) or (m[4].toLong() shl 8) or m[5].toLong()
                for (i in 1..32) if (mask and (1L shl (32 - i)) != 0L) result += base + i
                any = true
            }
            if (!any || (base + 0x20) !in result) break
            base += 0x20
        }
        supportedCache = result
        return result
    }

    /** Liest einen Messwert, liefert null wenn nicht verfügbar. */
    suspend fun read(def: PidDef): Double? {
        if (def.key == Pids.battery.key) return elm.batteryVoltage()
        val r = elm.query(def.command)
        if (!r.ok) return null
        val msg = r.messages.firstOrNull { it.size >= 2 + def.bytes && it[0] == 0x41 && it[1] == def.pid } ?: return null
        val data = msg.subList(2, 2 + def.bytes).toIntArray()
        return def.formula(data)
    }

    suspend fun readDtcs(): List<Dtc> {
        val list = mutableListOf<Dtc>()
        list += readDtcMode("03", 0x43, DtcKind.STORED)
        list += readDtcMode("07", 0x47, DtcKind.PENDING)
        list += readDtcMode("0A", 0x4A, DtcKind.PERMANENT)
        return list.distinctBy { it.code to it.kind }
    }

    private suspend fun readDtcMode(cmd: String, resp: Int, kind: DtcKind): List<Dtc> {
        val r = elm.query(cmd, 8000)
        if (!r.ok) return emptyList()
        val codes = mutableListOf<String>()
        for (m in r.messages) {
            if (m.isEmpty() || m[0] != resp) continue
            val payload: List<Int> = if (elm.isCan || looksLikeCan(m)) {
                val count = m.getOrElse(1) { 0 }
                m.drop(2).take(count * 2)
            } else {
                m.drop(1)
            }
            var i = 0
            while (i + 1 < payload.size) {
                val a = payload[i]; val b = payload[i + 1]
                if (a != 0 || b != 0) codes += Dtc.decode(a, b)
                i += 2
            }
        }
        return codes.distinct().map { Dtc(it, kind) }
    }

    private fun looksLikeCan(m: List<Int>): Boolean {
        if (m.size < 2) return false
        val count = m[1]
        return m.size >= 2 + count * 2 && (m.size - 2) % 2 == 0 && elm.protocolNumber == 0
    }

    /** Löscht Fehlerspeicher und Readiness (Mode 04). */
    suspend fun clearDtcs(): Boolean {
        val r = elm.query("04", 10_000)
        return r.messages.any { it.firstOrNull() == 0x44 }
    }

    suspend fun readiness(): Readiness? {
        val r = elm.query("0101")
        val m = r.messages.firstOrNull { it.size >= 6 && it[0] == 0x41 && it[1] == 0x01 } ?: return null
        val a = m[2]; val b = m[3]; val c = m[4]; val d = m[5]
        val diesel = b and 0x08 != 0
        val monitors = mutableListOf<Monitor>()
        // Kontinuierliche Überwachungen: Bits 0-2 verfügbar, Bits 4-6 unvollständig
        val cont = listOf("Verbrennungsaussetzer", "Kraftstoffsystem", "Bauteile")
        for (i in 0..2) if (b and (1 shl i) != 0) monitors += Monitor(cont[i], b and (1 shl (i + 4)) == 0)
        val names = if (diesel) listOf(
            "NMHC-Katalysator", "NOx-/SCR-Nachbehandlung", "", "Ladedruck",
            "", "Abgassensor", "Partikelfilter", "AGR / Nockenwellenverstellung"
        ) else listOf(
            "Katalysator", "Katalysatorheizung", "Tankentlüftung", "Sekundärluft",
            "", "Lambdasonden", "Lambdasondenheizung", "AGR / Nockenwellenverstellung"
        )
        for (i in 0..7) {
            if (names[i].isEmpty()) continue
            if (c and (1 shl i) != 0) monitors += Monitor(names[i], d and (1 shl i) == 0)
        }
        return Readiness(milOn = a and 0x80 != 0, dtcCount = a and 0x7F, diesel = diesel, monitors = monitors)
    }

    suspend fun readVin(): VinInfo? {
        val r = elm.query("0902", 6000)
        if (!r.ok) return null
        val bytes = mutableListOf<Int>()
        for (m in r.messages) {
            if (m.size < 3 || m[0] != 0x49 || m[1] != 0x02) continue
            bytes += m.drop(3)
        }
        val vin = bytes.filter { it in 0x30..0x5A }.map { it.toChar() }.joinToString("")
            .filter { it.isLetterOrDigit() }
        if (vin.length < 17) return null
        val v = vin.takeLast(17)
        return VinInfo(v, VinDecoder.manufacturer(v), VinDecoder.country(v))
    }

    /**
     * Für Marken-Module: sendet eine Anfrage an ein bestimmtes Steuergerät (CAN-Header)
     * und liefert die Antwortbytes der ersten Botschaft.
     */
    suspend fun requestFrom(header: String, request: String, timeoutMs: Long = 4000): List<Int>? {
        elm.sendRaw("ATSH$header")
        val r = elm.query(request, timeoutMs)
        elm.sendRaw(if (elm.protocolNumber == 7 || elm.protocolNumber == 9) "ATSH18DB33F1" else "ATSH7DF")
        return r.messages.firstOrNull()
    }
}
