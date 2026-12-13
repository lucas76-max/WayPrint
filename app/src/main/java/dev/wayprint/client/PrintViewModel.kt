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
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.wayprint.client.data.AiConfig
import dev.wayprint.client.data.HistoryEntry
import dev.wayprint.client.data.HistoryStore
import dev.wayprint.client.data.SettingsStore
import dev.wayprint.client.net.AiClient
import dev.wayprint.client.net.ReleaseInfo
import dev.wayprint.client.net.UpdateChecker
import dev.wayprint.client.print.BlePrinterConnection
import dev.wayprint.client.print.PdfDocument
import dev.wayprint.client.print.PrinterConnection
import dev.wayprint.client.print.PrinterLink
import dev.wayprint.client.print.PrinterProtocol
import dev.wayprint.client.print.PrinterStatus
import dev.wayprint.client.print.TextDoc
import dev.wayprint.client.print.TextRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Phase { Idle, Scanning, Connecting, Connected, Printing }

enum class SourceKind { NONE, IMAGE, DOCUMENT, TEXT }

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
    val transport: String? = null,
    val status: PrinterStatus = PrinterStatus(),
    val image: Bitmap? = null,
    val preview: Bitmap? = null,
    val imageName: String? = null,
    val source: SourceKind = SourceKind.NONE,
    val documentUri: Uri? = null,
    val documentPages: Int = 0,
    val pagesDone: Int = 0,
    val widthDots: Int = 576,
    val density: Int = 15,
    val copies: Int = 1,
    val adjust: PrinterProtocol.Adjust = PrinterProtocol.Adjust(),
    val textDoc: TextDoc = TextDoc(),
    val aiConfig: AiConfig = AiConfig(),
    val aiBusy: Boolean = false,
    val history: List<HistoryEntry> = emptyList(),
    val message: String? = null,
    val update: ReleaseInfo? = null,
    val downloading: Int? = null,
    val updateFile: File? = null,
)

class PrintViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = SettingsStore(application)
    private val historyStore = HistoryStore(application)
    private val prefs = application.getSharedPreferences("wayprint", Context.MODE_PRIVATE)
    private val adapter: BluetoothAdapter? =
        (application.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    var state by mutableStateOf(
        UiState(
            aiConfig = settings.aiConfig,
            history = historyStore.list(),
        )
    )
        private set

    private var connection: PrinterLink? = null
    private val found = linkedMapOf<String, PrinterDevice>()
    private var receiverRegistered = false
    private var scanTimeout: Job? = null
    private var previewJob: Job? = null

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
        checkForUpdates()
    }

    // --- Bluetooth -----------------------------------------------------------

    fun startScan() {
        val active = adapter ?: run {
            state = state.copy(message = s(R.string.no_adapter))
            return
        }
        if (!active.isEnabled) {
            state = state.copy(message = s(R.string.bt_off))
            return
        }
        if (!hasConnectPermission()) {
            state = state.copy(message = s(R.string.permission_required))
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
            state = state.copy(
                phase = Phase.Idle,
                message = s(R.string.discovery_failed, it.message ?: it.javaClass.simpleName),
            )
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
            state = state.copy(message = s(R.string.permission_required))
            return
        }
        stopScan()
        state = state.copy(phase = Phase.Connecting, message = null)

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val device = active.getRemoteDevice(target.address)
                    val link: PrinterLink = try {
                        PrinterConnection(device).also { it.connect() }
                    } catch (sppError: Exception) {
                        BlePrinterConnection(getApplication(), device).also { it.connect() }
                    }
                    val transport = if (link is BlePrinterConnection) "ble" else "spp"
                    val raw = runCatching { link.query(PrinterProtocol.CMD_STATUS, PrinterProtocol.CMD_PAPER, PrinterProtocol.CMD_SN) }.getOrNull()
                    Triple(link, transport, raw)
                }
            }
            result.onSuccess { (fresh, transport, raw) ->
                connection?.close()
                connection = fresh
                prefs.edit().putString(KEY_ADDRESS, target.address).apply()
                state = state.copy(
                    phase = Phase.Connected,
                    printerName = target.name,
                    printerAddress = target.address,
                    transport = transport,
                    status = PrinterStatus.parse(raw),
                    devices = emptyList(),
                )
            }.onFailure { error ->
                state = state.copy(
                    phase = if (connection?.isOpen == true) Phase.Connected else Phase.Idle,
                    message = s(R.string.connect_failed, error.message ?: error.javaClass.simpleName),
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
            transport = null,
            status = PrinterStatus(),
        )
    }

    fun refreshStatus() {
        val link = connection ?: run {
            state = state.copy(message = s(R.string.connect_first))
            return
        }
        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    link.query(PrinterProtocol.CMD_STATUS, PrinterProtocol.CMD_PAPER, PrinterProtocol.CMD_SN)
                }.getOrNull()
            }
            state = state.copy(status = PrinterStatus.parse(raw))
        }
    }

    // --- Image, PDF and text -------------------------------------------------

    fun setImage(uri: Uri) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) { decodeImage(uri) }
            if (bitmap == null) {
                state = state.copy(message = s(R.string.image_unreadable))
                return@launch
            }
            state = state.copy(
                image = bitmap,
                imageName = withContext(Dispatchers.IO) { displayName(uri) },
                preview = null,
                source = SourceKind.IMAGE,
                documentUri = null,
                documentPages = 0,
                pagesDone = 0,
            )
            refreshPreview()
        }
    }

    fun setDocument(uri: Uri) {
        state = state.copy(
            source = SourceKind.DOCUMENT,
            documentUri = uri,
            imageName = displayName(uri) ?: "PDF",
            preview = null,
            pagesDone = 0,
        )
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    PdfDocument(getApplication(), uri).use { pdf ->
                        pdf.pageCount to pdf.renderPage(0, state.widthDots)
                    }
                }.getOrNull()
            }
            if (loaded == null) {
                state = state.copy(message = s(R.string.pdf_unreadable))
                return@launch
            }
            state = state.copy(image = loaded.second, documentPages = loaded.first)
            refreshPreview()
        }
    }

    fun openShared(uri: Uri) {
        val pdf = isPdf(uri)
        openFile(uri)
        state = state.copy(message = s(if (pdf) R.string.document_received else R.string.image_received))
    }

    fun openFile(uri: Uri) {
        if (isPdf(uri)) setDocument(uri) else setImage(uri)
    }

    private fun isPdf(uri: Uri): Boolean {
        val resolver = getApplication<Application>().contentResolver
        val type = resolver.getType(uri)
        val name = displayName(uri) ?: ""
        return type == "application/pdf" || name.endsWith(".pdf", ignoreCase = true)
    }

    fun setWidthDots(dots: Int) {
        if (dots == state.widthDots) return
        val preset = settings.presetFor(dots)
        state = state.copy(
            widthDots = dots,
            density = preset?.density ?: state.density,
            copies = preset?.copies ?: state.copies,
            preview = null,
            pagesDone = 0,
        )
        refreshPreview()
        if (state.source == SourceKind.DOCUMENT) refreshDocumentPreview()
    }

    fun setDensity(value: Int) {
        val density = value.coerceIn(0, 30)
        state = state.copy(density = density)
        settings.savePreset(state.widthDots, density, state.copies)
    }

    fun setCopies(value: Int) {
        val copies = value.coerceIn(1, 20)
        state = state.copy(copies = copies)
        settings.savePreset(state.widthDots, state.density, copies)
    }

    fun setAdjust(adjust: PrinterProtocol.Adjust) {
        state = state.copy(adjust = adjust, preview = null)
        refreshPreview()
    }

    fun rotateImage() {
        setAdjust(state.adjust.copy(rotation = (state.adjust.rotation + 90) % 360))
    }

    fun resetAdjust() {
        setAdjust(PrinterProtocol.Adjust())
    }

    fun setTextDoc(doc: TextDoc) {
        state = state.copy(
            textDoc = doc,
            source = SourceKind.TEXT,
            preview = null,
            image = null,
            imageName = null,
            documentUri = null,
            documentPages = 0,
            pagesDone = 0,
        )
    }

    fun setAiConfig(config: AiConfig) {
        settings.aiConfig = config
        state = state.copy(aiConfig = config)
    }

    fun improveText() {
        val config = state.aiConfig
        if (!config.isReady) {
            state = state.copy(message = s(R.string.ai_not_configured))
            return
        }
        val text = state.textDoc.text
        if (text.isBlank()) return

        state = state.copy(aiBusy = true)
        viewModelScope.launch {
            val result = runCatching { AiClient().improve(text, config) }
            result.onSuccess { improved ->
                state = state.copy(
                    aiBusy = false,
                    textDoc = state.textDoc.copy(text = improved.trim()),
                )
            }.onFailure { error ->
                state = state.copy(
                    aiBusy = false,
                    message = s(R.string.ai_error, error.message ?: error.javaClass.simpleName),
                )
            }
        }
    }

    // --- Printing ------------------------------------------------------------

    fun print() {
        val link = connection ?: run {
            state = state.copy(message = s(R.string.connect_first))
            return
        }
        if (state.phase == Phase.Printing) return
        if (state.source == SourceKind.NONE ||
            (state.source == SourceKind.TEXT && state.textDoc.text.isBlank())
        ) return

        val width = state.widthDots
        val density = state.density
        val copies = state.copies
        val adjust = state.adjust
        val source = state.source
        val image = state.image
        val uri = state.documentUri
        val textDoc = state.textDoc
        val printer = state.printerName ?: "printer"

        state = state.copy(phase = Phase.Printing, message = null, pagesDone = 0)

        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    when (source) {
                        SourceKind.DOCUMENT -> {
                            if (uri == null) error("No PDF")
                            printDocument(link, uri, width, density, copies, adjust)
                        }

                        SourceKind.TEXT -> {
                            val bitmap = TextRenderer.render(textDoc, width)
                            val bytes = sendBitmap(link, bitmap, width, density, copies, adjust)
                            historyStore.add(bitmap, textDoc.text.take(60), "text", width, density, copies)
                            Summary(1, bytes, bitmap)
                        }

                        else -> {
                            val bitmap = image ?: error("No image")
                            val bytes = sendBitmap(link, bitmap, width, density, copies, adjust)
                            historyStore.add(bitmap, state.imageName ?: "Image", "image", width, density, copies)
                            Summary(1, bytes, bitmap)
                        }
                    }
                }
            }
            result.onSuccess { summary ->
                settings.savePreset(width, density, copies)
                state = state.copy(
                    phase = if (link.isOpen) Phase.Connected else Phase.Idle,
                    history = historyStore.list(),
                    message = if (summary.pages > 1) {
                        s(R.string.all_pages_sent, summary.pages, printer)
                    } else {
                        s(R.string.sent_bytes, summary.bytes, printer)
                    },
                )
            }.onFailure { error ->
                state = state.copy(
                    phase = if (link.isOpen) Phase.Connected else Phase.Idle,
                    message = s(R.string.print_failed, error.message ?: error.javaClass.simpleName),
                )
            }
        }
    }

    fun printTestPage() {
        val link = connection ?: run {
            state = state.copy(message = s(R.string.connect_first))
            return
        }
        if (state.phase == Phase.Printing) return

        val width = state.widthDots
        val density = state.density
        val printer = state.printerName ?: "printer"
        state = state.copy(phase = Phase.Printing, message = null)

        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val bitmap = PrinterProtocol.testPage(width)
                    val bytes = sendBitmap(link, bitmap, width, density, 1, PrinterProtocol.Adjust())
                    historyStore.add(bitmap, "Test page", "test", width, density, 1)
                    bytes
                }
            }
            result.onSuccess { bytes ->
                state = state.copy(
                    phase = if (link.isOpen) Phase.Connected else Phase.Idle,
                    history = historyStore.list(),
                    message = s(R.string.sent_bytes, bytes, printer),
                )
            }.onFailure { error ->
                state = state.copy(
                    phase = if (link.isOpen) Phase.Connected else Phase.Idle,
                    message = s(R.string.print_failed, error.message ?: error.javaClass.simpleName),
                )
            }
        }
    }

    fun reprint(entry: HistoryEntry) {
        val link = connection ?: run {
            state = state.copy(message = s(R.string.connect_first))
            return
        }
        if (state.phase == Phase.Printing) return
        val bitmap = historyStore.load(entry) ?: run {
            state = state.copy(message = s(R.string.image_unreadable))
            return
        }
        state = state.copy(phase = Phase.Printing, message = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    sendBitmap(link, bitmap, entry.width, entry.density, entry.copies, PrinterProtocol.Adjust())
                }
            }
            result.onSuccess {
                state = state.copy(
                    phase = if (link.isOpen) Phase.Connected else Phase.Idle,
                    message = s(R.string.sent_bytes, it, state.printerName ?: "printer"),
                )
            }.onFailure { error ->
                state = state.copy(
                    phase = if (link.isOpen) Phase.Connected else Phase.Idle,
                    message = s(R.string.print_failed, error.message ?: error.javaClass.simpleName),
                )
            }
        }
    }

    fun clearHistory() {
        historyStore.clear()
        state = state.copy(history = emptyList())
    }

    // --- Updates -------------------------------------------------------------

    fun checkForUpdates() {
        viewModelScope.launch {
            val release = UpdateChecker.check(BuildConfig.VERSION_NAME) ?: return@launch
            if (release.version != settings.dismissedUpdate) {
                state = state.copy(update = release)
            }
        }
    }

    fun dismissUpdate() {
        state.update?.let { settings.dismissedUpdate = it.version }
        state = state.copy(update = null, downloading = null)
    }

    fun downloadUpdate() {
        val update = state.update ?: return
        if (state.downloading != null) return
        val target = File(getApplication<Application>().cacheDir, "wayprint-update.apk")
        state = state.copy(downloading = 0)
        viewModelScope.launch {
            val result = runCatching {
                UpdateChecker.download(update.downloadUrl, target) { progress ->
                    state = state.copy(downloading = progress)
                }
            }
            result.onSuccess {
                state = state.copy(downloading = null, updateFile = it)
            }.onFailure { error ->
                state = state.copy(
                    downloading = null,
                    message = s(R.string.download_failed, error.message ?: error.javaClass.simpleName),
                )
            }
        }
    }

    // --- Helpers -------------------------------------------------------------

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

    private fun sendBitmap(
        link: PrinterLink,
        bitmap: Bitmap,
        width: Int,
        density: Int,
        copies: Int,
        adjust: PrinterProtocol.Adjust,
    ): Int {
        val raster = PrinterProtocol.render(bitmap, width, adjust)
        val job = PrinterProtocol.buildJob(raster, density, copies)
        link.write(job)
        return job.size
    }

    private data class Summary(val pages: Int, val bytes: Int, val first: Bitmap?)

    private suspend fun printDocument(
        link: PrinterLink,
        uri: Uri,
        width: Int,
        density: Int,
        copies: Int,
        adjust: PrinterProtocol.Adjust,
    ): Summary {
        val pdf = PdfDocument(getApplication(), uri)
        try {
            val pages = pdf.pageCount
            var first: Bitmap? = null
            var bytes = 0
            for (index in 0 until pages) {
                val bitmap = pdf.renderPage(index, width)
                if (index == 0) first = bitmap
                bytes += sendBitmap(link, bitmap, width, density, copies, adjust)
                withContext(Dispatchers.Main) {
                    state = state.copy(pagesDone = index + 1, documentPages = pages)
                }
            }
            first?.let {
                historyStore.add(it, state.imageName ?: "PDF", "pdf", width, density, copies)
            }
            return Summary(pages, bytes, first)
        } finally {
            pdf.close()
        }
    }

    private fun refreshPreview() {
        val image = state.image ?: return
        val width = state.widthDots
        val adjust = state.adjust
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(120)
            val preview = withContext(Dispatchers.Default) {
                PrinterProtocol.render(image, width, adjust).preview
            }
            if (state.widthDots == width && state.adjust == adjust && state.image === image) {
                state = state.copy(preview = preview)
            }
        }
    }

    private fun refreshDocumentPreview() {
        val uri = state.documentUri ?: return
        val width = state.widthDots
        val adjust = state.adjust
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(150)
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    PdfDocument(getApplication(), uri).use { pdf ->
                        val page = pdf.renderPage(0, width)
                        PrinterProtocol.render(page, width, adjust).preview
                    }
                }.getOrNull()
            }
            if (result != null && state.widthDots == width && state.adjust == adjust) {
                state = state.copy(preview = result)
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

    private fun decodeImage(uri: Uri): Bitmap? {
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

    private fun s(@StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private companion object {
        const val KEY_ADDRESS = "printer_address"
    }
}
