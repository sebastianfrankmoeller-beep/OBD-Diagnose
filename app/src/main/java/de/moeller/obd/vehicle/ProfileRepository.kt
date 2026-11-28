package de.moeller.obd.vehicle

import android.content.Context
import de.moeller.obd.obd.Dtc
import de.moeller.obd.obd.DtcKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class ScanRecord(val time: Long, val profileId: String, val codes: List<Dtc>)

/** Speichert Fahrzeugprofile und den Fehlerverlauf lokal (SharedPreferences, JSON). */
class ProfileRepository(context: Context) {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)

    private val _profiles = MutableStateFlow(load())
    val profiles: StateFlow<List<VehicleProfile>> = _profiles

    private val _activeId = MutableStateFlow(prefs.getString("active", null) ?: _profiles.value.firstOrNull()?.id)
    val activeId: StateFlow<String?> = _activeId

    val active: VehicleProfile? get() = _profiles.value.firstOrNull { it.id == _activeId.value } ?: _profiles.value.firstOrNull()

    private fun load(): List<VehicleProfile> {
        val raw = prefs.getString("list", null)
        if (raw == null) {
            // Erster Start: Trafic als Startprofil anlegen
            val list = listOf(VehicleProfile.traficTemplate())
            prefs.edit().putString("list", JSONArray(list.map { it.toJson() }).toString())
                .putString("active", list.first().id).apply()
            return list
        }
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { VehicleProfile.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<VehicleProfile>) {
        _profiles.value = list
        prefs.edit().putString("list", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    fun save(profile: VehicleProfile) {
        val list = _profiles.value.toMutableList()
        val i = list.indexOfFirst { it.id == profile.id }
        if (i >= 0) list[i] = profile else list += profile
        persist(list)
        if (_activeId.value == null) setActive(profile.id)
    }

    fun delete(id: String) {
        persist(_profiles.value.filterNot { it.id == id })
        if (_activeId.value == id) setActive(_profiles.value.firstOrNull()?.id)
    }

    fun setActive(id: String?) {
        _activeId.value = id
        prefs.edit().putString("active", id).apply()
    }

    fun updateActive(transform: (VehicleProfile) -> VehicleProfile) {
        active?.let { save(transform(it)) }
    }

    // ---- Fehlerverlauf ----

    fun addScan(profileId: String, codes: List<Dtc>) {
        val arr = runCatching { JSONArray(prefs.getString("history", "[]")) }.getOrDefault(JSONArray())
        val o = JSONObject().apply {
            put("time", System.currentTimeMillis())
            put("profile", profileId)
            put("codes", JSONArray(codes.map { "${it.code}:${it.kind.name}" }))
        }
        val list = mutableListOf(o)
        for (i in 0 until minOf(arr.length(), 49)) list += arr.getJSONObject(i)
        prefs.edit().putString("history", JSONArray(list).toString()).apply()
    }

    fun history(profileId: String): List<ScanRecord> {
        val arr = runCatching { JSONArray(prefs.getString("history", "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optString("profile") == profileId }
            .map { o ->
                val c = o.getJSONArray("codes")
                ScanRecord(o.getLong("time"), profileId, (0 until c.length()).map {
                    val parts = c.getString(it).split(":")
                    Dtc(parts[0], runCatching { DtcKind.valueOf(parts.getOrElse(1) { "STORED" }) }.getOrDefault(DtcKind.STORED))
                })
            }
    }
}
