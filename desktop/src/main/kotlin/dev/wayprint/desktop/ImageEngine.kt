package dev.wayprint.desktop

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.roundToInt

data class Adjust(
    val rotation: Int = 0,
    val brightness: Int = 0,
    val contrast: Int = 0,
    val invert: Boolean = false,
    val threshold: Int? = null,
)

data class Raster(
    val payload: ByteArray,
    val width: Int,
    val height: Int,
    val preview: BufferedImage,
)

data class TextDoc(
    val text: String = "",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val align: TextAlign = TextAlign.LEFT,
    val family: String = Font.SANS_SERIF,
    val sizePt: Int = 16,
)

enum class TextAlign { LEFT, CENTER, RIGHT }

object ImageEngine {

    private val cmdDensity = byteArrayOf(0x1D, 0x49, 0xF0.toByte())
    private val cmdInit = byteArrayOf(0x1B, 0x40)
    private val cmdFeed = byteArrayOf(0x0A, 0x0A, 0x0A, 0x0A)

    fun load(file: File): BufferedImage =
        ImageIO.read(file) ?: throw IllegalArgumentException("Format d'image non reconnu")

    fun renderText(doc: TextDoc, widthDots: Int): BufferedImage {
        val width = (widthDots.coerceIn(64, 1664) / 8) * 8
        val padding = width / 24
        val size = (doc.sizePt.coerceIn(8, 48) * (width / 384f) * 1.5f).roundToInt().coerceAtLeast(8)
        var style = Font.PLAIN
        if (doc.bold) style = style or Font.BOLD
        if (doc.italic) style = style or Font.ITALIC
        val font = Font(doc.family, style, size)

        val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB)
        val metrics = probe.createGraphics().getFontMetrics(font)
        val maxWidth = width - 2 * padding
        val lines = wrap(doc.text, metrics, maxWidth)
        val lineHeight = metrics.height
        val height = (lines.size * lineHeight + 2 * padding).coerceAtLeast(width / 2)

