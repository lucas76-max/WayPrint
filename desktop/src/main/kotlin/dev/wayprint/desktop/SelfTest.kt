package dev.wayprint.desktop

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import kotlin.system.exitProcess

/** Headless checks for the encoder, text renderer and PDF renderer. */
object SelfTest {

    fun run() {
        System.setProperty("java.awt.headless", "true")
        try {
            encodeChecks()
            textCheck()
            pdfCheck()
            println("SELFTEST OK")
        } catch (error: Throwable) {
            println("SELFTEST FAILED: ${error.message}")
            exitProcess(1)
        }
    }

    private fun encodeChecks() {
        val white = BufferedImage(400, 100, BufferedImage.TYPE_INT_RGB)
        val g = white.createGraphics()
        g.color = Color.WHITE
        g.fillRect(0, 0, 400, 100)
        g.dispose()

        val raster = ImageEngine.raster(white, 384)
        check(raster.width == 384) { "largeur ${raster.width}" }
        val header = raster.payload
        check(header[0] == 0x1D.toByte() && header[1] == 0x76.toByte()) { "en-tête GS v 0" }
        val bytesPerRow = (header[4].toInt() and 0xFF) or ((header[5].toInt() and 0xFF) shl 8)
        check(bytesPerRow == 48) { "octets par ligne $bytesPerRow" }
        check(raster.payload.drop(8).all { it == 0.toByte() }) { "une page blanche ne doit avoir aucun point" }

        val black = BufferedImage(384, 10, BufferedImage.TYPE_INT_RGB)
        val gb = black.createGraphics()
        gb.color = Color.BLACK
        gb.fillRect(0, 0, 384, 10)
        gb.dispose()
        val blackRaster = ImageEngine.raster(black, 384)
        check(blackRaster.payload.drop(8).all { it == 0xFF.toByte() }) { "une page noire doit être pleine" }

        val gray = BufferedImage(384, 8, BufferedImage.TYPE_INT_RGB)
        val gg = gray.createGraphics()
        gg.color = Color(230, 230, 230)
        gg.fillRect(0, 0, 384, 8)
        gg.dispose()
        val cut = ImageEngine.raster(gray, 384, Adjust(threshold = 200))
        check(cut.payload.drop(8).all { it == 0.toByte() }) { "le seuil doit rendre le gris clair blanc" }

        val job = ImageEngine.job(raster, 15, 2)
        check(job.size == 4 + 2 + raster.payload.size * 2 + 8) { "taille du travail ${job.size}" }
        check(job[0] == 0x1D.toByte() && job[1] == 0x49.toByte() && job[2] == 0xF0.toByte() && job[3] == 15.toByte())
    }

    private fun textCheck() {
        val bitmap = ImageEngine.renderText(
            TextDoc(text = "Bonjour WayPrint", bold = true, align = TextAlign.CENTER, sizePt = 18),
            576,
        )
        check(bitmap.width == 576) { "largeur du texte" }
        check(bitmap.height > 40) { "hauteur du texte" }
    }

    private fun pdfCheck() {
        val file = File.createTempFile("wayprint-selftest", ".pdf")
        try {
            PDDocument().use { document ->
                document.addPage(PDPage(PDRectangle.A4))
                document.save(file)
            }
            PdfSource(file, 384).use { source ->
                check(source.pageCount == 1) { "nombre de pages" }
                val page = source.render(0)
                check(page.width == 384) { "largeur PDF ${page.width}" }
                check(page.height > 400) { "hauteur PDF ${page.height}" }
            }
        } finally {
            file.delete()
        }
    }
}
