package de.moeller.obd.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/** ELM327 über WLAN (meist 192.168.0.10:35000). */
class WifiTransport(
    private val context: Context,
    private val host: String,
    private val port: Int
) : StreamTransport() {

    private var socket: Socket? = null
    override val description: String get() = "WLAN: $host:$port"

    @Suppress("DEPRECATION")
    override suspend fun connect() = withContext(Dispatchers.IO) {
        // Adapter-WLAN hat kein Internet: Socket explizit über das WLAN-Netz öffnen,
        // sonst routet Android die Verbindung eventuell über mobile Daten.
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        val s = try {
            val sock = wifi?.socketFactory?.createSocket() ?: Socket()
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, port), 6000)
            sock
        } catch (e: Exception) {
            throw TransportException(
                "Keine Verbindung zu $host:$port. Ist das Handy mit dem WLAN des Adapters verbunden?", e
            )
        }
        socket = s
        input = s.getInputStream()
        output = s.getOutputStream()
        startReader()
    }

    override fun close() {
        stopReader()
        runCatching { socket?.close() }
        socket = null
    }
}
