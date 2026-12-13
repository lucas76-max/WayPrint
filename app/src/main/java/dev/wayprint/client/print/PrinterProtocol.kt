package dev.wayprint.client.print

import android.graphics.Bitmap
import android.graphics.Color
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
    val CMD_SN = byteArrayOf(0x1D, 0x67, 0x39)

    data class Raster(
        val payload: ByteArray,
        val width: Int,
        val height: Int,
        val preview: Bitmap,
    )

    fun render(source: Bitmap, widthDots: Int): Raster {
        val width = (widthDots.coerceIn(64, 1664) / 8) * 8
        val height = maxOf(1, (source.height.toFloat() * width / source.width).roundToInt())

        val scaled = Bitmap.createScaledBitmap(source, width, height, true)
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
