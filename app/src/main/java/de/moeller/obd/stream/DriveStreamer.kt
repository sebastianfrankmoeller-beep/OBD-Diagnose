package de.moeller.obd.stream

import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.core.content.ContextCompat
import de.moeller.obd.App
import de.moeller.obd.session.LiveSources
import de.moeller.obd.session.ObdSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Zeichnet die Live-Werte während der Fahrt alle 2 Sekunden auf und lädt sie alle ca. 15 Sekunden
 * als Datei in ein privates GitHub-Repository (drives/<Fahrt>/<Nummer>.jsonl). Zusätzlich liegt jede Fahrt
 * als Sicherung lokal auf dem Handy. Schlägt der Upload fehl (Funkloch), werden die Blöcke nachgeholt.
 */
class DriveStreamer(
    private val context: Context,
    private val session: ObdSession,
    val store: StreamSettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val status = MutableStateFlow(StreamStatus())
    val testResult = MutableStateFlow<String?>(null)

    private class Chunk(val path: String, val bytes: ByteArray)

    private val queue = ArrayDeque<Chunk>()
    private val lock = Any()
    private val uploading = AtomicBoolean(false)

    private var driveId: String? = null
    private var sampler: Job? = null
    private var endJob: Job? = null
    private var seq = 0
    private val announced = HashSet<String>()
    private val buffer = StringBuilder()
    private var lastFlush = 0L
    private var localFile: File? = null
    private var repoChecked = false

    /** Beobachtet, ob die Live-Abfrage läuft, und startet/beendet daraufhin eine Fahrt. */
    fun attach() {
        scope.launch {
            session.liveRunning.collect { running ->
                val s = store.state.value
                if (running && s.enabled && s.configured) {
                    endJob?.cancel(); endJob = null
                    if (driveId == null) startDrive()
                } else if (!running && driveId != null) {
                    endJob?.cancel()
                    // Kurze Pausen (z. B. Seitenwechsel im Dashboard) beenden die Fahrt nicht
                    endJob = scope.launch { delay(20_000); endDrive() }
                }
            }
        }
    }

    private fun startDrive() {
        val id = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.GERMANY).format(Date())
        synchronized(lock) {
            driveId = id; seq = 0; announced.clear(); buffer.setLength(0)
            lastFlush = System.currentTimeMillis()
            localFile = File(File(context.filesDir, "drives").apply { mkdirs() }, "$id.jsonl")
        }
        status.value = StreamStatus(active = true, driveId = id, pending = synchronized(lock) { queue.size })
        startService()
        val prof = App.instance.profiles.active
        val start = JSONObject().put("start", System.currentTimeMillis())
            .put("vehicle", prof?.describe() ?: "")
            .put("vin", prof?.vin ?: "")
            .put("dtcs", JSONArray((session.dtcs.value ?: emptyList()).map { it.code }))
        session.events.clear()
        append(start.toString())
        sampler = scope.launch { sampleLoop() }
    }

    private suspend fun sampleLoop() {
        while (currentCoroutineContext().isActive) {
            delay(2000)
            if (!store.state.value.enabled) { scope.launch { endDrive() }; return }
            if (session.liveRunning.value) {
                val vals = JSONObject()
                val meta = JSONObject()
                val now = System.currentTimeMillis()
                var stale = 0
                for ((k, s) in session.live.value) {
                    val v = s.value ?: continue
                    // Nur frisch gelesene Werte aufzeichnen, keine eingefrorenen
                    if (now - s.ts > 8_000) { stale++; continue }
                    vals.put(k, Math.round(v * 1000.0) / 1000.0)
                    if (announced.add(k)) {
                        val m = LiveSources.meta(k, App.instance.ddt)
                        meta.put(k, JSONObject().put("name", m?.name ?: k).put("unit", m?.unit ?: "").put("group", m?.group ?: ""))
                    }
                }
                if (vals.length() > 0) {
                    val line = JSONObject().put("t", now).put("v", vals)
                    if (meta.length() > 0) line.put("meta", meta)
                    if (stale > 0) line.put("stale", stale)
                    append(line.toString())
                } else if (stale > 0) {
                    append(JSONObject().put("t", now).put("warn", "keine neuen Werte vom Adapter").toString())
                }
            }
            while (true) {
                val e = session.events.poll() ?: break
                append(JSONObject().put("t", System.currentTimeMillis()).put("event", e).toString())
            }
            flush(force = false)
        }
    }

    private fun append(line: String) {
        synchronized(lock) {
            buffer.append(line).append('\n')
            runCatching { localFile?.appendText(line + "\n") }
        }
    }

    private fun flush(force: Boolean) {
        val id = driveId ?: return
        synchronized(lock) {
            val due = System.currentTimeMillis() - lastFlush >= 15_000
            if (buffer.isNotEmpty() && (due || force)) {
                queue.addLast(Chunk("drives/$id/${"%05d".format(seq++)}.jsonl", buffer.toString().toByteArray()))
                buffer.setLength(0)
                lastFlush = System.currentTimeMillis()
                while (queue.size > 600) queue.removeFirst()
            }
        }
        uploadPending()
    }

    private fun endDrive() {
        if (driveId == null) return
        sampler?.cancel(); sampler = null
        append(JSONObject().put("end", System.currentTimeMillis()).toString())
        flush(force = true)
        driveId = null
        status.value = status.value.copy(active = false)
        stopService()
    }

    private fun uploadPending() {
        if (!uploading.compareAndSet(false, true)) return
        scope.launch {
            try {
                while (true) {
                    val c = synchronized(lock) { queue.firstOrNull() } ?: break
                    val r = put(c.path, c.bytes, "Fahrdaten ${c.path}")
                    if (r.isSuccess) {
                        synchronized(lock) { queue.removeFirstOrNull() }
                        status.value = status.value.copy(uploaded = status.value.uploaded + 1, lastOk = System.currentTimeMillis(), error = null)
                    } else {
                        status.value = status.value.copy(error = r.exceptionOrNull()?.message ?: "Upload fehlgeschlagen")
                        break
                    }
                }
            } finally {
                status.value = status.value.copy(pending = synchronized(lock) { queue.size })
                uploading.set(false)
            }
        }
    }

    /** Schreibt eine kleine Testdatei ins Ziel-Repository (legt es bei Bedarf privat an). */
    fun test() {
        testResult.value = "Teste …"
        scope.launch {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.GERMANY).format(Date())
            val r = put("drives/_test/$stamp.txt", "Verbindungstest $stamp".toByteArray(), "Verbindungstest")
            testResult.value = if (r.isSuccess) "Verbindung klappt. Die Fahrdaten landen in ${store.state.value.repo}."
            else "Fehlgeschlagen: ${r.exceptionOrNull()?.message}"
        }
    }

    private fun startService() {
        runCatching { ContextCompat.startForegroundService(context, Intent(context, StreamService::class.java)) }
    }

    private fun stopService() {
        runCatching { context.stopService(Intent(context, StreamService::class.java)) }
    }

    // ---------------- GitHub ----------------

    private fun put(path: String, bytes: ByteArray, message: String): Result<Unit> = runCatching {
        val s = store.state.value
        if (!s.configured) error("Repository oder Token fehlt")
        var (code, body) = request(s, "PUT", "https://api.github.com/repos/${s.repo}/contents/$path",
            JSONObject().put("message", message).put("content", Base64.encodeToString(bytes, Base64.NO_WRAP)))
        if (code == 404 && !repoChecked) {
            repoChecked = true
            createRepo(s)
            val again = request(s, "PUT", "https://api.github.com/repos/${s.repo}/contents/$path",
                JSONObject().put("message", message).put("content", Base64.encodeToString(bytes, Base64.NO_WRAP)))
            code = again.first; body = again.second
        }
        when (code) {
            200, 201, 422 -> Unit // 422: Datei existiert schon (Wiederholung) – okay
            401 -> error("Token ungültig oder abgelaufen (401)")
            403 -> error("Token darf nicht schreiben oder Limit erreicht (403)")
            404 -> error("Repository nicht gefunden (404) – Name prüfen")
            else -> error("GitHub antwortet $code ${body.take(120)}")
        }
    }

    private fun createRepo(s: StreamSettings) {
        val name = s.repo.substringAfter('/')
        request(s, "POST", "https://api.github.com/user/repos",
            JSONObject().put("name", name).put("private", true).put("auto_init", true)
                .put("description", "Fahrdaten aus der App OBD-Diagnose"))
    }

    private fun request(s: StreamSettings, method: String, url: String, body: JSONObject): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer ${s.token}")
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            c.setRequestProperty("User-Agent", "OBD-Diagnose")
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = runCatching { (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.readText() ?: "" }.getOrDefault("")
            return code to text
        } finally {
            c.disconnect()
        }
    }
}