        val bitmap = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = bitmap.createGraphics()
        g.color = Color.WHITE
        g.fillRect(0, 0, width, height)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.font = font
        g.color = Color.BLACK
        var y = padding + metrics.ascent
        for (line in lines) {
            val x = when (doc.align) {
                TextAlign.LEFT -> padding
                TextAlign.CENTER -> (width - metrics.stringWidth(line)) / 2
                TextAlign.RIGHT -> width - padding - metrics.stringWidth(line)
            }
            g.drawString(line, x, y)
            y += lineHeight
        }
        g.dispose()
        return bitmap
    }

    fun testPage(widthDots: Int): BufferedImage {
        val width = (widthDots.coerceIn(64, 1664) / 8) * 8
        val height = (width * 1.15f).toInt()
        val bitmap = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = bitmap.createGraphics()
        g.color = Color.WHITE
        g.fillRect(0, 0, width, height)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color.BLACK
        g.stroke = BasicStroke(width / 128f)
        g.drawRect((width * 0.03f).toInt(), (width * 0.03f).toInt(), (width * 0.94f).toInt(), (height - width * 0.06f).toInt())

        g.font = Font(Font.SANS_SERIF, Font.BOLD, width / 15)
        g.drawString("WayPrint", (width * 0.08f).toInt(), (height * 0.17f).toInt())
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, width / 28)
        g.drawString("Page de test", (width * 0.08f).toInt(), (height * 0.25f).toInt())
        g.drawString("Si cette phrase est lisible, la liaison fonctionne.", (width * 0.08f).toInt(), (height * 0.32f).toInt())

        val cell = (width * 0.12f).toInt()
        var x = (width * 0.08f).toInt()
        val y = (height * 0.43f).toInt()
        for (value in intArrayOf(0, 64, 128, 192, 255)) {
            g.color = Color(value, value, value)
            g.fillRect(x, y, cell, cell)
            x += (cell * 1.1f).toInt()
        }
        g.color = Color.BLACK
        g.stroke = BasicStroke(width / 160f)
        g.drawLine((width * 0.08f).toInt(), (height * 0.78f).toInt(), (width * 0.92f).toInt(), (height * 0.9f).toInt())
        g.dispose()
        return bitmap
    }

    fun raster(source: BufferedImage, widthDots: Int, adjust: Adjust = Adjust()): Raster {
        val prepared = applyAdjustments(source, adjust)
        val width = (widthDots.coerceIn(64, 1664) / 8) * 8
        val height = maxOf(1, (prepared.height.toFloat() * width / prepared.width).roundToInt())
        val scaled = scaleToWidth(prepared, width, height)

        val gray = Array(width) { IntArray(height) }
        val row = IntArray(width)
        for (y in 0 until height) {
            scaled.getRGB(0, y, width, 1, row, 0, width)
            for (x in 0 until width) {
                val c = row[x]
                val r = (c shr 16) and 0xFF
                val gg = (c shr 8) and 0xFF
                val b = c and 0xFF
                var value = (r * 38 + gg * 75 + b * 15) shr 7
                value = (((value - 128) * (1f + adjust.contrast.coerceIn(-100, 100) / 100f)) + 128 +
                    adjust.brightness.coerceIn(-100, 100) * 2.55f).roundToInt().coerceIn(0, 255)
                if (adjust.invert) value = 255 - value
                gray[x][y] = value
            }
        }

        val dots = Array(width) { IntArray(height) }
        val cut = adjust.threshold
        if (cut != null) {
            for (x in 0 until width) {
                for (y in 0 until height) dots[x][y] = if (gray[x][y] > cut) 0 else 1
            }
        } else {
            for (x in 0 until width) {
                for (y in 0 until height) {
                    val old = gray[x][y]
                    val dot = if (old > 127) 0 else 1
                    val err = old - if (dot == 0) 255 else 0
                    dots[x][y] = dot
                    if (x + 1 < width) {
                        val next = gray[x + 1]
                        if (y > 0) next[y - 1] = clamp(next[y - 1] + err * 3 / 16)
                        next[y] = clamp(next[y] + err * 5 / 16)
                        if (y + 1 < height) {
                            next[y + 1] = clamp(next[y + 1] + err * 7 / 16)
                            next[y + 1] = clamp(next[y + 1] + err / 16)
                        }
                    }
                }
            }
        }

        val bytesPerRow = width / 8
        val out = ByteArray(8 + bytesPerRow * height)
        out[0] = 0x1D
        out[1] = 0x76
        out[2] = 0x30
        out[3] = 0x00
        out[4] = (bytesPerRow and 0xFF).toByte()
        out[5] = ((bytesPerRow shr 8) and 0xFF).toByte()
        out[6] = (height and 0xFF).toByte()
        out[7] = ((height shr 8) and 0xFF).toByte()
        var index = 8
        for (y in 0 until height) {
            for (block in 0 until bytesPerRow) {
                var value = 0
                for (bit in 0 until 8) {
                    if (dots[block * 8 + bit][y] == 1) value = value or (1 shl (7 - bit))
                }
                out[index++] = value.toByte()
            }
        }
        return Raster(out, width, height, preview(dots, width, height))
    }

    fun job(raster: Raster, density: Int, copies: Int): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(cmdDensity)
        output.write(density.coerceIn(0, 30))
        output.write(cmdInit)
        repeat(copies.coerceAtLeast(1)) {
            output.write(raster.payload)
            output.write(cmdFeed)
        }
        return output.toByteArray()
    }

    private fun preview(dots: Array<IntArray>, width: Int, height: Int): BufferedImage {
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                pixels[y * width + x] = if (dots[x][y] == 1) 0x000000 else 0xFFFFFF
            }
        }
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        image.setRGB(0, 0, width, height, pixels, 0, width)
        val maxWidth = 640
        return if (width <= maxWidth) image else scaleToWidth(image, maxWidth, maxOf(1, height * maxWidth / width))
    }

    private fun applyAdjustments(source: BufferedImage, adjust: Adjust): BufferedImage {
        var bitmap = source
        if (adjust.rotation % 360 != 0) {
            val degrees = Math.toRadians((adjust.rotation % 360).toDouble())
            val w = bitmap.width
            val h = bitmap.height
            val rotated = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            val g = rotated.createGraphics()
            g.color = Color.WHITE
            g.fillRect(0, 0, w, h)
            g.rotate(degrees, w / 2.0, h / 2.0)
            val offsetX = (w - h) / 2
            val offsetY = (h - w) / 2
            g.drawImage(bitmap, offsetX, offsetY, null)
            g.dispose()
            bitmap = rotated
        }
        return bitmap
    }

    private fun scaleToWidth(source: BufferedImage, width: Int, height: Int): BufferedImage {
        val scaled = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = scaled.createGraphics()
        g.color = Color.WHITE
        g.fillRect(0, 0, width, height)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(source, 0, 0, width, height, null)
        g.dispose()
        return scaled
    }

    private fun wrap(text: String, metrics: java.awt.FontMetrics, maxWidth: Int): List<String> {
        if (text.isBlank()) return listOf("")
        val lines = mutableListOf<String>()
        for (paragraph in text.split('\n')) {
            if (paragraph.isBlank()) {
                lines.add("")
                continue
            }
            var current = StringBuilder()
            for (word in paragraph.split(' ')) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (metrics.stringWidth(candidate) <= maxWidth) {
                    current = StringBuilder(candidate)
                } else {
                    if (current.isNotEmpty()) lines.add(current.toString())
                    current = StringBuilder(word)
                }
            }
            lines.add(current.toString())
        }
        return lines
    }

    private fun clamp(v: Int) = v.coerceIn(0, 255)
}

class PdfSource(file: File, private val widthDots: Int) : Closeable {

    private val document = PDDocument.load(file)
    private val renderer = PDFRenderer(document)

    val pageCount: Int
        get() = document.numberOfPages

    fun render(index: Int): BufferedImage {
        val page = document.getPage(index)
        val scale = widthDots.toFloat() / page.cropBox.width
        return renderer.renderImage(index, scale)
    }

    override fun close() {
        runCatching { document.close() }
    }
}
