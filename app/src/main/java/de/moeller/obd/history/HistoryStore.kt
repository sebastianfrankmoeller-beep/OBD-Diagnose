package de.moeller.obd.history

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class HistoryType(val label: String, val restorable: Boolean) {
    DTC_SCAN("Fehler ausgelesen", false),
    DTC_CLEAR("Fehler gelöscht", false),
    CODING("Codierung geändert", true),
    SETTINGS("Design geändert", true),
    DASHBOARD("Live-Ansicht geändert", true),
    PROFILE("Fahrzeug geändert", true)
}

data class HistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val time: Long = System.currentTimeMillis(),
    val profileId: String?,
    val type: HistoryType,
    val title: String,
    /** Zeilen zur Anzeige, z. B. Fehlercodes oder "alt → neu". */
    val lines: List<String> = emptyList(),
    /** Daten zum Wiederherstellen des Originalzustands. */
    val restore: JSONObject? = null,
    val restored: Boolean = false,
    val restoredAt: Long? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("time", time); put("profileId", profileId ?: JSONObject.NULL)
        put("type", type.name); put("title", title); put("lines", JSONArray(lines))
        if (restore != null) put("restore", restore)
        put("restored", restored); put("restoredAt", restoredAt ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(o: JSONObject) = HistoryEntry(
            id = o.getString("id"),
            time = o.getLong("time"),
            profileId = if (o.isNull("profileId")) null else o.getString("profileId"),
            type = runCatching { HistoryType.valueOf(o.getString("type")) }.getOrDefault(HistoryType.DTC_SCAN),
            title = o.optString("title"),
            lines = o.optJSONArray("lines")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            restore = o.optJSONObject("restore"),
            restored = o.optBoolean("restored", false),
            restoredAt = if (o.isNull("restoredAt")) null else o.optLong("restoredAt")
        )
    }
}

/**
 * Dauerhafte, offline einsehbare Historie aller Fehlerauslesungen, Löschungen und Änderungen.
 * Gespeichert als JSON-Datei im App-Speicher (bleibt auch ohne Verbindung zum Auto erhalten).
 */
class HistoryStore(context: Context) {
    private val file = File(context.filesDir, "history.json")
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<HistoryEntry>> = _entries

    private fun load(): List<HistoryEntry> = runCatching {
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { HistoryEntry.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun persist(list: List<HistoryEntry>) {
        _entries.value = list
        runCatching { file.writeText(JSONArray(list.map { it.toJson() }).toString()) }
    }

    @Synchronized
    fun add(entry: HistoryEntry) {
        // Neueste zuerst, maximal 2000 Einträge
        persist((listOf(entry) + _entries.value).take(2000))
    }

    @Synchronized
    fun markRestored(id: String) {
        persist(_entries.value.map { if (it.id == id) it.copy(restored = true, restoredAt = System.currentTimeMillis()) else it })
    }

    @Synchronized
    fun delete(ids: Set<String>) {
        persist(_entries.value.filterNot { it.id in ids })
    }
}
