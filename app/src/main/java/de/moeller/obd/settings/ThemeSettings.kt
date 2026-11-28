package de.moeller.obd.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Hell"), DARK("Dunkel"), BLACK("Schwarz (AMOLED)") }

enum class AccentColor(val label: String, val argb: Long) {
    DYNAMIC("Wie Hintergrundbild", 0),
    RENAULT("Renault-Gelb", 0xFFFFCC33),
    BLUE("Blau", 0xFF1E88E5),
    TEAL("Türkis", 0xFF00897B),
    GREEN("Grün", 0xFF43A047),
    ORANGE("Orange", 0xFFFB8C00),
    RED("Rot", 0xFFE53935),
    PINK("Pink", 0xFFD81B60),
    PURPLE("Lila", 0xFF8E24AA),
    GRAY("Grau", 0xFF757575)
}

enum class FontSize(val label: String, val scale: Float) { SMALL("Klein", 0.9f), NORMAL("Normal", 1.0f), LARGE("Groß", 1.15f), XL("Sehr groß", 1.3f) }

enum class CornerStyle(val label: String, val dp: Int) { ROUND("Rund", 16), SOFT("Leicht rund", 8), SQUARE("Eckig", 2) }

data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentColor = AccentColor.RENAULT,
    val fontSize: FontSize = FontSize.NORMAL,
    val corners: CornerStyle = CornerStyle.ROUND,
    /** Farbige Kartenhintergründe (getönt) statt neutral. */
    val tintedCards: Boolean = true,
    /** Display während Diagnose anlassen. */
    val keepScreenOn: Boolean = true,
    /** Expertenmodus: zeigt technische Details (Kennungen, Protokolle, Codierung, Scanner). */
    val expert: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().put("mode", mode.name).put("accent", accent.name)
        .put("fontSize", fontSize.name).put("corners", corners.name).put("tintedCards", tintedCards)
        .put("keepScreenOn", keepScreenOn).put("expert", expert)

    fun describe(): String = "${mode.label}, ${accent.label}, Schrift ${fontSize.label}, Ecken ${corners.label}" +
        (if (tintedCards) ", getönte Karten" else "") + (if (keepScreenOn) ", Display an" else "")

    companion object {
        fun fromJson(o: JSONObject) = ThemeSettings(
            mode = runCatching { ThemeMode.valueOf(o.optString("mode")) }.getOrDefault(ThemeMode.SYSTEM),
            accent = runCatching { AccentColor.valueOf(o.optString("accent")) }.getOrDefault(AccentColor.RENAULT),
            fontSize = runCatching { FontSize.valueOf(o.optString("fontSize")) }.getOrDefault(FontSize.NORMAL),
            corners = runCatching { CornerStyle.valueOf(o.optString("corners")) }.getOrDefault(CornerStyle.ROUND),
            tintedCards = o.optBoolean("tintedCards", true),
            keepScreenOn = o.optBoolean("keepScreenOn", true),
            expert = o.optBoolean("expert", false)
        )
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _theme = MutableStateFlow(
        prefs.getString("theme", null)?.let { runCatching { ThemeSettings.fromJson(JSONObject(it)) }.getOrNull() } ?: ThemeSettings()
    )
    val theme: StateFlow<ThemeSettings> = _theme

    fun setTheme(t: ThemeSettings) {
        _theme.value = t
        prefs.edit().putString("theme", t.toJson().toString()).apply()
    }
}
