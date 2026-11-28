package de.moeller.obd.scan

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Ein gespeicherter DID-Scan eines Steuergeräts: Anfrage (z. B. 222005) → Antwort-Hex. */
data class DidScan(
    val id: Long,
    val time: Long,
    val profileId: String?,
    val tx: String,
    val ecuName: String,
    val range: String,
    val hits: Map<String, String>,
    val note: String = ""
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("time", time).put("profileId", profileId ?: "")
        .put("tx", tx).put("ecuName", ecuName).put("range", range).put("note", note)
        .put("hits", JSONObject().apply { hits.forEach { (k, v) -> put(k, v) } })

    companion object {
        fun fromJson(o: JSONObject): DidScan {
            val h = o.optJSONObject("hits") ?: JSONObject()
            val m = LinkedHashMap<String, String>()
            for (k in h.keys()) m[k] = h.getString(k)
            return DidScan(o.getLong("id"), o.getLong("time"), o.optString("profileId").ifBlank { null },
                o.getString("tx"), o.optString("ecuName"), o.optString("range"), m, o.optString("note"))
        }
    }
}

/** Ein Scan-Bereich: Dienst (21 oder 22) und Kennungen von–bis. */
data class ScanRange(val label: String, val service: String, val from: Int, val to: Int) {
    val count get() = to - from + 1
    fun commands(): List<String> = (from..to).map { id ->
        service + if (service == "21") "%02X".format(id) else "%04X".format(id)
    }

    companion object {
        val presets = listOf(
            ScanRange("Kennungen F100–F1FF", "22", 0xF100, 0xF1FF),
            ScanRange("Renault 2000–20FF", "22", 0x2000, 0x20FF),
            ScanRange("Renault 2100–22FF", "22", 0x2100, 0x22FF),
            ScanRange("Renault 2300–25FF", "22", 0x2300, 0x25FF),
            ScanRange("Renault 2600–2FFF", "22", 0x2600, 0x2FFF),
            ScanRange("3000–30FF", "22", 0x3000, 0x30FF),
            ScanRange("0100–03FF", "22", 0x0100, 0x03FF),
            ScanRange("4000–4CFF", "22", 0x4000, 0x4CFF),
            ScanRange("6000–63FF", "22", 0x6000, 0x63FF),
            ScanRange("KWP-Blöcke 21 00–FF", "21", 0x00, 0xFF)
        )
    }
}

data class ScanState(
    val running: Boolean = false,
    val tx: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val current: String = "",
    val hits: Map<String, String> = emptyMap(),
    val error: String? = null
)

class DidScanStore(context: Context) {
    private val file = File(context.filesDir, "didscans.json")
    private val _scans = MutableStateFlow(load())
    val scans: StateFlow<List<DidScan>> = _scans

    private fun load(): List<DidScan> = runCatching {
        val a = JSONArray(file.readText()); (0 until a.length()).map { DidScan.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun save(list: List<DidScan>) {
        _scans.value = list.sortedByDescending { it.time }.take(100)
        file.writeText(JSONArray(_scans.value.map { it.toJson() }).toString())
    }

    fun add(s: DidScan) = save(_scans.value + s)
    fun delete(id: Long) = save(_scans.value.filterNot { it.id == id })
    fun forEcu(tx: String) = _scans.value.filter { it.tx.equals(tx, true) }

    /** Vergleich zweier Scans: Kennung → (alt, neu); null bedeutet „nicht vorhanden“. */
    fun diff(old: DidScan, new: DidScan): List<Triple<String, String?, String?>> {
        val keys = (old.hits.keys + new.hits.keys).toSortedSet()
        return keys.mapNotNull { k ->
            val a = old.hits[k]; val b = new.hits[k]
            if (a == b) null else Triple(k, a, b)
        }
    }

    fun exportText(s: DidScan): String = buildString {
        appendLine("OBD-Diagnose DID-Scan")
        appendLine("Steuergerät: ${s.ecuName} (CAN ${s.tx})")
        appendLine("Bereich: ${s.range}")
        appendLine("Zeit: ${java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.GERMANY).format(java.util.Date(s.time))}")
        if (s.note.isNotBlank()) appendLine("Notiz: ${s.note}")
        appendLine("Antworten: ${s.hits.size}")
        for ((k, v) in s.hits) appendLine("$k = $v")
    }
}
