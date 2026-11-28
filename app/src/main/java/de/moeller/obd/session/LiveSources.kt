package de.moeller.obd.session

import de.moeller.obd.ddt.DdtRepository
import de.moeller.obd.obd.Pids

data class SourceMeta(
    val key: String,
    val name: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val decimals: Int,
    val group: String
)

/** Datenquellen für das Live-Dashboard: Standard-PIDs, Batteriespannung und DDT-Werte. */
object LiveSources {
    const val SEP = '\u001F'

    fun ddtKey(fileId: String, request: String, item: String) = "ddt$SEP$fileId$SEP$request$SEP$item"

    fun isDdt(key: String) = key.startsWith("ddt$SEP")

    /** Zerlegt einen DDT-Schlüssel in (Datei, Anfrage, Wert). */
    fun parseDdt(key: String): Triple<String, String, String>? {
        val p = key.split(SEP)
        return if (p.size == 4 && p[0] == "ddt") Triple(p[1], p[2], p[3]) else null
    }

    fun meta(key: String, ddt: DdtRepository): SourceMeta? {
        Pids.byKey(key)?.let { return SourceMeta(it.key, it.name, it.unit, it.min, it.max, it.decimals, it.group) }
        val (file, req, item) = parseDdt(key) ?: return null
        val ecu = ddt.load(file)
        val d = ecu?.data?.get(item)
        return SourceMeta(
            key, item, d?.unit ?: "", 0.0, 100.0, d?.decimals ?: 1,
            "Steuergerät: " + (ecu?.ecuName ?: file)
        )
    }
}
