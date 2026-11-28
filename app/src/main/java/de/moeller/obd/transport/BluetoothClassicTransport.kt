package de.moeller.obd.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/** ELM327 über Bluetooth Classic (SPP / RFCOMM). */
@SuppressLint("MissingPermission")
class BluetoothClassicTransport(
    private val context: Context,
    private val address: String,
    private val name: String
) : StreamTransport() {

    private var socket: BluetoothSocket? = null
    override val description: String get() = "Bluetooth: $name"

    override suspend fun connect() = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter ?: throw TransportException("Dieses Gerät hat kein Bluetooth")
        if (!adapter.isEnabled) throw TransportException("Bluetooth ist ausgeschaltet")
        val device = adapter.getRemoteDevice(address)
        runCatching { adapter.cancelDiscovery() }

        var lastError: Exception? = null
        // 1. Versuch: Standard-SPP
        try {
            val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
            s.connect()
            socket = s
        } catch (e: Exception) {
            lastError = e
        }
        // 2. Versuch: unsicheres SPP (manche Klone)
        if (socket == null) {
            try {
                val s = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
                s.connect()
                socket = s
            } catch (e: Exception) {
                lastError = e
            }
        }
        // 3. Versuch: direkter Kanal 1 (Fallback für ältere Adapter)
        if (socket == null) {
            try {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                val s = m.invoke(device, 1) as BluetoothSocket
                s.connect()
                socket = s
            } catch (e: Exception) {
                lastError = e
            }
        }
        val s = socket ?: throw TransportException(
            "Verbindung zu \"$name\" fehlgeschlagen. Ist die Zündung an und der Adapter gekoppelt?",
            lastError
        )
        input = s.inputStream
        output = s.outputStream
        startReader()
    }

    override fun close() {
        stopReader()
        runCatching { socket?.close() }
        socket = null
    }

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
