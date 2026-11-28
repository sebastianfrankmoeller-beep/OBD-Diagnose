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

    private val _files = MutableStateFlow(loadIndex())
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
        _files.value = list.sortedWith(compareBy({ it.address }, { it.ecuName }))
        indexFile.writeText(JSONArray(_files.value.map {
            JSONObject().put("id", it.id).put("ecuName", it.ecuName).put("address", it.address)
                .put("sendId", it.sendId).put("recvId", it.recvId).put("protocol", it.protocol)
                .put("reads", it.reads).put("writes", it.writes)
        }).toString())
    }

    fun load(id: String): DdtEcu? {
        cache[id]?.let { return it }
        val f = File(dir, id)
        if (!f.exists()) return null
        return runCatching { DdtParser.parse(id, f.readText()) }.getOrNull()?.also { cache[id] = it }
    }

    fun delete(id: String) {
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
}
