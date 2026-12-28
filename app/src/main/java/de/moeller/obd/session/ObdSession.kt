package de.moeller.obd.session

import android.content.Context
import de.moeller.obd.ddt.DdtCodec
import de.moeller.obd.ddt.DdtRepository
import de.moeller.obd.ddt.DdtRequest
import de.moeller.obd.elm.Elm327
import de.moeller.obd.history.HistoryEntry
import de.moeller.obd.history.HistoryStore
import de.moeller.obd.history.HistoryType
import de.moeller.obd.obd.Dtc
import de.moeller.obd.obd.ObdService
import de.moeller.obd.obd.PidDef
import de.moeller.obd.obd.Pids
import de.moeller.obd.obd.Readiness
import de.moeller.obd.obd.VinInfo
import de.moeller.obd.renault.EcuScanResult
import de.moeller.obd.renault.RenaultDiag
import de.moeller.obd.renault.RenaultEcu
import de.moeller.obd.renault.RenaultEcus
import de.moeller.obd.transport.AdapterTarget
import de.moeller.obd.transport.BleTransport
import de.moeller.obd.transport.BluetoothClassicTransport
import de.moeller.obd.transport.DemoTransport
import de.moeller.obd.transport.ObdTransport
import de.moeller.obd.transport.TransportType
import de.moeller.obd.transport.WifiTransport
import de.moeller.obd.vehicle.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

sealed class ConnState {
    data object Disconnected : ConnState()
    data class Connecting(val step: String) : ConnState()
    data class Connected(val adapter: String, val elmVersion: String, val protocol: String) : ConnState()
    data class Failed(val message: String) : ConnState()
}

data class LiveSample(val value: Double?, val text: String?, val history: List<Float>, val ts: Long = 0L)

data class DdtReadResult(val request: String, val values: List<Pair<String, String>>, val error: String? = null)

/**
 * Mode-22-Kennungen des Motorsteuergeräts (OBDb): Temperaturen vor/nach DPF, Abgastemperatur,
 * Differenzdruck, Ruß, Regeneration, AGR, Abgasklappe, Abgasdurchfluss.
 */
private val RENAULT_EXHAUST = listOf(
    "222442", "222441", "22243B", "222542", "22242C", "222281", "2224A9", "2225A5", "222485",
    "222166", "22246D", "222407", "222408", "22256B", "2224E2"
)

