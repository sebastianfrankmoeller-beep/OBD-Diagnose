package de.moeller.obd.transport

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import kotlin.concurrent.thread

/** Basis für Verbindungen mit Input-/OutputStream (Bluetooth Classic, WLAN). */
abstract class StreamTransport : ObdTransport() {
    protected var input: InputStream? = null
    protected var output: OutputStream? = null
    @Volatile private var running = false

    protected fun startReader() {
        running = true
        val ins = input ?: return
        thread(name = "obd-reader", isDaemon = true) {
            val buf = ByteArray(1024)
            try {
                while (running) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    if (n > 0) incoming.trySend(buf.copyOf(n))
                }
            } catch (_: Exception) {
                // Verbindung beendet
            }
            running = false
        }
    }

    override suspend fun write(data: ByteArray) = withContext(Dispatchers.IO) {
        val out = output ?: throw TransportException("Keine Verbindung zum Adapter")
        try {
            out.write(data)
            out.flush()
        } catch (e: Exception) {
            throw TransportException("Senden an den Adapter fehlgeschlagen", e)
        }
    }

    protected fun stopReader() {
        running = false
    }
}
