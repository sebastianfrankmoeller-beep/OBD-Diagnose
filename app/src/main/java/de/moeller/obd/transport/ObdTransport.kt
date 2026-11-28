package de.moeller.obd.transport

import kotlinx.coroutines.channels.Channel

/** Verbindungsart zum ELM327-Adapter. */
enum class TransportType(val label: String) {
    BLUETOOTH_CLASSIC("Bluetooth"),
    BLUETOOTH_LE("Bluetooth LE"),
    WIFI("WLAN"),
    DEMO("Demo")
}

/** Ziel einer Verbindung, wird im Fahrzeugprofil gespeichert. */
data class AdapterTarget(
    val type: TransportType,
    val name: String,
    /** MAC-Adresse bei Bluetooth, Host bei WLAN. */
    val address: String = "",
    val port: Int = 35000
)

/**
 * Gemeinsame Schnittstelle aller Adapter-Verbindungen.
 * Eingehende Daten landen als Byte-Blöcke im [incoming]-Channel.
 */
abstract class ObdTransport {
    val incoming = Channel<ByteArray>(Channel.UNLIMITED)

    abstract val description: String

    /** Baut die Verbindung auf, wirft bei Fehler eine Exception mit deutscher Meldung. */
    abstract suspend fun connect()

    abstract suspend fun write(data: ByteArray)

    abstract fun close()

    /** Verwirft noch nicht gelesene Daten. */
    fun drain() {
        while (incoming.tryReceive().isSuccess) { /* verwerfen */ }
    }
}

class TransportException(message: String, cause: Throwable? = null) : Exception(message, cause)
