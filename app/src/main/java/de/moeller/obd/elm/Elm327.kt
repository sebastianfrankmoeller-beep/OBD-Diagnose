package de.moeller.obd.elm

import de.moeller.obd.transport.ObdTransport
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Ergebnis einer Anfrage: Rohzeilen plus geparste Botschaften. */
data class ElmResponse(
    val raw: String,
    val lines: List<String>,
    val messages: List<List<Int>>,
    val error: String? = null
) {
    val ok: Boolean get() = error == null
}

/**
 * Kommunikationsschicht für ELM327-kompatible Adapter.
 * Sendet Befehle, wartet auf das Prompt-Zeichen '>' und zerlegt die Antwort.
 */
class Elm327(private val transport: ObdTransport, private val log: (String) -> Unit = {}) {

    private val mutex = Mutex()
    /** Letzter Befehl lief in die Zeitüberschreitung: erst auf dessen Prompt warten, sonst verrutschen die Antworten. */
    private var promptPending = false

    var version: String = ""
        private set
    var protocol: String = ""
        private set
    var protocolNumber: Int = 0
        private set

    val isCan: Boolean get() = protocolNumber in 6..12

    suspend fun sendRaw(command: String, timeoutMs: Long = 4000): String = mutex.withLock {
        if (promptPending) {
            withTimeoutOrNull(1500) {
                while (true) {
                    val chunk = transport.incoming.receiveCatching().getOrNull() ?: break
                    if (chunk.contains('>'.code.toByte())) break
                }
            }
            promptPending = false
        }
        transport.drain()
        log("→ $command")
        transport.write((command + "\r").toByteArray(Charsets.US_ASCII))
        val sb = StringBuilder()
        val done = withTimeoutOrNull(timeoutMs) {
            while (true) {
                val chunk = transport.incoming.receiveCatching().getOrNull() ?: break
                sb.append(String(chunk, Charsets.ISO_8859_1))
                if (sb.indexOf(">") >= 0) break
            }
            true
        }
        promptPending = sb.indexOf(">") < 0
        val text = sb.toString().replace(">", "").replace("\u0000", "")
        log("← " + text.replace("\r", " | ").trim() + if (done == null) " (Zeitüberschreitung)" else "")
        text
    }

    /** Sendet einen OBD-Befehl und liefert die zerlegten Botschaften. */
    suspend fun query(command: String, timeoutMs: Long = 4000): ElmResponse {
        val raw = sendRaw(command, timeoutMs)
        val lines = raw.split('\r', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != command && !it.startsWith("SEARCHING") && !it.startsWith("BUS INIT") }
        val joined = lines.joinToString(" ").uppercase()
        val error = when {
            lines.isEmpty() -> "Keine Antwort vom Adapter"
            joined.contains("NO DATA") -> "NO DATA"
            joined.contains("UNABLE TO CONNECT") -> "Keine Verbindung zum Fahrzeug (Zündung an?)"
            joined.contains("CAN ERROR") -> "CAN-Fehler"
            joined.contains("BUS ERROR") || joined.contains("BUSERROR") -> "Bus-Fehler"
            joined.contains("STOPPED") -> "Abgebrochen"
            joined.trim() == "?" -> "Befehl nicht unterstützt"
            else -> null
        }
        val messages = parseMessages(lines)
        return ElmResponse(raw, lines, messages, if (messages.isEmpty()) (error ?: "Ungültige Antwort") else null)
    }