/** Zentrale Sitzung: hält Verbindung, Ergebnisse und Live-Abfrage (überlebt Bildschirmwechsel). */
class ObdSession(
    private val context: Context,
    private val profiles: ProfileRepository,
    private val history: HistoryStore,
    private val ddt: DdtRepository
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<ConnState>(ConnState.Disconnected)
    val state: StateFlow<ConnState> = _state

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    private var transport: ObdTransport? = null
    private var lastTarget: AdapterTarget? = null
    /** Ereignisse der Live-Abfrage (z. B. Neuverbindung), landen mit in der Fahrtaufzeichnung. */
    /** Lange Abfrage (DID-Scan, Assistent) belegt den Bus – dann nicht neu verbinden. */
    @Volatile private var exclusive = false
    val events = java.util.concurrent.ConcurrentLinkedQueue<String>()
    var obd: ObdService? = null
        private set
    private var renault: RenaultDiag? = null
    private val busMutex = Mutex()

    // Ergebnisse
    val dtcs = MutableStateFlow<List<Dtc>?>(null)
    val dtcBusy = MutableStateFlow(false)
    val readiness = MutableStateFlow<Readiness?>(null)
    val vin = MutableStateFlow<VinInfo?>(null)
    val supported = MutableStateFlow<Set<Int>>(emptySet())
    val battery = MutableStateFlow<Double?>(null)
    val message = MutableStateFlow<String?>(null)

    // Renault-Steuergeräte
    val ecuResults = MutableStateFlow<Map<String, EcuScanResult>>(emptyMap())
    val ecuScanProgress = MutableStateFlow<String?>(null)
    val ecuBusy = MutableStateFlow(false)
    val ddtResults = MutableStateFlow<Map<String, DdtReadResult>>(emptyMap())

    // Live-Daten
    val live = MutableStateFlow<Map<String, LiveSample>>(emptyMap())
    val liveRunning = MutableStateFlow(false)
    private var liveJob: Job? = null

    val isDemo: Boolean get() = transport is DemoTransport

    private fun addLog(line: String) {
        val l = _log.value
        _log.value = (if (l.size > 400) l.drop(l.size - 400) else l) + line
    }

    fun connect(target: AdapterTarget) {
        if (_state.value is ConnState.Connecting) return
        disconnect()
        scope.launch {
            try {
                _state.value = ConnState.Connecting("Verbinde mit ${target.name} …")
                lastTarget = target
                val t = createTransport(target)
                transport = t
                t.connect()
                val elm = Elm327(t) { addLog(it) }
                elm.initialize { _state.value = ConnState.Connecting(it) }
                val service = ObdService(elm)
                obd = service
                renault = RenaultDiag(elm)
                _state.value = ConnState.Connected(t.description, elm.version, elm.protocol)
                if (target.type != TransportType.DEMO) profiles.updateActive { it.copy(adapter = target) }
                busMutex.withLock {
                    battery.value = elm.batteryVoltage()
                    supported.value = service.supportedPids()
                }
                readVin()
                readReadiness()
            } catch (e: Exception) {
                addLog("Fehler: ${e.message}")
                runCatching { transport?.close() }
                transport = null
                obd = null
                renault = null
                _state.value = ConnState.Failed(e.message ?: "Unbekannter Fehler")
            }
        }
    }

    private fun createTransport(target: AdapterTarget): ObdTransport = when (target.type) {
        TransportType.BLUETOOTH_CLASSIC -> BluetoothClassicTransport(context, target.address, target.name)
        TransportType.BLUETOOTH_LE -> BleTransport(context, target.address, target.name)
        TransportType.WIFI -> WifiTransport(context, target.address, target.port)
        TransportType.DEMO -> DemoTransport()
    }

    /** Adapter hängt: Verbindung komplett neu aufbauen, ohne die Live-Abfrage (und die Fahrt) zu beenden. */
    private suspend fun reconnect(): Boolean {
        val target = lastTarget ?: return false
        var t: ObdTransport? = null
        return try {
            busMutex.withLock {
                runCatching { transport?.close() }
                delay(2000)
                val neu = createTransport(target)
                t = neu
                transport = neu
                neu.connect()
                val elm = Elm327(neu) { addLog(it) }
                elm.initialize { }
                obd = ObdService(elm)
                renault = RenaultDiag(elm)
            }
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            runCatching { t?.close() }
            throw e
        } catch (e: Exception) {
            addLog("Neuverbindung fehlgeschlagen: ${e.message}")
            events.add("Neuverbindung fehlgeschlagen: ${e.message}")
            runCatching { t?.close() }
            false
        }
    }

    fun disconnect() {
        stopLive()
        runCatching { transport?.close() }
        transport = null
        obd = null
        renault = null
        if (_state.value !is ConnState.Failed) _state.value = ConnState.Disconnected
        dtcs.value = null
        readiness.value = null
        vin.value = null
        supported.value = emptySet()
        live.value = emptyMap()
        ecuResults.value = emptyMap()
        ddtResults.value = emptyMap()
    }

    // ---------------- OBD-Standard ----------------

    fun readDtcs() {
        val s = obd ?: return
        scope.launch {
            dtcBusy.value = true
            try {
                val list = busMutex.withLock { s.readDtcs() }
                dtcs.value = list
                history.add(
                    HistoryEntry(
                        profileId = profiles.active?.id, type = HistoryType.DTC_SCAN,
                        title = if (list.isEmpty()) "OBD: keine Fehler" else "OBD: ${list.size} Fehler",
                        lines = list.map { "${it.code} (${it.kind.label})" }
                    )
                )
            } catch (e: Exception) {
                message.value = "Fehlerspeicher konnte nicht gelesen werden: ${e.message}"
            } finally {
                dtcBusy.value = false
            }
        }
    }

    fun clearDtcs() {
        val s = obd ?: return
        scope.launch {
            dtcBusy.value = true
            try {
                val before = dtcs.value ?: busMutex.withLock { s.readDtcs() }
                val ok = busMutex.withLock { s.clearDtcs() }
                history.add(
                    HistoryEntry(
                        profileId = profiles.active?.id, type = HistoryType.DTC_CLEAR,
                        title = if (ok) "OBD-Fehlerspeicher gelöscht" else "OBD-Löschversuch (nicht bestätigt)",
                        lines = before.map { "${it.code} (${it.kind.label})" }.ifEmpty { listOf("Vorher keine Fehler gespeichert") }
                    )
                )
                message.value = if (ok) "Fehlerspeicher gelöscht. Die gelöschten Codes stehen in der Historie." else
                    "Löschen wurde nicht bestätigt. Motor aus, Zündung an und erneut versuchen."
                delay(500)
                dtcs.value = busMutex.withLock { s.readDtcs() }
                readiness.value = busMutex.withLock { s.readiness() }
            } catch (e: Exception) {
                message.value = "Löschen fehlgeschlagen: ${e.message}"
            } finally {
                dtcBusy.value = false
            }
        }
    }

    fun readReadiness() {
        val s = obd ?: return
        scope.launch { runCatching { readiness.value = busMutex.withLock { s.readiness() } } }
    }

    fun readVin() {
        val s = obd ?: return
        scope.launch {
            val v = runCatching { busMutex.withLock { s.readVin() } }.getOrNull() ?: return@launch
            vin.value = v
            val p = profiles.active
            // Demo-Fahrgestellnummer nie ins Profil übernehmen und eine früher übernommene ersetzen
            if (!isDemo && p != null && (p.vin.isBlank() || p.vin == "VF1FL000X56789012")) {
                profiles.save(p.copy(vin = v.vin))
                message.value = "Fahrgestellnummer ${v.vin} im Profil „${p.name}“ gespeichert."
            }
        }
    }

    // ---------------- Renault-Steuergeräte ----------------

    fun scanEcus() {
        val r = renault ?: return
        if (isDemo) { demoEcuScan(); return }
        scope.launch {
            ecuBusy.value = true
            val wasLive = liveRunning.value
            stopLive()
            try {
                val results = LinkedHashMap<String, EcuScanResult>()
                for (ecu in RenaultEcus.trafic3) {
                    ecuScanProgress.value = "Prüfe ${ecu.name} …"
                    val res = runCatching { busMutex.withLock { r.scan(ecu) } }
                        .getOrElse { EcuScanResult(ecu, false, error = it.message) }
                    results[ecu.code] = res
                    ecuResults.value = LinkedHashMap(results)
                }
                busMutex.withLock { obd?.elm?.resetTarget() }
                val found = results.values.filter { it.reachable }
                val withErrors = found.filter { it.dtcs.isNotEmpty() }
                history.add(
                    HistoryEntry(
                        profileId = profiles.active?.id, type = HistoryType.DTC_SCAN,
                        title = "Steuergeräte-Scan: ${found.size} gefunden, ${withErrors.sumOf { it.dtcs.size }} Fehler",
                        lines = withErrors.flatMap { res -> res.dtcs.map { "${res.ecu.shortName}: ${it.display} (${it.statusText})" } }
                            .ifEmpty { listOf("Keine Fehler in den gefundenen Steuergeräten") }
                    )
                )
            } finally {
                ecuScanProgress.value = null
                ecuBusy.value = false
                if (wasLive) restartLive()
            }
        }
    }

    fun rereadEcu(ecu: RenaultEcu) {
        val r = renault ?: return
        if (isDemo) return
        scope.launch {
            ecuBusy.value = true
            try {
                val res = busMutex.withLock { r.scan(ecu).also { obd?.elm?.resetTarget() } }
                ecuResults.value = ecuResults.value + (ecu.code to res)
            } finally {
                ecuBusy.value = false
            }
        }
    }

    fun clearEcu(ecu: RenaultEcu) {
        val r = renault ?: return
        val before = ecuResults.value[ecu.code]
        scope.launch {
            ecuBusy.value = true
            try {
                val ok = if (isDemo) true else busMutex.withLock { r.clearDtcs(ecu, before?.protocol) }
                history.add(
                    HistoryEntry(
                        profileId = profiles.active?.id, type = HistoryType.DTC_CLEAR,
                        title = (if (ok) "Fehler gelöscht: " else "Löschversuch (nicht bestätigt): ") + ecu.name,
                        lines = before?.dtcs?.map { "${it.display} – ${it.statusText}" }?.ifEmpty { null } ?: listOf("Vorher keine Fehler gespeichert")
                    )
                )
                message.value = if (ok) "${ecu.name}: Fehler gelöscht. Die gelöschten Codes stehen in der Historie."
                else "${ecu.name}: Löschen nicht bestätigt."
                if (isDemo) ecuResults.value = ecuResults.value + (ecu.code to (before ?: EcuScanResult(ecu, true)).copy(dtcs = emptyList()))
                else {
                    val res = busMutex.withLock { r.scan(ecu).also { obd?.elm?.resetTarget() } }
                    ecuResults.value = ecuResults.value + (ecu.code to res)
                }
            } finally {
                ecuBusy.value = false
            }
        }
    }

    private fun demoEcuScan() {
        scope.launch {
            ecuBusy.value = true
            val results = LinkedHashMap<String, EcuScanResult>()
            for (ecu in RenaultEcus.trafic3) {
                ecuScanProgress.value = "Prüfe ${ecu.name} …"
                delay(120)
                val present = ecu.code in setOf("7A", "01", "2C", "26", "51", "29", "0E", "58")
                val dtcs = when (ecu.code) {
                    "7A" -> listOf(
                        de.moeller.obd.renault.EcuDtc("P0401", 0x00, 0x09, "04 01 00 09"),
                        de.moeller.obd.renault.EcuDtc("P2463", 0x00, 0x08, "24 63 00 08")
                    )
                    "26" -> listOf(de.moeller.obd.renault.EcuDtc("B1028", 0x13, 0x08, "90 28 13 08"))
                    "0E" -> listOf(de.moeller.obd.renault.EcuDtc("C1A12", 0x11, 0x08, "5A 12 11 08"))
                    else -> emptyList()
                }
                results[ecu.code] = if (present) EcuScanResult(
                    ecu, true, de.moeller.obd.renault.DiagProtocol.UDS,
                    de.moeller.obd.renault.EcuIdent(partNumber = "2370${ecu.code}0000R", supplier = "DEMO", software = "1.0"),
                    dtcs
                ) else EcuScanResult(ecu, false)
                ecuResults.value = LinkedHashMap(results)
            }
            ecuScanProgress.value = null
            ecuBusy.value = false
        }
    }

    // ---------------- DID-Scanner ----------------

    val scanState = MutableStateFlow(de.moeller.obd.scan.ScanState())
    private var scanJob: Job? = null

    /** Fragt alle Kennungen der Bereiche ab und protokolliert positive Antworten. */
    fun scanDids(ecu: RenaultEcu, ranges: List<de.moeller.obd.scan.ScanRange>, store: de.moeller.obd.scan.DidScanStore) {
        val elm = obd?.elm ?: return
        if (scanState.value.running) return
        val cmds = ranges.flatMap { it.commands() }.distinct()
        scanState.value = de.moeller.obd.scan.ScanState(true, ecu.tx, 0, cmds.size)
        scanJob = scope.launch {
            val hits = LinkedHashMap<String, String>()
            var error: String? = null
            try {
                busMutex.withLock {
                    exclusive = true
                    elm.setTarget(ecu.tx, ecu.rx)
                    // Prüfen, ob das Steuergerät überhaupt antwortet
                    if (elm.request("3E00", 1500) == null && elm.request("3E01", 1500) == null) {
                        error = "Steuergerät antwortet nicht (nicht verbaut oder Zündung aus)."
                    } else {
                        var silent = 0
                        for ((i, c) in cmds.withIndex()) {
                            if (!isActive) break
                            val r = elm.request(c, 600)
                            if (r == null) { silent++ } else silent = 0
                            val positive = r != null && r.isNotEmpty() && r[0] == c.substring(0, 2).toInt(16) + 0x40
                            if (positive) hits[c] = DdtCodec.bytesToHex(r!!)
                            if (i % 8 == 0 || positive) scanState.value = scanState.value.copy(done = i + 1, current = c, hits = LinkedHashMap(hits))
                            // Sitzung wachhalten
                            if (i % 40 == 39) elm.request("3E00", 600)
                            if (silent >= 25) { error = "Verbindung zum Steuergerät verloren."; break }
                        }
                    }
                    elm.resetTarget()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                error = "Abgebrochen. Bisherige Antworten wurden gespeichert."
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { busMutex.withLock { elm.resetTarget() } } }
            } catch (e: Exception) {
                error = e.message ?: "Fehler"
                runCatching { busMutex.withLock { elm.resetTarget() } }
            } finally {
                exclusive = false
                if (hits.isNotEmpty()) store.add(de.moeller.obd.scan.DidScan(
                    System.currentTimeMillis(), System.currentTimeMillis(), profiles.active?.id, ecu.tx, ecu.name,
                    ranges.joinToString(", ") { it.label }, hits
                ))
                scanState.value = scanState.value.copy(running = false, hits = hits, error = error)
            }
        }
    }

    fun cancelScan() { scanJob?.cancel() }

    /**
     * Liest eine Liste von Kennungen aus einem Steuergerät (für den Assistenten).
     * Liefert die positiven Antworten (Anfrage → Hex) oder wirft eine Exception mit verständlichem Text.
     */
    suspend fun readDidList(ecu: RenaultEcu, cmds: List<String>, progress: (Int, Int) -> Unit): Map<String, String> {
        val elm = obd?.elm ?: throw IllegalStateException("Nicht mit dem Auto verbunden.")
        val hits = LinkedHashMap<String, String>()
        try {
            busMutex.withLock {
                exclusive = true
                elm.setTarget(ecu.tx, ecu.rx)
                if (elm.request("3E00", 1500) == null && elm.request("3E01", 1500) == null)
                    throw IllegalStateException("Dieses Steuergerät antwortet nicht. Ist die Zündung an?")
                var silent = 0
                for ((i, c) in cmds.withIndex()) {
                    val r = elm.request(c, 600)
                    if (r == null) silent++ else silent = 0
                    if (r != null && r.isNotEmpty() && r[0] == c.substring(0, 2).toInt(16) + 0x40) hits[c] = DdtCodec.bytesToHex(r)
                    if (i % 8 == 0) progress(i + 1, cmds.size)
                    if (i % 40 == 39) elm.request("3E00", 600)
                    if (silent >= 25) throw IllegalStateException("Die Verbindung zum Auto ist abgerissen. Bitte nochmal versuchen.")
                }
                progress(cmds.size, cmds.size)
                elm.resetTarget()
            }
        } catch (e: Exception) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { busMutex.withLock { elm.resetTarget() } } }
            throw e
        } finally {
            exclusive = false
        }
        return hits
    }

    // ---------------- DDT ----------------

    fun readDdt(fileId: String, request: DdtRequest) {
        val elm = obd?.elm ?: return
        val ecu = ddt.load(fileId) ?: return
        scope.launch {
            try {
                val resp = busMutex.withLock {
                    elm.setTarget(ecu.sendId, ecu.recvId)
                    val r = elm.request(request.sent, 4000)
                    elm.resetTarget()
                    r
                }
                val result = if (resp == null) DdtReadResult(request.name, emptyList(), "Keine Antwort")
                else if (resp.firstOrNull() == 0x7F) DdtReadResult(request.name, emptyList(), nrcText(resp.getOrElse(2) { 0 }))
                else DdtReadResult(request.name, request.received.mapNotNull { item ->
                    val d = ecu.data[item.name] ?: return@mapNotNull null
                    val v = DdtCodec.decode(resp, item, d, ecu.endian) ?: return@mapNotNull null
                    item.name to (v.text + if (d.unit.isNotBlank() && v.number != null && d.scaled) " ${d.unit}" else "")
                })
                ddtResults.value = ddtResults.value + ("$fileId/${request.name}" to result)
            } catch (e: Exception) {
                ddtResults.value = ddtResults.value + ("$fileId/${request.name}" to DdtReadResult(request.name, emptyList(), e.message))
            }
        }
    }

    /** Aktuellen Wert eines Codier-Parameters lesen (über die passende Leseanfrage). */
    suspend fun readCodingValue(fileId: String, write: DdtRequest, itemName: String): Result<String> {
        val elm = obd?.elm ?: return Result.failure(IllegalStateException("Nicht verbunden"))
        val ecu = ddt.load(fileId) ?: return Result.failure(IllegalStateException("DDT-Datei fehlt"))
        val readCmd = write.matchingReadCommand ?: return Result.failure(IllegalStateException("Keine passende Leseanfrage"))
        val item = write.sendItems.firstOrNull { it.name == itemName } ?: return Result.failure(IllegalStateException("Parameter fehlt"))
        val d = ecu.data[itemName] ?: return Result.failure(IllegalStateException("Datendefinition fehlt"))
        return runCatching {
            val resp = busMutex.withLock {
                elm.setTarget(ecu.sendId, ecu.recvId)
                val r = elm.request(readCmd, 4000)
                elm.resetTarget()
                r
            } ?: throw IllegalStateException("Keine Antwort")
            if (resp.firstOrNull() == 0x7F) throw IllegalStateException(nrcText(resp.getOrElse(2) { 0 }))
            DdtCodec.decode(resp, item, d, ecu.endian)?.text ?: throw IllegalStateException("Wert nicht dekodierbar")
        }
    }

    /**
     * Schreibt einen Codier-Parameter. Vorher wird der Originalzustand automatisch gelesen und
     * in der Historie gesichert, damit er per Knopfdruck wiederhergestellt werden kann.
     */
    suspend fun writeCoding(fileId: String, write: DdtRequest, itemName: String, newValue: String): Result<String> {
        val elm = obd?.elm ?: return Result.failure(IllegalStateException("Nicht verbunden"))
        val r = renault ?: return Result.failure(IllegalStateException("Nicht verbunden"))
        val ecu = ddt.load(fileId) ?: return Result.failure(IllegalStateException("DDT-Datei fehlt"))
        val readCmd = write.matchingReadCommand ?: return Result.failure(IllegalStateException("Keine passende Leseanfrage – Sicherung nicht möglich, Schreiben abgebrochen"))
        val item = write.sendItems.firstOrNull { it.name == itemName } ?: return Result.failure(IllegalStateException("Parameter fehlt"))
        val d = ecu.data[itemName] ?: return Result.failure(IllegalStateException("Datendefinition fehlt"))
        stopLive()
        return runCatching {
            busMutex.withLock {
                try {
                    elm.setTarget(ecu.sendId, ecu.recvId)
                    if (!r.startExtendedSession()) throw IllegalStateException("Steuergerät verweigert die Diagnosesitzung")
                    val original = elm.request(readCmd, 4000) ?: throw IllegalStateException("Originalwert konnte nicht gelesen werden")
                    if (original.firstOrNull() == 0x7F) throw IllegalStateException("Lesen verweigert: " + nrcText(original.getOrElse(2) { 0 }))
                    val sentLen = write.sent.length / 2
                    if (original.size < sentLen) throw IllegalStateException("Antwort zu kurz – Abbruch zur Sicherheit")
                    val template = (listOf(DdtCodec.hexToBytes(write.sent)[0]) + original.drop(1)).take(sentLen)
                    val oldText = DdtCodec.decode(original, item, d, ecu.endian)?.text ?: "?"
                    val newStream = DdtCodec.encode(template, item, d, newValue, ecu.endian)
                        ?: throw IllegalStateException("Ungültiger Wert oder nicht unterstütztes Format")
                    if (newStream == template) return@withLock "Wert ist bereits „$oldText“ – nichts geändert."
                    // Sicherung VOR dem Schreiben in die Historie
                    history.add(
                        HistoryEntry(
                            profileId = profiles.active?.id, type = HistoryType.CODING,
                            title = "${ecu.ecuName}: $itemName",
                            lines = listOf("$oldText → $newValue", "Original-Bytes: ${DdtCodec.bytesToHex(template)}"),
                            restore = JSONObject().put("fileId", fileId).put("sendId", ecu.sendId).put("recvId", ecu.recvId)
                                .put("write", DdtCodec.bytesToHex(template)).put("read", readCmd)
                                .put("label", "$itemName = $oldText")
                        )
                    )
                    val resp = elm.request(DdtCodec.bytesToHex(newStream), 6000) ?: throw IllegalStateException("Keine Antwort auf Schreibbefehl")
                    if (resp.firstOrNull() == 0x7F) throw IllegalStateException("Schreiben verweigert: " + nrcText(resp.getOrElse(2) { 0 }))
                    val check = elm.request(readCmd, 4000)
                    val nowText = check?.let { DdtCodec.decode(it, item, d, ecu.endian)?.text } ?: "?"
                    "Geschrieben. Steuergerät meldet jetzt: $nowText (vorher $oldText). Zündung einmal aus- und einschalten."
                } finally {
                    runCatching { r.endSession() }
                    elm.resetTarget()
                }
            }
        }
    }

    /** Stellt einen gesicherten Originalzustand einer Codierung wieder her. */
    suspend fun restoreCoding(entry: HistoryEntry): Result<String> {
        val elm = obd?.elm ?: return Result.failure(IllegalStateException("Nicht mit dem Auto verbunden"))
        val r = renault ?: return Result.failure(IllegalStateException("Nicht verbunden"))
        val o = entry.restore ?: return Result.failure(IllegalStateException("Keine Sicherung vorhanden"))
        return runCatching {
            busMutex.withLock {
                try {
                    elm.setTarget(o.getString("sendId"), o.getString("recvId"))
                    if (!r.startExtendedSession()) throw IllegalStateException("Steuergerät verweigert die Diagnosesitzung")
                    val resp = elm.request(o.getString("write"), 6000) ?: throw IllegalStateException("Keine Antwort")
                    if (resp.firstOrNull() == 0x7F) throw IllegalStateException("Verweigert: " + nrcText(resp.getOrElse(2) { 0 }))
                    history.markRestored(entry.id)
                    "Originalzustand wiederhergestellt (${o.optString("label")})."
                } finally {
                    runCatching { r.endSession() }
                    elm.resetTarget()
                }
            }
        }
    }

    fun nrcText(code: Int): String = when (code) {
        0x10 -> "allgemeine Ablehnung"
        0x11 -> "Dienst nicht unterstützt"
        0x12 -> "Unterfunktion nicht unterstützt"
        0x13 -> "falsche Länge"
        0x21 -> "Steuergerät beschäftigt, später erneut versuchen"
        0x22 -> "Bedingungen nicht erfüllt (z. B. Motor aus, Zündung an, Geschwindigkeit 0)"
        0x24 -> "falsche Reihenfolge"
        0x31 -> "Wert außerhalb des zulässigen Bereichs"
        0x33 -> "Sicherheitszugang verweigert (Freischaltung nötig)"
        0x35 -> "ungültiger Schlüssel"
        0x72 -> "Programmierfehler im Steuergerät"
        0x7E, 0x7F -> "in dieser Diagnosesitzung nicht erlaubt"
        else -> "Fehlercode %02X".format(code)
    }

    // ---------------- Live-Daten ----------------

    private var liveKeys: List<String> = emptyList()

    fun startLive(keys: List<String>) {
        stopLive()
        if (obd == null) return
        // Abgas-Werte, die das Fahrzeug unterstützt, immer mit aufnehmen (für die Fahrt-Übertragung)
        val sup = supported.value
        val exhaustKeys = Pids.exhaust.filter { sup.contains(it.pid) }.map { it.key }
        val extra = listOf("013C", "012C", "012D", "0123").filter { k -> sup.contains(k.substring(2).toInt(16)) }
        // Renault-eigene Abgaswerte aus dem Motorsteuergerät, die Standard-OBD nicht liefert
        val renaultKeys = if (isDemo) emptyList() else renaultExhaustKeys()
        liveKeys = (keys + exhaustKeys + extra + renaultKeys).distinct()
        val defs: List<PidDef> = liveKeys.mapNotNull { Pids.byKey(it) }
        // DDT-Werte nach (Datei, Anfrage) gruppieren
        val ddtGroups = liveKeys.mapNotNull { k -> LiveSources.parseDdt(k)?.let { k to it } }
            .groupBy({ it.second.first to it.second.second }, { it.first to it.second.third })
        if (defs.isEmpty() && ddtGroups.isEmpty()) return
        liveRunning.value = true
        liveJob = scope.launch {
            val failures = HashMap<String, Int>()
            var round = 0
            var lastOk = System.currentTimeMillis()
            var reconnecting = false
            // Hängt das Senden an den Adapter, löst nur das Schließen der Verbindung die Blockade
            launch {
                while (isActive) {
                    delay(3000)
                    if (exclusive) lastOk = System.currentTimeMillis()
                    if (!reconnecting && System.currentTimeMillis() - lastOk > 25_000) runCatching { transport?.close() }
                }
            }
            while (isActive) {
                round++
                if (System.currentTimeMillis() - lastOk > 12_000) {
                    events.add("Adapter antwortet nicht, verbinde neu. Zuletzt: " + _log.value.takeLast(8).joinToString(" ; "))
                    message.value = "Adapter antwortet nicht – verbinde neu …"
                    lastOk = System.currentTimeMillis()
                    reconnecting = true
                    val ok = reconnect()
                    reconnecting = false
                    if (ok) {
                        failures.clear()
                        events.add("Neu verbunden")
                        message.value = "Adapter neu verbunden."
                    }
                    // Neues Zeitfenster; bei Misserfolg folgt der nächste Versuch nach 12 s
                    lastOk = System.currentTimeMillis()
                }
                val s = obd ?: break
                val elm = s.elm
                // Wiederholt ausgefallene Werte nicht dauerhaft aufgeben, sondern alle 8 Runden erneut versuchen
                val retry = round % 8 == 0
                for (d in defs) {
                    if (!isActive) break
                    if ((failures[d.key] ?: 0) >= 3 && !retry) continue
                    val v = runCatching { busMutex.withLock { s.read(d) } }.getOrNull()
                    if (v == null) failures[d.key] = (failures[d.key] ?: 0) + 1 else {
                        failures[d.key] = 0
                        // Die Batteriespannung kommt vom Adapter selbst und sagt nichts über das Auto
                        if (d.key != Pids.battery.key || defs.size == 1) lastOk = System.currentTimeMillis()
                    }
                    push(d.key, v, null)
                }
                for ((fr, items) in ddtGroups) {
                    if (!isActive) break
                    val gk = fr.first + "/" + fr.second
                    if ((failures[gk] ?: 0) >= 3 && !retry) continue
                    val ecu = ddt.load(fr.first) ?: continue
                    val req = ecu.request(fr.second) ?: continue
                    val resp = runCatching {
                        busMutex.withLock {
                            elm.setTarget(ecu.sendId, ecu.recvId)
                            elm.request(req.sent, 3000)
                        }
                    }.getOrNull()
                    if (resp == null || resp.firstOrNull() == 0x7F) {
                        failures[gk] = (failures[gk] ?: 0) + 1
                        continue
                    }
                    failures[gk] = 0
                    lastOk = System.currentTimeMillis()
                    for ((key, itemName) in items) {
                        val item = req.received.firstOrNull { it.name == itemName } ?: continue
                        val dd = ecu.data[itemName] ?: continue
                        val v = DdtCodec.decode(resp, item, dd, ecu.endian)
                        push(key, v?.number, v?.text)
                    }
                }
                if (isDemo) delay(150)
                delay(20)
            }
        }
    }

    private fun renaultExhaustKeys(): List<String> {
        val file = "builtin_7E0.json"
        val ecu = ddt.load(file) ?: return emptyList()
        return RENAULT_EXHAUST.flatMap { cmd ->
            val req = ecu.requests.firstOrNull { it.sent == cmd } ?: return@flatMap emptyList<String>()
            req.received.map { LiveSources.ddtKey(file, req.name, it.name) }
        }
    }

    private fun push(key: String, v: Double?, text: String?) {
        val old = live.value[key]
        val hist = (old?.history ?: emptyList()) + (v?.toFloat() ?: old?.history?.lastOrNull() ?: 0f)
        // ts nur bei frisch gelesenem Wert aktualisieren, damit veraltete Werte erkennbar bleiben
        val fresh = v != null || text != null
        live.value = live.value + (key to LiveSample(v ?: old?.value, text ?: old?.text, hist.takeLast(240), if (fresh) System.currentTimeMillis() else (old?.ts ?: 0L)))
    }

    private fun restartLive() {
        if (liveKeys.isNotEmpty()) startLive(liveKeys)
    }

    fun stopLive() {
        liveJob?.cancel()
        liveJob = null
        liveRunning.value = false
    }
}
