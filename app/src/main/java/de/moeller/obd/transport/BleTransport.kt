package de.moeller.obd.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * ELM327 über Bluetooth Low Energy.
 * Erkennt die gängigen UART-Dienste (FFF0, FFE0, 18F0, Vgate, OBDLink) und fällt sonst
 * auf den ersten Dienst mit Notify- und Write-Merkmal zurück.
 */
@SuppressLint("MissingPermission")
class BleTransport(
    private val context: Context,
    private val address: String,
    private val name: String
) : ObdTransport() {

    override val description: String get() = "Bluetooth LE: $name"

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private val ready = CompletableDeferred<Unit>()
    private val writeDone = Channel<Boolean>(Channel.CONFLATED)
    private var chunkSize = 20

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.requestMtu(185)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (!ready.isCompleted) {
                    ready.completeExceptionally(TransportException("BLE-Verbindung zu \"$name\" getrennt (Status $status)"))
                }
                incoming.close()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) chunkSize = (mtu - 3).coerceIn(20, 180)
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (!selectCharacteristics(g)) {
                ready.completeExceptionally(TransportException("Kein OBD-Datendienst am BLE-Gerät gefunden"))
                return
            }
            val n = notifyChar!!
            g.setCharacteristicNotification(n, true)
            val cccd = n.getDescriptor(CCCD)
            if (cccd == null) {
                ready.complete(Unit)
                return
            }
            val value = if (n.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            writeDescriptorCompat(g, cccd, value)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (!ready.isCompleted) ready.complete(Unit)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeDone.trySend(status == BluetoothGatt.GATT_SUCCESS)
        }

        // Ab Android 13
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            incoming.trySend(value.copyOf())
        }

        // Bis Android 12
        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                c.value?.let { incoming.trySend(it.copyOf()) }
            }
        }
    }

    private fun selectCharacteristics(g: BluetoothGatt): Boolean {
        // Bekannte Paare (Dienst, Notify, Write)
        for ((svc, nUuid, wUuid) in KNOWN) {
            val s = g.getService(svc) ?: continue
            val n = s.getCharacteristic(nUuid) ?: continue
            val w = s.getCharacteristic(wUuid) ?: continue
            notifyChar = n; writeChar = w
            return true
        }
        // Generisch: erster Dienst mit Notify + Write
        for (s in g.services) {
            if (s.uuid.toString().lowercase().let { it.startsWith("00001800") || it.startsWith("00001801") || it.startsWith("0000180a") }) continue
            val n = s.characteristics.firstOrNull {
                it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
            } ?: continue
            val w = s.characteristics.firstOrNull {
                it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
            } ?: continue
            notifyChar = n; writeChar = w
            return true
        }
        return false
    }

    @Suppress("DEPRECATION")
    private fun writeDescriptorCompat(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(d, value)
        } else {
            d.value = value
            g.writeDescriptor(d)
        }
    }

    override suspend fun connect() {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter ?: throw TransportException("Dieses Gerät hat kein Bluetooth")
        if (!adapter.isEnabled) throw TransportException("Bluetooth ist ausgeschaltet")
        val device = adapter.getRemoteDevice(address)
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        try {
            withTimeout(15_000) { ready.await() }
        } catch (e: TransportException) {
            close(); throw e
        } catch (e: Exception) {
            close()
            throw TransportException("BLE-Adapter \"$name\" antwortet nicht. Zündung an?", e)
        }
    }

    @Suppress("DEPRECATION")
    override suspend fun write(data: ByteArray) {
        val g = gatt ?: throw TransportException("Keine Verbindung zum Adapter")
        val c = writeChar ?: throw TransportException("Keine Verbindung zum Adapter")
        val noResponse = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0 &&
            c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0
        val type = if (noResponse) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        var offset = 0
        while (offset < data.size) {
            val end = minOf(offset + chunkSize, data.size)
            val chunk = data.copyOfRange(offset, end)
            while (writeDone.tryReceive().isSuccess) { /* leeren */ }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(c, chunk, type)
            } else {
                c.writeType = type
                c.value = chunk
                g.writeCharacteristic(c)
            }
            withTimeoutOrNull(1000) { writeDone.receive() }
            offset = end
        }
    }

    override fun close() {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
    }

    companion object {
        private fun u(s: String): UUID =
            if (s.length == 4) UUID.fromString("0000$s-0000-1000-8000-00805f9b34fb") else UUID.fromString(s)

        val CCCD: UUID = u("2902")

        val KNOWN: List<Triple<UUID, UUID, UUID>> = listOf(
            Triple(u("fff0"), u("fff1"), u("fff2")),
            Triple(u("ffe0"), u("ffe1"), u("ffe1")),
            Triple(u("18f0"), u("2af0"), u("2af1")),
            // Vgate iCar Pro BLE
            Triple(
                u("e7810a71-73ae-499d-8c15-faa9aef0c3f2"),
                u("bef8d6c9-9c21-4c9e-b632-bd58c1009f9f"),
                u("bef8d6c9-9c21-4c9e-b632-bd58c1009f9f")
            )
        )
    }
}
