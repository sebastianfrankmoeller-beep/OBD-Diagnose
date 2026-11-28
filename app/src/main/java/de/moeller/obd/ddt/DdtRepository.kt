package de.moeller.obd.ddt

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

data class DdtFileInfo(
    val id: String,
    val ecuName: String,
    val address: String,
    val sendId: String,
    val recvId: String,
    val protocol: String,
    val reads: Int,
    val writes: Int
)

/** Eintrag aus der db.json einer DDT4All-ecu.zip. */
data class DdtZipEntry(
    val href: String,
    val ecuName: String,
    val group: String,
    val address: String,
    val protocol: String,
    val projects: List<String>
)

/**
 * Verwaltet importierte DDT-Dateien. Die Renault-Datenbank (DDT2000 / ecu.zip) wird nicht mit der
 * App ausgeliefert, sondern vom Nutzer selbst vom Handy importiert.
 */
class DdtRepository(private val context: Context) {
    private val dir = File(context.filesDir, "ddt").apply { mkdirs() }
    private val indexFile = File(dir, "index.json")
    private val cache = HashMap<String, DdtEcu>()

    /** Eingebauter Trafic-Datensatz (aus OBDb, CC BY-SA 4.0), liegt in assets/builtin. */
    private val builtins: List<DdtFileInfo> = runCatching {
        val arr = JSONArray(context.assets.open("builtin/index.json").use { it.readBytes().toString(Charsets.UTF_8) })
        (0 until arr.length()).map { arr.getJSONObject(it) }.map {
            DdtFileInfo(it.getString("id"), it.optString("ecuName"), it.optString("address"), it.optString("sendId"),
                it.optString("recvId"), it.optString("protocol"), it.optInt("reads"), it.optInt("writes"))
        }
    }.getOrDefault(emptyList())

    fun isBuiltin(id: String) = id.startsWith("builtin_")

    private val _files = MutableStateFlow(builtins + loadIndex())
    val files: StateFlow<List<DdtFileInfo>> = _files

    private fun loadIndex(): List<DdtFileInfo> = runCatching {
        val arr = JSONArray(indexFile.readText())
        (0 until arr.length()).map { arr.getJSONObject(it) }.map {
            DdtFileInfo(
                it.getString("id"), it.optString("ecuName"), it.optString("address"), it.optString("sendId"),
                it.optString("recvId"), it.optString("protocol"), it.optInt("reads"), it.optInt("writes")
            )
        }
    }.getOrDefault(emptyList())

    private fun saveIndex(list: List<DdtFileInfo>) {
        val imported = list.filterNot { isBuiltin(it.id) }.sortedWith(compareBy({ it.address }, { it.ecuName }))
        _files.value = builtins + imported
        indexFile.writeText(JSONArray(imported.map {
            JSONObject().put("id", it.id).put("ecuName", it.ecuName).put("address", it.address)
                .put("sendId", it.sendId).put("recvId", it.recvId).put("protocol", it.protocol)
                .put("reads", it.reads).put("writes", it.writes)
        }).toString())
    }

    fun load(id: String): DdtEcu? {
        cache[id]?.let { return it }
        if (isBuiltin(id)) return runCatching {
            DdtParser.parse(id, context.assets.open("builtin/$id").use { it.readBytes().toString(Charsets.UTF_8) })
        }.getOrNull()?.also { cache[id] = it }
        val f = File(dir, id)
        if (!f.exists()) return null
        return runCatching { DdtParser.parse(id, f.readText()) }.getOrNull()?.also { cache[id] = it }
    }

    fun delete(id: String) {
        if (isBuiltin(id)) return
        File(dir, id).delete()
        cache.remove(id)
        saveIndex(_files.value.filterNot { it.id == id })
    }

    /** Dateien, die zu einer Sende-ID (z. B. 745 = UCH) passen. */
    fun forEcu(tx: String): List<DdtFileInfo> = _files.value.filter { it.sendId.equals(tx, ignoreCase = true) }

    private fun store(name: String, text: String, addressHint: String = ""): DdtFileInfo {
        val safe = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
        val ecu = DdtParser.parse(safe, text)
        File(dir, safe).writeText(text)
        cache[safe] = ecu
        val info = DdtFileInfo(
            safe, ecu.ecuName, ecu.address.ifEmpty { addressHint }, ecu.sendId, ecu.recvId, ecu.protocol,
            ecu.readRequests.size, ecu.writeRequests.size
        )
        saveIndex(_files.value.filterNot { it.id == safe } + info)
        return info
    }

