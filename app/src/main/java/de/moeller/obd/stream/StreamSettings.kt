package de.moeller.obd.stream

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Einstellungen für die Fahrt-Übertragung (Ziel ist ein privates GitHub-Repository). */
data class StreamSettings(
    val enabled: Boolean = false,
    /** Ziel im Format „Besitzer/Repository“. */
    val repo: String = "sebastianfrankmoeller-beep/OBD-Daten",
    val token: String = ""
) {
    val configured: Boolean get() = token.isNotBlank() && repo.count { it == '/' } == 1 && !repo.startsWith("/") && !repo.endsWith("/")
}

data class StreamStatus(
    val active: Boolean = false,
    val driveId: String? = null,
    val uploaded: Int = 0,
    val pending: Int = 0,
    val lastOk: Long? = null,
    val error: String? = null
)

class StreamSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("stream", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        StreamSettings(
            enabled = prefs.getBoolean("enabled", false),
            repo = prefs.getString("repo", null) ?: StreamSettings().repo,
            token = prefs.getString("token", "") ?: ""
        )
    )
    val state: StateFlow<StreamSettings> = _state

    fun save(s: StreamSettings) {
        _state.value = s
        prefs.edit().putBoolean("enabled", s.enabled).putString("repo", s.repo.trim()).putString("token", s.token.trim()).apply()
    }
}
