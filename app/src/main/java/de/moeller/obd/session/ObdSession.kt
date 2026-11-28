package de.moeller.obd.session

import android.content.Context
import de.moeller.obd.elm.Elm327
import de.moeller.obd.obd.Dtc
import de.moeller.obd.obd.ObdService
import de.moeller.obd.obd.PidDef
import de.moeller.obd.obd.Pids
import de.moeller.obd.obd.Readiness
import de.moeller.obd.obd.VinInfo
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

sealed class ConnState {
    data object Disconnected : ConnState()
    data class Connecting(val step: String) : ConnState()
    data class Connected(val adapter: String, val elmVersion: String, val protocol: String) : ConnState()
    data class Failed(val message: String) : ConnState()
}

data class LiveSample(val value: Double?, val history: List<Float>)

/** Zentrale Sitzung: hält Verbindung, Ergebnisse und Live-Abfrage (überlebt Bildschirmwechsel). */
class ObdSession(private val context: Context, private val profiles: ProfileRepository) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<ConnState>(ConnState.Disconnected)
    val state: StateFlow<ConnState> = _state

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    private var transport: ObdTransport? = null
    var obd: ObdService? = null
        private set

    // Ergebnisse
    val dtcs = MutableStateFlow<List<Dtc>?>(null)
    val dtcBusy = MutableStateFlow(false)
    val readiness = MutableStateFlow<Readiness?>(null)
    val vin = MutableStateFlow<VinInfo?>(null)
    val supported = MutableStateFlow<Set<Int>>(emptySet())
    val battery = MutableStateFlow<Double?>(null)
    val message = MutableStateFlow<String?>(null)

    // Live-Daten
    val live = MutableStateFlow<Map<String, LiveSample>>(emptyMap())
    val liveRunning = MutableStateFlow(false)
    private var liveJob: Job? = null

    private fun addLog(line: String) {
        val l = _log.value
        _log.value = (if (l.size > 300) l.drop(l.size - 300) else l) + line
    }

    fun connect(target: AdapterTarget) {
        if (_state.value is ConnState.Connecting) return
        disconnect()
        scope.launch {
            try {
                _state.value = ConnState.Connecting("Verbinde mit ${target.name} …")
                val t = when (target.type) {
                    TransportType.BLUETOOTH_CLASSIC -> BluetoothClassicTransport(context, target.address, target.name)
                    TransportType.BLUETOOTH_LE -> BleTransport(context, target.address, target.name)
                    TransportType.WIFI -> WifiTransport(context, target.address, target.port)
                    TransportType.DEMO -> DemoTransport()
                }
                transport = t
                t.connect()
                val elm = Elm327(t) { addLog(it) }
                elm.initialize { _state.value = ConnState.Connecting(it) }
                val service = ObdService(elm)
                obd = service
                _state.value = ConnState.Connected(t.description, elm.version, elm.protocol)
                if (target.type != TransportType.DEMO) profiles.updateActive { it.copy(adapter = target) }
                // Basisdaten direkt nach dem Verbinden lesen
                battery.value = elm.batteryVoltage()
                supported.value = service.supportedPids()
                readVin()
                readReadiness()
            } catch (e: Exception) {
                addLog("Fehler: ${e.message}")
                runCatching { transport?.close() }
                transport = null
                obd = null
                _state.value = ConnState.Failed(e.message ?: "Unbekannter Fehler")
            }
        }
    }

    fun disconnect() {
        stopLive()
        runCatching { transport?.close() }
        transport = null
        obd = null
        if (_state.value !is ConnState.Failed) _state.value = ConnState.Disconnected
        dtcs.value = null
        readiness.value = null
        vin.value = null
        supported.value = emptySet()
        live.value = emptyMap()
    }

    fun readDtcs() {
        val s = obd ?: return
        scope.launch {
            dtcBusy.value = true
            try {
                val list = s.readDtcs()
                dtcs.value = list
                profiles.active?.let { profiles.addScan(it.id, list) }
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
                val ok = s.clearDtcs()
                message.value = if (ok) "Fehlerspeicher gelöscht." else
                    "Löschen wurde nicht bestätigt. Motor aus, Zündung an und erneut versuchen."
                delay(500)
                dtcs.value = s.readDtcs()
                readiness.value = s.readiness()
            } catch (e: Exception) {
                message.value = "Löschen fehlgeschlagen: ${e.message}"
            } finally {
                dtcBusy.value = false
            }
        }
    }

    fun readReadiness() {
        val s = obd ?: return
        scope.launch { runCatching { readiness.value = s.readiness() } }
    }

    fun readVin() {
        val s = obd ?: return
        scope.launch {
            val v = runCatching { s.readVin() }.getOrNull() ?: return@launch
            vin.value = v
            val p = profiles.active
            if (p != null && p.vin.isBlank()) {
                profiles.save(p.copy(vin = v.vin))
                message.value = "Fahrgestellnummer ${v.vin} im Profil „${p.name}“ gespeichert."
            }
        }
    }

    fun startLive(keys: List<String>) {
        stopLive()
        val s = obd ?: return
        val defs: List<PidDef> = keys.mapNotNull { Pids.byKey(it) }
        if (defs.isEmpty()) return
        liveRunning.value = true
        liveJob = scope.launch {
            val failures = HashMap<String, Int>()
            while (isActive) {
                for (d in defs) {
                    if (!isActive) break
                    if ((failures[d.key] ?: 0) >= 3) continue  // dauerhaft nicht verfügbar
                    val v = runCatching { s.read(d) }.getOrNull()
                    if (v == null) failures[d.key] = (failures[d.key] ?: 0) + 1 else failures[d.key] = 0
                    val old = live.value[d.key]
                    val hist = (old?.history ?: emptyList()) + (v?.toFloat() ?: old?.history?.lastOrNull() ?: 0f)
                    live.value = live.value + (d.key to LiveSample(v ?: old?.value, hist.takeLast(240)))
                }
                if (transport is DemoTransport) delay(150)
            }
        }
    }

    fun stopLive() {
        liveJob?.cancel()
        liveJob = null
        liveRunning.value = false
    }
}