    fun displayName(uri: Uri): String {
        if (uri.scheme == "file") return uri.lastPathSegment ?: "datei"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: "datei"
        }
        return uri.lastPathSegment ?: "datei"
    }

    /** Importiert eine einzelne XML- oder JSON-Datei. */
    suspend fun importSingle(uri: Uri): DdtFileInfo = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalStateException("Datei kann nicht gelesen werden")
        store(name, text)
    }

    /** Liest die db.json aus einer ecu.zip (DDT4All). */
    suspend fun readZipIndex(uri: Uri): List<DdtZipEntry> = withContext(Dispatchers.IO) {
        val result = mutableListOf<DdtZipEntry>()
        context.contentResolver.openInputStream(uri)?.use { ins ->
            ZipInputStream(ins.buffered()).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    if (e.name.substringAfterLast('/') == "db.json") {
                        val o = JSONObject(zip.readBytes().toString(Charsets.UTF_8))
                        for (href in o.keys()) {
                            val t = o.getJSONObject(href)
                            val pr = t.optJSONArray("projects")
                            result += DdtZipEntry(
                                href, t.optString("ecuname"), t.optString("group"), t.optString("address"),
                                t.optString("protocol"),
                                pr?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
                            )
                        }
                        break
                    }
                    e = zip.nextEntry
                }
            }
        }
        if (result.isEmpty()) throw IllegalStateException("Keine db.json in der ZIP-Datei gefunden (keine DDT4All-ecu.zip?)")
        result
    }

    /** Importiert die gewählten Einträge aus einer ecu.zip. */
    suspend fun importFromZip(uri: Uri, entries: List<DdtZipEntry>, progress: (Int) -> Unit): Int = withContext(Dispatchers.IO) {
        val wanted = entries.associateBy { it.href.substringAfterLast('/') }
        var count = 0
        context.contentResolver.openInputStream(uri)?.use { ins ->
            ZipInputStream(ins.buffered()).use { zip ->
                var e = zip.nextEntry
                while (e != null && count < wanted.size) {
                    val base = e.name.substringAfterLast('/')
                    val w = wanted[base]
                    if (w != null) {
                        runCatching { store(base, zip.readBytes().toString(Charsets.UTF_8), w.address) }
                            .onSuccess { count++; progress(count) }
                    }
                    e = zip.nextEntry
                }
            }
        }
        count
    }

    /** Zuletzt verwendeter Download-Link (für „Aktualisieren"). */
    var lastUrl: String
        get() = context.getSharedPreferences("ddt", Context.MODE_PRIVATE).getString("url", "") ?: ""
        set(v) { context.getSharedPreferences("ddt", Context.MODE_PRIVATE).edit().putString("url", v).apply() }

    /** Wandelt Teilen-Links von Google Drive / Dropbox / OneDrive in direkte Download-Links um. */
    fun directLink(raw: String): String {
        val u = raw.trim()
        Regex("drive\\.google\\.com/(?:file/d/|open\\?id=|uc\\?id=)([\\w-]+)").find(u)?.let {
            return "https://drive.usercontent.google.com/download?id=${it.groupValues[1]}&export=download&confirm=t"
        }
        if ("dropbox.com" in u) return u.replace("dl=0", "dl=1").let { if ("dl=1" in it) it else it + (if ("?" in it) "&" else "?") + "dl=1" }
        if ("1drv.ms" in u || "onedrive.live.com" in u) return if ("download=1" in u) u else u + (if ("?" in u) "&" else "?") + "download=1"
        return u
    }

    /** Lädt eine Datei (ecu.zip, XML oder JSON) aus dem Internet in den Cache. */
    suspend fun download(rawUrl: String, progress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
        var url = URL(directLink(rawUrl))
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20000; readTimeout = 60000
                setRequestProperty("User-Agent", "OBD-Diagnose")
            }
            val code = conn.responseCode
            if (code in 300..399 && hops < 8) {
                val loc = conn.getHeaderField("Location") ?: break
                url = URL(url, loc); hops++; conn.disconnect(); continue
            }
            if (code !in 200..299) throw IllegalStateException("Server antwortet mit HTTP $code")
            break
        }
        val total = conn.contentLengthLong
        val type = conn.contentType ?: ""
        val name = url.path.substringAfterLast('/').ifBlank { "download" }
        val ext = when {
            name.endsWith(".zip", true) || "zip" in type -> ".zip"
            name.endsWith(".json", true) || "json" in type -> ".json"
            name.endsWith(".xml", true) || "xml" in type -> ".xml"
            else -> ""
        }
        val dir = File(context.cacheDir, "ddt_download").apply { deleteRecursively(); mkdirs() }
        val tmp = File(dir, "download.bin")
        conn.inputStream.use { inp ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024); var done = 0L; var last = 0L
                while (true) {
                    val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    if (done - last > 256 * 1024) { progress(done, total); last = done }
                }
                progress(done, total)
            }
        }
        conn.disconnect()
        // Typ am Inhalt erkennen, falls Name/Content-Type nichts sagen
        val head = tmp.inputStream().use { val b = ByteArray(64); val n = it.read(b); String(b, 0, maxOf(n, 0), Charsets.ISO_8859_1) }
        val finalExt = when {
            head.startsWith("PK") -> ".zip"
            ext.isNotEmpty() -> ext
            head.trimStart().startsWith("{") -> ".json"
            head.trimStart().startsWith("<") -> if (head.contains("<html", true) || head.contains("<!DOCTYPE html", true))
                throw IllegalStateException("Der Link liefert eine Webseite statt der Datei. Bitte einen direkten Download-Link verwenden.") else ".xml"
            else -> throw IllegalStateException("Unbekanntes Dateiformat")
        }
        val target = File(dir, "ddt_import$finalExt")
        tmp.renameTo(target)
        target
    }

    /** Vorauswahl der Trafic-III-Steuergeräte (Projekt X82, CAN/UDS) aus der ecu.zip. */
    fun traficSelection(entries: List<DdtZipEntry>, codes: Set<String>): List<DdtZipEntry> {
        val x82 = entries.filter { e -> e.projects.any { it.startsWith("X82") } && !e.protocol.contains("KWP", true) }
        val byCode = x82.filter { it.address in codes }
        return byCode.ifEmpty { x82 }
    }
}
