package dev.wayprint.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.io.File

enum class Phase { Idle, Scanning, Connecting, Connected, Printing }

enum class Source { NONE, IMAGE, DOCUMENT, TEXT }

data class StatusInfo(
    val serial: String? = null,
    val dpi: Int? = null,
    val voltage: Double? = null,
    val paper: Boolean? = null,
    val errors: List<String> = emptyList(),
) {
    val battery: Int?
        get() = voltage?.let { (((it - 3.2) / 1.0) * 100).toInt().coerceIn(0, 100) }
}

class Controller(private val scope: CoroutineScope) {

    var phase by mutableStateOf(Phase.Idle)
        private set
    var devices by mutableStateOf<List<BtDevice>>(emptyList())
        private set
    var printerName by mutableStateOf<String?>(null)
        private set
    var printerMac by mutableStateOf<String?>(null)
        private set
    var status by mutableStateOf(StatusInfo())
        private set

    var image by mutableStateOf<BufferedImage?>(null)
        private set
    var preview by mutableStateOf<BufferedImage?>(null)
        private set
    var source by mutableStateOf(Source.NONE)
        private set
    var fileName by mutableStateOf<String?>(null)
        private set
    var pages by mutableStateOf(0)
        private set
    var pagesDone by mutableStateOf(0)
        private set

    var widthDots by mutableStateOf(576)
        private set
    var density by mutableStateOf(15)
        private set
    var copies by mutableStateOf(1)
        private set
    var adjust by mutableStateOf(Adjust())
        private set
    var textDoc by mutableStateOf(TextDoc())
        private set

    var message by mutableStateOf<String?>(null)
        private set
    var busyLabel by mutableStateOf<String?>(null)
        private set

    private var link: RfcommPrinter? = null
    private var pdf: PdfSource? = null
    private var pdfFile: File? = null
    private var previewJob: Job? = null

    // --- Printer -------------------------------------------------------------

    fun scan() {
        if (phase == Phase.Scanning) return
        phase = Phase.Scanning
        busyLabel = "Recherche Bluetooth…"
        scope.launch(Dispatchers.IO) {
            val found = runCatching { Bluetooth.scan() }.getOrDefault(emptyList())
            devices = found
            busyLabel = null
            phase = if (link != null) Phase.Connected else Phase.Idle
            if (found.isEmpty()) message = "Aucune imprimante trouvée. Vérifiez qu'elle est allumée."
        }
    }

    fun connect(device: BtDevice) {
        if (phase == Phase.Connecting || phase == Phase.Printing) return
        phase = Phase.Connecting
        busyLabel = "Appairage…"
        message = null

        scope.launch(Dispatchers.IO) {
            runCatching { Bluetooth.pair(device.mac) { } }
            busyLabel = "Connexion…"
            var failure: Exception? = null
            for (channel in 1..6) {
                try {
                    val candidate = RfcommPrinter(device.mac, channel)
                    candidate.connect()
                    link?.close()
                    link = candidate
                    failure = null
                    break
                } catch (error: Exception) {
                    failure = error
                }
            }
            val active = link
            if (active == null) {
                phase = Phase.Idle
                busyLabel = null
                message = "Connexion impossible : ${failure?.message ?: "aucun canal SPP"}"
                return@launch
            }
            printerName = device.name
            printerMac = device.mac
            val raw = runCatching { active.query(CMD_STATUS, CMD_PAPER, CMD_SN) }.getOrNull()
            status = parseStatus(raw)
            busyLabel = null
            phase = Phase.Connected
            message = "Connecté à ${device.name}"
        }
    }

    fun disconnect() {
        link?.close()
        link = null
        phase = Phase.Idle
        printerName = null
        printerMac = null
        status = StatusInfo()
    }

    fun refreshStatus() {
        val active = link ?: return
        scope.launch(Dispatchers.IO) {
            val raw = runCatching { active.query(CMD_STATUS, CMD_PAPER, CMD_SN) }.getOrNull()
            status = parseStatus(raw)
        }
    }

    // --- Content -------------------------------------------------------------

    fun chooseImage(file: File) {
        scope.launch(Dispatchers.IO) {
            val loaded = runCatching { ImageEngine.load(file) }.getOrNull()
            if (loaded == null) {
                message = "Impossible de lire cette image."
                return@launch
            }
            closePdf()
            image = loaded
            source = Source.IMAGE
            fileName = file.name
            pages = 0
            pagesDone = 0
            refreshPreview()
        }
    }

    fun choosePdf(file: File) {
        scope.launch(Dispatchers.IO) {
            val loaded = runCatching { PdfSource(file, widthDots) }.getOrNull()
            if (loaded == null) {
                message = "Impossible d'ouvrir ce PDF."
                return@launch
            }
            closePdf()
            pdf = loaded
            pdfFile = file
            source = Source.DOCUMENT
            fileName = file.name
            pages = loaded.pageCount
            pagesDone = 0
            image = runCatching { loaded.render(0) }.getOrNull()
            refreshPreview()
        }
    }

    fun setText(doc: TextDoc) {
        textDoc = doc
        source = Source.TEXT
        closePdf()
        image = null
        fileName = null
        pages = 0
        preview = null
    }