    /** Initialisiert den Adapter und sucht das Fahrzeugprotokoll. */
    suspend fun initialize(progress: (String) -> Unit) {
        progress("Adapter wird zurückgesetzt …")
        sendRaw("ATZ", 5000)
        delay(300)
        val e = sendRaw("ATE0")
        if (e.isBlank()) {
            // Manche Adapter brauchen nach ATZ länger
            delay(1000)
            sendRaw("ATE0")
        }
        sendRaw("ATL0")
        sendRaw("ATS1")
        sendRaw("ATH0")
        sendRaw("ATAT1")
        version = sendRaw("ATI").lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && it != "ATI" } ?: "unbekannt"
        progress("Protokoll wird gesucht (bis zu 20 s) …")
        sendRaw("ATSP0")
        val first = query("0100", 20_000)
        if (!first.ok) {
            throw IllegalStateException(
                if (first.error == "NO DATA") "Fahrzeug antwortet nicht. Zündung einschalten und erneut versuchen."
                else first.error ?: "Fahrzeug antwortet nicht"
            )
        }
        val dpn = sendRaw("ATDPN").trim().uppercase().lines().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: ""
        val num = if (dpn.length == 2 && dpn.startsWith("A")) dpn.substring(1) else dpn.takeLast(1)
        protocolNumber = num.toIntOrNull(16) ?: 0
        protocol = PROTOCOLS[protocolNumber] ?: "unbekannt"
        progress("Verbunden über $protocol")
    }

    // ---- Adressierung einzelner Steuergeräte (Renault u. a.) ----

    private var currentTx: String? = null

    /** Richtet den Adapter auf ein bestimmtes Steuergerät aus (11-Bit-CAN). */
    suspend fun setTarget(tx: String, rx: String) {
        if (currentTx == tx) return
        sendRaw("ATSH$tx")
        sendRaw("ATCRA$rx")
        sendRaw("ATFCSH$tx")
        sendRaw("ATFCSD300000")
        sendRaw("ATFCSM1")
        currentTx = tx
    }

    /** Zurück auf die normale OBD-Funktionsadresse (alle Motorsteuergeräte). */
    suspend fun resetTarget() {
        if (currentTx == null) return
        sendRaw("ATFCSM0")
        sendRaw("ATCRA")
        sendRaw(if (protocolNumber == 7 || protocolNumber == 9) "ATSH18DB33F1" else "ATSH7DF")
        currentTx = null
    }

    /** Sendet eine Diagnoseanfrage an das aktuell gewählte Steuergerät und liefert die Antwortbytes. */
    suspend fun request(hex: String, timeoutMs: Long = 3000): List<Int>? {
        val r = query(hex.replace(" ", ""), timeoutMs)
        if (!r.ok) return null
        // Bei "Response pending" (7F xx 78) wartet der ELM selbst; wir nehmen die letzte Botschaft
        return r.messages.lastOrNull { !(it.size >= 3 && it[0] == 0x7F && it[2] == 0x78) }
    }

    suspend fun batteryVoltage(): Double? {
        val r = sendRaw("ATRV").trim().uppercase().replace("V", "").replace(',', '.')
        val v = Regex("[0-9]{1,2}\\.[0-9]").find(r)?.value?.toDoubleOrNull() ?: return null
        return if (v in 5.0..32.0) v else null
    }

    companion object {
        val PROTOCOLS = mapOf(
            1 to "SAE J1850 PWM",
            2 to "SAE J1850 VPW",
            3 to "ISO 9141-2",
            4 to "ISO 14230-4 KWP (5 Baud)",
            5 to "ISO 14230-4 KWP (schnell)",
            6 to "ISO 15765-4 CAN (11 Bit, 500 kBit/s)",
            7 to "ISO 15765-4 CAN (29 Bit, 500 kBit/s)",
            8 to "ISO 15765-4 CAN (11 Bit, 250 kBit/s)",
            9 to "ISO 15765-4 CAN (29 Bit, 250 kBit/s)",
            10 to "SAE J1939 CAN",
            11 to "User1 CAN",
            12 to "User2 CAN"
        )

        private val HEX = Regex("^[0-9A-F]+$")
        private val FRAME = Regex("^([0-9A-F]):([0-9A-F]*)$")
        private val LENGTH = Regex("^[0-9A-F]{3}$")

        fun hexToBytes(s: String): List<Int> {
            val clean = if (s.length % 2 == 1) s.dropLast(1) else s
            return clean.chunked(2).map { it.toInt(16) }
        }

        /**
         * Zerlegt die Antwortzeilen (Header aus) in einzelne Botschaften.
         * Unterstützt ISO-TP-Mehrfachrahmen ("014", "0: ...", "1: ...").
         */
        fun parseMessages(lines: List<String>): List<List<Int>> {
            val result = mutableListOf<MutableList<Int>>()
            var current: MutableList<Int>? = null
            var expectedLen = -1
            for (rawLine in lines) {
                val l = rawLine.replace(" ", "").uppercase()
                if (l.isEmpty()) continue
                if (LENGTH.matches(l)) {
                    // Längenangabe eines Mehrfachrahmens
                    current = mutableListOf<Int>().also { result.add(it) }
                    expectedLen = l.toInt(16)
                    continue
                }
                val m = FRAME.find(l)
                if (m != null) {
                    val target = current ?: mutableListOf<Int>().also { result.add(it); current = it }
                    target.addAll(hexToBytes(m.groupValues[2]))
                    if (expectedLen > 0 && target.size > expectedLen) {
                        while (target.size > expectedLen) target.removeAt(target.size - 1)
                    }
                    continue
                }
                if (!HEX.matches(l)) continue
                current = null
                expectedLen = -1
                result.add(hexToBytes(l).toMutableList())
            }
            return result.filter { it.isNotEmpty() }
        }
    }
}
