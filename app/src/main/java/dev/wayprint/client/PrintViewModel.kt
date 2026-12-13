package dev.wayprint.client

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.wayprint.client.print.PrinterConnection
import dev.wayprint.client.print.PrinterProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Phase { Idle, Scanning, Connecting, Connected, Printing }

data class PrinterDevice(
    val name: String,
    val address: String,
    val bonded: Boolean,
)

data class UiState(
    val phase: Phase = Phase.Idle,
    val devices: List<PrinterDevice> = emptyList(),
    val printerName: String? = null,
    val printerAddress: String? = null,
    val statusText: String? = null,
    val image: Bitmap? = null,
    val preview: Bitmap? = null,
    val imageName: String? = null,
    val widthDots: Int = 576,
    val density: Int = 15,
    val copies: Int = 1,
    val message: String? = null,
)

class PrintViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("wayprint", Context.MODE_PRIVATE)
    private val adapter: BluetoothAdapter? =
        (application.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    var state by mutableStateOf(UiState())
        private set

    private var connection: PrinterConnection? = null
    private val found = linkedMapOf<String, PrinterDevice>()
    private var receiverRegistered = false
    private var scanTimeout: Job? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java
                    ) ?: return
                    val name = runCatching { device.name }.getOrNull() ?: device.address
                    add(PrinterDevice(name, device.address, device.bondState == BluetoothDevice.BOND_BONDED))
                }

                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> stopScan()
            }
        }
    }

    init {
        val saved = prefs.getString(KEY_ADDRESS, null)
        if (saved != null && hasConnectPermission()) {
            viewModelScope.launch {
                val device = runCatching { adapter?.getRemoteDevice(saved) }.getOrNull()
                if (device != null) {
                    val name = runCatching { device.name }.getOrNull() ?: saved
                    connect(PrinterDevice(name, saved, true))
                }
            }
        }
    }

    fun startScan() {
        val active = adapter ?: run {
            state = state.copy(message = "This device has no Bluetooth adapter")
            return
        }
        if (!active.isEnabled) {
            state = state.copy(message = "Turn Bluetooth on, then search again")
            return
        }
        if (!hasConnectPermission()) {
            state = state.copy(message = "Bluetooth permission is required")
            return
        }

        found.clear()
        runCatching { active.bondedDevices }.getOrNull()?.forEach { device ->
            val name = runCatching { device.name }.getOrNull() ?: device.address
            found[device.address] = PrinterDevice(name, device.address, true)
        }
        state = state.copy(phase = Phase.Scanning, devices = sorted(found.values))

        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            }
            ContextCompat.registerReceiver(
                getApplication(), receiver, filter, ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        }

        runCatching { active.startDiscovery() }.onFailure {
            state = state.copy(phase = Phase.Idle, message = "Cannot start discovery: ${it.message}")
        }

        scanTimeout?.cancel()
        scanTimeout = viewModelScope.launch {
            delay(15_000)
            if (state.phase == Phase.Scanning) stopScan()
        }
    }

    fun stopScan() {
        scanTimeout?.cancel()
        scanTimeout = null
        adapter?.let { runCatching { it.cancelDiscovery() } }
        if (receiverRegistered) {
            runCatching { getApplication<Application>().unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        if (state.phase == Phase.Scanning) {
            state = state.copy(phase = if (connection?.isOpen == true) Phase.Connected else Phase.Idle)
        }
    }

    fun connect(target: PrinterDevice) {
        val active = adapter ?: return
        if (!hasConnectPermission()) {
            state = state.copy(message = "Bluetooth permission is required")
            return
        }
        stopScan()
        state = state.copy(phase = Phase.Connecting, message = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val device = active.getRemoteDevice(target.address)
                    val fresh = PrinterConnection(device)
                    fresh.connect()
                    val info = fresh.query(PrinterProtocol.CMD_STATUS, PrinterProtocol.CMD_SN)
                    fresh to info
                }
            }
            result.onSuccess { (fresh, info) ->
                connection?.close()
                connection = fresh
                prefs.edit().putString(KEY_ADDRESS, target.address).apply()
                state = state.copy(
                    phase = Phase.Connected,
                    printerName = target.name,
                    printerAddress = target.address,
                    statusText = info,
                    devices = emptyList(),
                )
            }.onFailure { error ->
                state = state.copy(
                    phase = if (connection?.isOpen == true) Phase.Connected else Phase.Idle,
                    message = "Connection failed: ${error.message ?: error.javaClass.simpleName}",
                )
            }
        }
    }

    fun disconnect() {
        stopScan()
        connection?.close()
        connection = null
        prefs.edit().remove(KEY_ADDRESS).apply()
        state = state.copy(
            phase = Phase.Idle,
            printerName = null,
            printerAddress = null,
            statusText = null,
        )
    }

    fun setImage(uri: Uri) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) { decode(uri) }
            if (bitmap == null) {
                state = state.copy(message = "Cannot read this image")
                return@launch
            }
            state = state.copy(
                image = bitmap,
                imageName = withContext(Dispatchers.IO) { displayName(uri) },
                preview = null,
            )
            refreshPreview()
        }
    }

    fun setWidthDots(dots: Int) {
        if (dots == state.widthDots) return
        state = state.copy(widthDots = dots, preview = null)
        refreshPreview()
    }

    fun setDensity(value: Int) {
        state = state.copy(density = value.coerceIn(0, 30))
    }

    fun setCopies(value: Int) {
        state = state.copy(copies = value.coerceIn(1, 20))
    }

    fun print() {
        val image = state.image ?: return
        val active = connection ?: run {
            state = state.copy(message = "Connect a printer first")
            return
        }
        if (state.phase == Phase.Printing) return

        val width = state.widthDots
        val density = state.density
        val copies = state.copies
        state = state.copy(phase = Phase.Printing, message = null)

        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val raster = PrinterProtocol.render(image, width)
                    val job = PrinterProtocol.buildJob(raster, density, copies)
                    withContext(Dispatchers.IO) { active.write(job) }
                    job.size
                }
            }
            result.onSuccess { size ->
                state = state.copy(
                    phase = if (active.isOpen) Phase.Connected else Phase.Idle,
                    message = "Sent $size bytes to ${state.printerName ?: "the printer"}",
                )
            }.onFailure { error ->
                state = state.copy(
                    phase = if (active.isOpen) Phase.Connected else Phase.Idle,
                    message = "Print failed: ${error.message ?: error.javaClass.simpleName}",
                )
            }
        }
    }

    fun postMessage(text: String) {
        state = state.copy(message = text)
    }

    fun clearMessage() {
        state = state.copy(message = null)
    }

    override fun onCleared() {
        stopScan()
        connection?.close()
        super.onCleared()
    }

    private fun refreshPreview() {
        val image = state.image ?: return
        val width = state.widthDots
        viewModelScope.launch {
            val preview = withContext(Dispatchers.Default) {
                PrinterProtocol.render(image, width).preview
            }
            if (state.widthDots == width && state.image === image) {
                state = state.copy(preview = preview)
            }
        }
    }

    private fun add(device: PrinterDevice) {
        if (found.containsKey(device.address)) return
        found[device.address] = device
        state = state.copy(devices = sorted(found.values))
    }

    private fun sorted(devices: Collection<PrinterDevice>): List<PrinterDevice> =
        devices.sortedWith(
            compareBy(
                { !looksLikePrinter(it.name) },
                { !it.bonded },
                { it.name.lowercase() },
            )
        )

    private fun looksLikePrinter(name: String): Boolean =
        Regex("(?i)print|walk|yhk|pos|thermal|mp[a-z]?-").containsMatchIn(name)

    private fun decode(uri: Uri): Bitmap? {
        val resolver = getApplication<Application>().contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > 2400 || bounds.outHeight / sample > 2400) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun displayName(uri: Uri): String? {
        val resolver = getApplication<Application>().contentResolver
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun hasConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                getApplication(), Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val KEY_ADDRESS = "printer_address"
    }
}
