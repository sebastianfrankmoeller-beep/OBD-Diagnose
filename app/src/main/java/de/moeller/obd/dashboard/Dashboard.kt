package de.moeller.obd.dashboard

import android.content.Context
import de.moeller.obd.obd.Pids
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class WidgetStyle(val label: String, val defW: Int, val defH: Int) {
    GAUGE("Rundinstrument", 2, 4),
    BAR("Balken", 4, 2),
    NUMBER("Zahl / Text", 2, 2),
    CHART("Diagramm", 4, 4),
    BIG("Große Zahl", 4, 3)
}

/**
 * Eine Anzeige auf dem Live-Dashboard. Position und Größe in Rastereinheiten:
 * 4 Spalten breit, Zeilenhöhe = halbe Spaltenbreite.
 */
data class DashWidget(
    val id: String = UUID.randomUUID().toString(),
    val source: String,
    val style: WidgetStyle = WidgetStyle.GAUGE,
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = style.defW,
    val h: Int = style.defH,
    val title: String = "",
    /** ARGB-Farbe, 0 = Akzentfarbe. */
    val color: Long = 0,
    val min: Double? = null,
    val max: Double? = null,
    val decimals: Int? = null,
    /** Ab diesem Wert wird die Anzeige als Warnung (orange/rot) dargestellt. */
    val warnAbove: Double? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("source", source); put("style", style.name)
        put("x", x); put("y", y); put("w", w); put("h", h); put("title", title); put("color", color)
        put("min", min ?: JSONObject.NULL); put("max", max ?: JSONObject.NULL)
        put("decimals", decimals ?: JSONObject.NULL); put("warnAbove", warnAbove ?: JSONObject.NULL)
    }

    companion object {
        private fun JSONObject.optDoubleOrNull(k: String) = if (isNull(k) || !has(k)) null else optDouble(k)
        fun fromJson(o: JSONObject) = DashWidget(
            id = o.optString("id", UUID.randomUUID().toString()),
            source = o.getString("source"),
            style = runCatching { WidgetStyle.valueOf(o.optString("style")) }.getOrDefault(WidgetStyle.GAUGE),
            x = o.optInt("x"), y = o.optInt("y"), w = o.optInt("w", 2), h = o.optInt("h", 2),
            title = o.optString("title", ""), color = o.optLong("color", 0),
            min = o.optDoubleOrNull("min"), max = o.optDoubleOrNull("max"),
            decimals = if (o.isNull("decimals") || !o.has("decimals")) null else o.optInt("decimals"),
            warnAbove = o.optDoubleOrNull("warnAbove")
        )
    }
}

data class Dashboard(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val widgets: List<DashWidget>
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name)
        .put("widgets", JSONArray(widgets.map { it.toJson() }))

    companion object {
        fun fromJson(o: JSONObject) = Dashboard(
            o.optString("id", UUID.randomUUID().toString()), o.optString("name", "Ansicht"),
            o.optJSONArray("widgets")?.let { a -> (0 until a.length()).map { DashWidget.fromJson(a.getJSONObject(it)) } } ?: emptyList()
        )

        fun defaults(): List<Dashboard> {
            val keys = Pids.defaultSelection
            val widgets = keys.mapIndexed { i, k -> DashWidget(source = k, style = WidgetStyle.GAUGE, x = (i % 2) * 2, y = (i / 2) * 4) }
            val drive = listOf(
                DashWidget(source = "010D", style = WidgetStyle.BIG, x = 0, y = 0, w = 4, h = 3),
                DashWidget(source = "010C", style = WidgetStyle.BAR, x = 0, y = 3, w = 4, h = 2),
                DashWidget(source = "0105", style = WidgetStyle.NUMBER, x = 0, y = 5),
                DashWidget(source = "ATRV", style = WidgetStyle.NUMBER, x = 2, y = 5),
                DashWidget(source = "010B", style = WidgetStyle.CHART, x = 0, y = 7, w = 4, h = 4)
            )
            return listOf(Dashboard(name = "Übersicht", widgets = widgets), Dashboard(name = "Fahrt", widgets = drive))
        }
    }
}

fun List<Dashboard>.toJsonString(): String = JSONArray(map { it.toJson() }).toString()

fun parseDashboards(s: String): List<Dashboard> = runCatching {
    val a = JSONArray(s)
    (0 until a.length()).map { Dashboard.fromJson(a.getJSONObject(it)) }
}.getOrDefault(emptyList())

/** Speichert die Dashboards je Fahrzeugprofil. */
class DashboardStore(context: Context) {
    private val prefs = context.getSharedPreferences("dashboards", Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    fun get(profileId: String): List<Dashboard> {
        val s = prefs.getString(profileId, null) ?: return Dashboard.defaults().also { set(profileId, it) }
        return parseDashboards(s).ifEmpty { Dashboard.defaults() }
    }

    fun set(profileId: String, list: List<Dashboard>) {
        prefs.edit().putString(profileId, list.toJsonString()).apply()
        _version.value = _version.value + 1
    }
}
