package de.moeller.obd.ddt

import java.math.BigInteger
import java.util.Locale
import kotlin.math.ceil

/** Datendefinition aus einer DDT-Datei (Skalierung, Liste, Bits). */
data class DdtData(
    val name: String,
    val description: String = "",
    val bits: Int = 8,
    val bytes: Int = 1,
    val scaled: Boolean = false,
    val signed: Boolean = false,
    val ascii: Boolean = false,
    val step: Double = 1.0,
    val offset: Double = 0.0,
    val divideBy: Double = 1.0,
    val format: String = "",
    val unit: String = "",
    val lists: Map<Int, String> = emptyMap()
) {
    val decimals: Int get() = if (format.contains('.')) format.substringAfter('.').length else if (step < 1) 2 else 0
}

/** Position eines Werts in einer Anfrage/Antwort. FirstByte ist 1-basiert. */
data class DdtItem(val name: String, val firstByte: Int, val bitOffset: Int, val endian: String = "")

data class DdtRequest(
    val name: String,
    val sent: String,
    val minBytes: Int = 0,
    val received: List<DdtItem> = emptyList(),
    val sendItems: List<DdtItem> = emptyList(),
    val manual: Boolean = false
) {
    private val service: String get() = sent.take(2).uppercase()
    val isRead: Boolean get() = (service == "21" || service == "22") && sendItems.isEmpty() && received.isNotEmpty()
    val isWrite: Boolean get() = (service == "2E" || service == "3B") && sendItems.isNotEmpty()

    /** Passende Leseanfrage zu einer Schreibanfrage (2E DID → 22 DID, 3B LID → 21 LID). */
    val matchingReadCommand: String? get() = when (service) {
        "2E" -> if (sent.length >= 6) "22" + sent.substring(2, 6) else null
        "3B" -> if (sent.length >= 4) "21" + sent.substring(2, 4) else null
        else -> null
    }
}

data class DdtEcu(
    val id: String,
    val ecuName: String,
    val protocol: String,
    val sendId: String,
    val recvId: String,
    val endian: String,
    val address: String,
    val requests: List<DdtRequest>,
    val data: Map<String, DdtData>
) {
    val readRequests get() = requests.filter { it.isRead }.sortedBy { it.name.lowercase() }
    val writeRequests get() = requests.filter { it.isWrite }.sortedBy { it.name.lowercase() }
    fun request(name: String) = requests.firstOrNull { it.name == name }
}

data class DdtValue(val text: String, val number: Double?)

/** Dekodiert/kodiert Werte wie DDT4All (core/ecu/ecu_data.py). */
object DdtCodec {

    private fun isLittle(ecuEndian: String, item: DdtItem): Boolean = when (item.endian) {
        "Little" -> true
        "Big" -> false
        else -> ecuEndian == "Little"
    }

    /** Rohwert als Ganzzahl (vorzeichenlos) aus der Antwort lesen, null wenn zu kurz. */
    fun rawValue(resp: List<Int>, item: DdtItem, data: DdtData, ecuEndian: String): BigInteger? {
        val bits = data.bits
        val startBit = item.bitOffset
        val dataLen = ceil(bits / 8.0).toInt()
        val reqLen = ceil((bits + startBit) / 8.0).toInt()
        val sb = item.firstByte - 1
        if (sb < 0 || sb + reqLen > resp.size || bits <= 0) return null
        val chunk = resp.subList(sb, sb + reqLen)
        var whole = BigInteger.ZERO
        for (b in chunk) whole = whole.shiftLeft(8).or(BigInteger.valueOf(b.toLong()))
        val mask = BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE)
        return if (isLittle(ecuEndian, item)) {
            val v = whole.shiftRight(startBit).and(mask)
            // Bytes umdrehen
            var out = BigInteger.ZERO
            var tmp = v
            for (i in 0 until dataLen) {
                out = out.shiftLeft(8).or(tmp.and(BigInteger.valueOf(0xFF)))
                tmp = tmp.shiftRight(8)
            }
            out
        } else {
            val totalBits = reqLen * 8
            whole.shiftRight(totalBits - startBit - bits).and(mask)
        }
    }

    private fun signedOf(v: Long, bytes: Int): Long = when (bytes) {
        1 -> if (v >= 0x80) v - 0x100 else v
        2 -> if (v >= 0x8000) v - 0x10000 else v
        4 -> if (v >= 0x80000000L) v - 0x100000000L else v
        else -> v
    }

    fun decode(resp: List<Int>, item: DdtItem, data: DdtData, ecuEndian: String): DdtValue? {
        val raw = rawValue(resp, item, data, ecuEndian) ?: return null
        if (data.ascii) {
            val bytes = raw.toByteArray().dropWhile { it == 0.toByte() }
            val s = bytes.map { (it.toInt() and 0xFF).toChar() }.filter { it.code in 0x20..0x7E }.joinToString("").trim()
            return DdtValue(s, null)
        }
        var v = raw.toLong()
        if (data.signed) v = signedOf(v, data.bytes)
        if (!data.scaled) {
            data.lists[v.toInt()]?.let { return DdtValue(it, v.toDouble()) }
            val hex = raw.toString(16).uppercase().padStart(data.bytes * 2, '0')
            return DdtValue(hex, v.toDouble())
        }
        if (data.divideBy == 0.0) return null
        val res = (v * data.step + data.offset) / data.divideBy
        val text = if (data.format.contains('.')) String.format(Locale.GERMANY, "%.${data.decimals}f", res)
        else if (res == Math.floor(res) && !res.isInfinite()) res.toLong().toString()
        else String.format(Locale.GERMANY, "%.2f", res)
        return DdtValue(text, res)
    }

    /**
     * Setzt einen Wert in einen Bytestrom (nur Big-Endian, wie bei Renault üblich).
     * [value] ist Listentext, Zahl (skaliert) oder Hex-Rohwert. Liefert null bei ungültiger Eingabe.
     */
    fun encode(stream: List<Int>, item: DdtItem, data: DdtData, value: String, ecuEndian: String): List<Int>? {
        if (isLittle(ecuEndian, item)) return null
        val bits = data.bits
        val raw: Long = when {
            data.lists.containsValue(value) -> data.lists.entries.first { it.value == value }.key.toLong()
            data.scaled -> {
                val d = value.replace(',', '.').toDoubleOrNull() ?: return null
                Math.round((d * data.divideBy - data.offset) / data.step)
            }
            data.ascii -> return null
            else -> value.trim().toLongOrNull(16) ?: return null
        }
        val mask = (1L shl bits) - 1
        if (!data.signed && (raw < 0 || raw > mask)) return null
        val v = raw and mask
        val startBit = item.bitOffset
        val reqLen = ceil((bits + startBit) / 8.0).toInt()
        val sb = item.firstByte - 1
        if (sb < 0 || sb + reqLen > stream.size || reqLen > 7) return null
        var whole = 0L
        for (i in 0 until reqLen) whole = (whole shl 8) or stream[sb + i].toLong()
        val shift = reqLen * 8 - startBit - bits
        whole = (whole and (mask shl shift).inv()) or (v shl shift)
        val out = stream.toMutableList()
        for (i in 0 until reqLen) out[sb + i] = ((whole shr ((reqLen - 1 - i) * 8)) and 0xFF).toInt()
        return out
    }

    fun hexToBytes(s: String): List<Int> = s.replace(" ", "").chunked(2).mapNotNull { it.toIntOrNull(16) }
    fun bytesToHex(b: List<Int>): String = b.joinToString("") { "%02X".format(it) }
}
