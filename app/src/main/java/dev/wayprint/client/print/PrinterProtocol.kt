package dev.wayprint.client.print

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Wire format used by WalkPrint (YHK) printers.
 *
 * Raster:  1D 76 30 00 xL xH yL yH <packed rows>
 * Job:     GS I 0xF0 <density> | ESC @ | raster | 0A 0A 0A 0A
 *
 * Pixels are converted to gray with (R*38 + G*75 + B*15) >> 7 and dithered
 * column by column, the same way the official app does it.
 */
object PrinterProtocol {

    val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    private val CMD_DENSITY = byteArrayOf(0x1D, 0x49, 0xF0.toByte())
    private val CMD_INIT = byteArrayOf(0x1B, 0x40)
    private val CMD_FEED = byteArrayOf(0x0A, 0x0A, 0x0A, 0x0A)

    val CMD_STATUS = byteArrayOf(0x1E, 0x47, 0x03)
    val CMD_PAPER = byteArrayOf(0x1D, 0x67, 0x53)
    val CMD_SN = byteArrayOf(0x1D, 0x67, 0x39)

    data class Raster(
        val payload: ByteArray,
        val width: Int,
        val height: Int,
        val preview: Bitmap,
    )

    data class Adjust(
        val rotation: Int = 0,
        val brightness: Int = 0,
        val contrast: Int = 0,
        val invert: Boolean = false,
        val threshold: Int? = null,
    )

    fun render(source: Bitmap, widthDots: Int, adjust: Adjust = Adjust()): Raster {
        val prepared = applyAdjustments(source, adjust)
        val width = (widthDots.coerceIn(64, 1664) / 8) * 8
        val height = maxOf(1, (prepared.height.toFloat() * width / prepared.width).roundToInt())

        val scaled = Bitmap.createScaledBitmap(prepared, width, height, true)
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)

        // Gray buffer stored by columns, as in ImageUtil.convertDotData.
        val gray = Array(width) { IntArray(height) }
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val c = pixels[row + x]
                val alpha = (c ushr 24) and 0xFF
                // transparent pixels become white paper
                val r = (((c shr 16) and 0xFF) * alpha + 255 * (255 - alpha)) / 255
                val g = (((c shr 8) and 0xFF) * alpha + 255 * (255 - alpha)) / 255
                val b = ((c and 0xFF) * alpha + 255 * (255 - alpha)) / 255
                gray[x][y] = (r * 38 + g * 75 + b * 15) shr 7
            }
        }

        val dots = Array(width) { IntArray(height) }
        val cut = adjust.threshold
        if (cut != null) {
            for (x in 0 until width) {
                val column = gray[x]
                for (y in 0 until height) {
                    dots[x][y] = if (column[y] > cut) 0 else 1
                }
            }
        } else {
            for (x in 0 until width) {
                val column = gray[x]
                for (y in 0 until height) {
                    val old = column[y]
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

    /** Page de contrôle : bordure, titre, gris et diagonale. */
    fun testPage(widthDots: Int): Bitmap {
        val width = (widthDots.coerceIn(64, 1664) / 8) * 8
        val height = (width * 1.15f).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = width / 128f
        }
        canvas.drawRect(width * 0.03f, width * 0.03f, width * 0.97f, height - width * 0.03f, border)

        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = width / 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("WayPrint", width * 0.08f, height * 0.17f, title)

        val body = Paint(title).apply {
            textSize = width / 28f
            typeface = Typeface.SANS_SERIF
        }
        canvas.drawText("Test page", width * 0.08f, height * 0.25f, body)
        canvas.drawText("If you can read this, the link works.", width * 0.08f, height * 0.32f, body)

        val cell = width * 0.12f
        var x = width * 0.08f
        val y = height * 0.43f
        for (value in intArrayOf(0, 64, 128, 192, 255)) {
            val paint = Paint().apply { color = Color.rgb(value, value, value) }
            canvas.drawRect(x, y, x + cell, y + cell, paint)
            x += cell * 1.1f
        }

        val line = Paint().apply {
            color = Color.BLACK
            strokeWidth = width / 160f
        }
        canvas.drawLine(width * 0.08f, height * 0.78f, width * 0.92f, height * 0.9f, line)
        return bitmap
    }

    fun buildJob(raster: Raster, density: Int, copies: Int): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(CMD_DENSITY)
        output.write(density.coerceIn(0, 30))
        output.write(CMD_INIT)
        repeat(copies.coerceAtLeast(1)) {
            output.write(raster.payload)
            output.write(CMD_FEED)
        }
        return output.toByteArray()
    }

    private fun applyAdjustments(source: Bitmap, adjust: Adjust): Bitmap {
        var bitmap = source
        if (adjust.rotation % 360 != 0) {
            val matrix = Matrix().apply { postRotate((adjust.rotation % 360).toFloat()) }
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
        if (adjust.brightness != 0 || adjust.contrast != 0 || adjust.invert) {
            val scale = 1f + adjust.contrast.coerceIn(-100, 100) / 100f
            val translate = 128f * (1f - scale) + adjust.brightness.coerceIn(-100, 100) * 2.55f
            val matrix = ColorMatrix(
                floatArrayOf(
                    scale, 0f, 0f, 0f, translate,
                    0f, scale, 0f, 0f, translate,
                    0f, 0f, scale, 0f, translate,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
            if (adjust.invert) {
                matrix.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            -1f, 0f, 0f, 0f, 255f,
                            0f, -1f, 0f, 0f, 255f,
                            0f, 0f, -1f, 0f, 255f,
                            0f, 0f, 0f, 1f, 0f,
                        )
                    )
                )
            }
            val adjusted = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(adjusted)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            }
            canvas.drawBitmap(bitmap, 0f, 0f, paint)
            bitmap = adjusted
        }
        return bitmap
    }

    private fun clamp(value: Int): Int = value.coerceIn(0, 255)

    private fun preview(dots: Array<IntArray>, width: Int, height: Int): Bitmap {
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                pixels[y * width + x] = if (dots[x][y] == 1) Color.BLACK else Color.WHITE
            }
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        val maxWidth = 640
        return if (width <= maxWidth) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, maxWidth, maxOf(1, height * maxWidth / width), true)
        }
    }
}