    fun setWidth(dots: Int) {
        if (dots == widthDots) return
        widthDots = dots
        if (source == Source.DOCUMENT) {
            val file = pdfFile ?: return
            scope.launch(Dispatchers.IO) {
                closePdf()
                val reopened = runCatching { PdfSource(file, dots) }.getOrNull() ?: return@launch
                pdf = reopened
                image = runCatching { reopened.render(0) }.getOrNull()
                refreshPreview()
            }
        } else {
            refreshPreview()
        }
    }

    fun changeDensity(value: Int) {
        density = value.coerceIn(0, 30)
    }

    fun changeCopies(value: Int) {
        copies = value.coerceIn(1, 20)
    }

    fun changeAdjust(value: Adjust) {
        adjust = value
        refreshPreview()
    }

    fun rotate() {
        changeAdjust(adjust.copy(rotation = (adjust.rotation + 90) % 360))
    }

    fun resetAdjust() {
        changeAdjust(Adjust())
    }

    // --- Printing ------------------------------------------------------------

    fun print() {
        val active = link ?: run {
            message = "Connectez d'abord une imprimante."
            return
        }
        if (phase == Phase.Printing) return
        if (source == Source.NONE || (source == Source.TEXT && textDoc.text.isBlank())) return

        phase = Phase.Printing
        pagesDone = 0
        message = null
        val jobWidth = widthDots
        val jobDensity = density
        val jobCopies = copies
        val jobAdjust = adjust

        scope.launch(Dispatchers.IO) {
            try {
                when (source) {
                    Source.DOCUMENT -> {
                        val document = pdf ?: error("PDF non chargé")
                        pages = document.pageCount
                        for (index in 0 until document.pageCount) {
                            val bitmap = document.render(index)
                            send(active, bitmap, jobWidth, jobDensity, jobCopies, jobAdjust)
                            pagesDone = index + 1
                        }
                    }

                    Source.TEXT -> {
                        val bitmap = ImageEngine.renderText(textDoc, jobWidth)
                        send(active, bitmap, jobWidth, jobDensity, jobCopies, jobAdjust)
                    }

                    Source.IMAGE -> {
                        val bitmap = image ?: error("Image non chargée")
                        send(active, bitmap, jobWidth, jobDensity, jobCopies, jobAdjust)
                    }

                    Source.NONE -> Unit
                }
                message = "Impression envoyée."
                phase = Phase.Connected
            } catch (error: Exception) {
                message = "Impression impossible : ${error.message}"
                phase = Phase.Connected
            }
        }
    }

    fun printTestPage() {
        val active = link ?: run {
            message = "Connectez d'abord une imprimante."
            return
        }
        if (phase == Phase.Printing) return
        phase = Phase.Printing
        scope.launch(Dispatchers.IO) {
            try {
                val bitmap = ImageEngine.testPage(widthDots)
                send(active, bitmap, widthDots, density, 1, Adjust())
                message = "Page de test envoyée."
                phase = Phase.Connected
            } catch (error: Exception) {
                message = "Impression impossible : ${error.message}"
                phase = Phase.Connected
            }
        }
    }

    fun clearMessage() {
        message = null
    }

    fun dispose() {
        previewJob?.cancel()
        closePdf()
        link?.close()
        link = null
    }

    private fun send(
        active: RfcommPrinter,
        bitmap: BufferedImage,
        width: Int,
        density: Int,
        copies: Int,
        adjust: Adjust,
    ) {
        val raster = ImageEngine.raster(bitmap, width, adjust)
        val job = ImageEngine.job(raster, density, copies)
        active.write(job)
    }

    private fun refreshPreview() {
        previewJob?.cancel()
        previewJob = scope.launch(Dispatchers.Default) {
            delay(120)
            val bitmap = image ?: return@launch
            val result = runCatching { ImageEngine.raster(bitmap, widthDots, adjust).preview }.getOrNull()
            withContext(Dispatchers.Main) { preview = result }
        }
    }

    private fun closePdf() {
        runCatching { pdf?.close() }
        pdf = null
        pdfFile = null
    }

    private companion object {
        val CMD_STATUS = byteArrayOf(0x1E, 0x47, 0x03)
        val CMD_PAPER = byteArrayOf(0x1D, 0x67, 0x53)
        val CMD_SN = byteArrayOf(0x1D, 0x67, 0x39)
    }
}

fun parseStatus(text: String?): StatusInfo {
    if (text.isNullOrBlank()) return StatusInfo()
    val dpi = Regex("(?i)DPI\\s*[=: ]\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()
    val volt = Regex("(?i)VOLT\\s*[=: ]\\s*([\\d.]+)").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
    val serial = Regex("(?i)(?:SN|S/N)\\s*[=: ]\\s*([A-Za-z0-9-]+)").find(text)?.groupValues?.get(1)
    val errors = mutableSetOf<String>()
    Regex("(?i)(?:err|error)\\s*[=: ]\\s*([0-9a-f]{2})").findAll(text).forEach {
        when (it.groupValues[1].lowercase()) {
            "02" -> errors.add("Capot ouvert")
            "04" -> errors.add("Surchauffe")
            "10" -> errors.add("Papier absent")
        }
    }
    val lower = text.lowercase()
    if ("no paper" in lower) errors.add("Papier absent")
    val paper = when {
        "Papier absent" in errors -> false
        "paper ok" in lower -> true
        else -> null
    }
    return StatusInfo(serial, dpi, volt, paper, errors.toList())
}
