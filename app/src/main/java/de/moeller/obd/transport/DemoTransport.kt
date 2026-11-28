package de.moeller.obd.transport

import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * Simulierter ELM327 mit einem Diesel-Transporter (Werte ähnlich Renault Trafic 1.6 dCi).
 * Zum Ausprobieren der App ohne Fahrzeug.
 */
class DemoTransport : ObdTransport() {
    override val description: String = "Demo-Fahrzeug"

    private val start = System.currentTimeMillis()
    private var stored = mutableListOf("0401", "2463", "0380")
    private var pending = mutableListOf("0299")
    private var mil = true

    private val supported = setOf(
        0x01, 0x03, 0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x1C, 0x1F,
        0x21, 0x23, 0x2C, 0x2F, 0x30, 0x31, 0x33, 0x42, 0x46, 0x49, 0x4D, 0x4E, 0x5C, 0x5E, 0xA6
    )

    override suspend fun connect() {
        delay(400)
    }

    override fun close() {}

    override suspend fun write(data: ByteArray) {
        val cmd = String(data).trim().uppercase().replace(" ", "")
        delay(if (cmd.startsWith("AT")) 10 else 40)
        val resp = answer(cmd)
        incoming.trySend((resp + "\r\r>").toByteArray())
    }

    private fun t() = (System.currentTimeMillis() - start) / 1000.0

    private fun hex(vararg b: Int) = b.joinToString(" ") { "%02X".format(it and 0xFF) }

    private fun answer(cmd: String): String {
        if (cmd.startsWith("AT")) return when {
            cmd == "ATZ" || cmd == "ATWS" -> "\r\rELM327 v1.5"
            cmd == "ATI" -> "ELM327 v1.5"
            cmd == "AT@1" -> "OBDII to RS232 Interpreter"
            cmd == "ATRV" -> "%.1fV".format(13.9 + sin(t() / 7) * 0.2).replace(',', '.')
            cmd == "ATDPN" -> "A6"
            cmd == "ATDP" -> "AUTO, ISO 15765-4 (CAN 11/500)"
            else -> "OK"
        }
        return when {
            cmd == "03" -> dtcResponse(0x43, stored)
            cmd == "07" -> dtcResponse(0x47, pending)
            cmd == "0A" -> dtcResponse(0x4A, emptyList())
            cmd == "04" -> { stored.clear(); pending.clear(); mil = false; "44" }
            cmd == "0902" -> vinResponse("VF1FL000X56789012")
            cmd.startsWith("01") && cmd.length >= 4 -> mode01(cmd.substring(2, 4).toInt(16))
            else -> "NO DATA"
        }
    }

    private fun dtcResponse(mode: Int, codes: List<String>): String {
        val bytes = mutableListOf(mode, codes.size)
        for (c in codes) {
            val v = c.toInt(16)
            bytes += v shr 8
            bytes += v and 0xFF
        }
        return hex(*bytes.toIntArray())
    }

    private fun vinResponse(vin: String): String {
        val payload = listOf(0x49, 0x02, 0x01) + vin.map { it.code }
        val sb = StringBuilder("%03X\r".format(payload.size))
        var idx = 0
        var frame = 0
        while (idx < payload.size) {
            val n = if (frame == 0) 6 else 7
            val part = payload.subList(idx, minOf(idx + n, payload.size)).toMutableList()
            while (part.size < n) part += 0
            sb.append("$frame: ").append(hex(*part.toIntArray())).append('\r')
            idx += n
            frame = (frame + 1) % 16
        }
        return sb.toString().trimEnd()
    }

    private fun supportBitmask(base: Int): String {
        var mask = 0L
        for (i in 1..32) {
            val pid = base + i
            val isSupported = if (i == 32) supported.any { it > pid } else pid in supported
            if (isSupported) mask = mask or (1L shl (32 - i))
        }
        if (mask == 0L && base != 0) return "NO DATA"
        return hex(0x41, base, (mask shr 24).toInt(), (mask shr 16).toInt(), (mask shr 8).toInt(), mask.toInt())
    }

    private fun mode01(pid: Int): String {
        if (pid % 0x20 == 0) return supportBitmask(pid)
        if (pid !in supported) return "NO DATA"
        val time = t()
        val warm = minOf(1.0, time / 240.0)
        val drive = (sin(time / 9 * PI / 2) + 1) / 2         // 0..1
        val rpm = 800 + drive * 2200 + sin(time * 1.7) * 40
        val speed = max(0.0, drive * 95 - 8)
        fun r(vararg b: Int) = hex(0x41, pid, *b)
        return when (pid) {
            0x01 -> r((if (mil) 0x80 else 0) or stored.size, 0x0F, 0xE9, 0x40)
            0x03 -> r(0x00, 0x00)
            0x04 -> r((20 + drive * 60).toInt() * 255 / 100)
            0x05 -> r((20 + warm * 68 + 40).toInt())
            0x0B -> r((100 + drive * 120).toInt())
            0x0C -> { val v = (rpm * 4).toInt(); r(v shr 8, v and 0xFF) }
            0x0D -> r(speed.toInt())
            0x0F -> r(12 + 40 + (drive * 8).toInt())
            0x10 -> { val v = ((8 + drive * 60) * 100).toInt(); r(v shr 8, v and 0xFF) }
            0x11 -> r((drive * 80).toInt() * 255 / 100)
            0x1C -> r(0x06)
            0x1F -> { val v = time.toInt(); r(v shr 8, v and 0xFF) }
            0x21 -> r(0, 42)
            0x23 -> { val v = ((300 + drive * 1100) * 10).toInt(); r(v shr 8, v and 0xFF) } // Einheit 10 kPa
            0x2C -> r(((1 - drive) * 40).toInt() * 255 / 100)
            0x2F -> r(63 * 255 / 100)
            0x30 -> r(12)
            0x31 -> r(0x01, 0x2C)
            0x33 -> r(101)
            0x42 -> { val v = ((13.9 + sin(time / 7) * 0.2) * 1000).toInt(); r(v shr 8, v and 0xFF) }
            0x46 -> r(4 + 40)
            0x49 -> r((drive * 70).toInt() * 255 / 100)
            0x4D -> r(0, 95)
            0x4E -> r(0x01, 0x10)
            0x5C -> r((15 + warm * 75 + 40).toInt())
            0x5E -> { val v = ((0.8 + drive * 9) * 20).toInt(); r(v shr 8, v and 0xFF) }
            0xA6 -> { val v = 1_551_234; r(v shr 24, (v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF) }
            else -> "NO DATA"
        }
    }
}
