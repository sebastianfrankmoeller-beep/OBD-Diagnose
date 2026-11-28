package de.moeller.obd.vehicle

import de.moeller.obd.transport.AdapterTarget
import de.moeller.obd.transport.TransportType
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class FuelType(val label: String) {
    BENZIN("Benzin"), DIESEL("Diesel"), ELEKTRO("Elektro"), HYBRID("Hybrid"), GAS("LPG/CNG")
}

data class VehicleProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val make: String = "",
    val model: String = "",
    val year: Int? = null,
    val engine: String = "",
    val fuel: FuelType = FuelType.BENZIN,
    val mileageKm: Int? = null,
    val vin: String = "",
    /** ID eines Marken-Moduls, leer = automatisch nach Marke. */
    val moduleId: String = "",
    val adapter: AdapterTarget? = null,
    val livePids: List<String> = emptyList()
) {
    /** Kurzbeschreibung für "Claude fragen" und Berichte. */
    fun describe(): String = buildString {
        append(listOf(make, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { name })
        year?.let { append(" ($it)") }
        if (engine.isNotBlank()) append(", ").append(engine)
        append(", ").append(fuel.label)
        mileageKm?.let { append(", ca. ").append("%,d".format(it).replace(',', '.')).append(" km") }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("make", make); put("model", model)
        put("year", year ?: JSONObject.NULL); put("engine", engine); put("fuel", fuel.name)
        put("mileageKm", mileageKm ?: JSONObject.NULL); put("vin", vin); put("moduleId", moduleId)
        adapter?.let {
            put("adapter", JSONObject().apply {
                put("type", it.type.name); put("name", it.name); put("address", it.address); put("port", it.port)
            })
        }
        put("livePids", JSONArray(livePids))
    }

    companion object {
        fun fromJson(o: JSONObject): VehicleProfile {
            val a = o.optJSONObject("adapter")
            val pids = o.optJSONArray("livePids")
            return VehicleProfile(
                id = o.getString("id"),
                name = o.optString("name"),
                make = o.optString("make"),
                model = o.optString("model"),
                year = if (o.isNull("year")) null else o.optInt("year"),
                engine = o.optString("engine"),
                fuel = runCatching { FuelType.valueOf(o.optString("fuel")) }.getOrDefault(FuelType.BENZIN),
                mileageKm = if (o.isNull("mileageKm")) null else o.optInt("mileageKm"),
                vin = o.optString("vin"),
                moduleId = o.optString("moduleId"),
                adapter = a?.let {
                    AdapterTarget(
                        runCatching { TransportType.valueOf(it.optString("type")) }.getOrDefault(TransportType.BLUETOOTH_CLASSIC),
                        it.optString("name"), it.optString("address"), it.optInt("port", 35000)
                    )
                },
                livePids = pids?.let { arr -> (0 until arr.length()).map { arr.getString(it) } } ?: emptyList()
            )
        }

        /** Vorlage: Bastis Renault Trafic. */
        fun traficTemplate() = VehicleProfile(
            name = "Renault Trafic",
            make = "Renault",
            model = "Trafic III",
            year = 2016,
            engine = "1.6 dCi, 125 PS",
            fuel = FuelType.DIESEL,
            mileageKm = 155000
        )
    }
}
