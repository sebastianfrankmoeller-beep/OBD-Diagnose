package de.moeller.obd.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import de.moeller.obd.transport.AdapterTarget
import de.moeller.obd.transport.TransportType

object DeviceScanner {

    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasPermissions(ctx: Context) = requiredPermissions().all {
        ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Gekoppelte Bluetooth-Classic-Geräte. */
    @SuppressLint("MissingPermission")
    fun pairedDevices(ctx: Context): List<AdapterTarget> {
        if (!hasPermissions(ctx)) return emptyList()
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter ?: return emptyList()
        return runCatching {
            adapter.bondedDevices.map { AdapterTarget(TransportType.BLUETOOTH_CLASSIC, it.name ?: it.address, it.address) }
                .sortedByDescending { looksLikeObd(it.name) }
        }.getOrDefault(emptyList())
    }

    fun looksLikeObd(name: String): Boolean {
        val n = name.lowercase()
        return listOf("obd", "elm", "vgate", "veepeak", "icar", "obdlink", "v-link", "konnwei", "kw9", "vlink", "android-vlink", "ios-vlink", "carista")
            .any { n.contains(it) }
    }

    private var callback: ScanCallback? = null

    /** BLE-Suche für [durationMs], meldet gefundene Geräte über [onFound]. */
    @SuppressLint("MissingPermission")
    fun startBleScan(ctx: Context, durationMs: Long, onFound: (AdapterTarget) -> Unit, onDone: (String?) -> Unit) {
        if (!hasPermissions(ctx)) { onDone("Bluetooth-Berechtigung fehlt"); return }
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter
        if (adapter == null || !adapter.isEnabled) { onDone("Bluetooth ist ausgeschaltet"); return }
        val scanner = adapter.bluetoothLeScanner ?: run { onDone("BLE nicht verfügbar"); return }
        stopBleScan(ctx)
        val seen = HashSet<String>()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val d = result.device
                val name = result.scanRecord?.deviceName ?: runCatching { d.name }.getOrNull() ?: return
                if (seen.add(d.address)) onFound(AdapterTarget(TransportType.BLUETOOTH_LE, name, d.address))
            }

            override fun onScanFailed(errorCode: Int) {
                onDone("BLE-Suche fehlgeschlagen (Code $errorCode)")
            }
        }
        callback = cb
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        runCatching { scanner.startScan(null, settings, cb) }.onFailure { onDone(it.message); return }
        Handler(Looper.getMainLooper()).postDelayed({
            stopBleScan(ctx)
            onDone(null)
        }, durationMs)
    }

    @SuppressLint("MissingPermission")
    fun stopBleScan(ctx: Context) {
        val cb = callback ?: return
        callback = null
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        runCatching { bm.adapter?.bluetoothLeScanner?.stopScan(cb) }
    }
}
