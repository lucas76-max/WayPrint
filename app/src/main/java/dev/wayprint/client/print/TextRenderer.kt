package dev.wayprint.client.print

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

enum class TextAlign { LEFT, CENTER, RIGHT }

enum class TextFont { SANS, SERIF, MONO }

data class TextDoc(
    val text: String = "",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val align: TextAlign = TextAlign.LEFT,
    val font: TextFont = TextFont.SANS,
    val sizePt: Int = 16,
)

/** Draws formatted text as a black and white bitmap, ready for the raster encoder. */
object TextRenderer {

    fun render(doc: TextDoc, widthDots: Int): Bitmap {
        val width = (widthDots.coerceIn(64, 1664) / 8) * 8
        val padding = width / 24
        val textPaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = doc.sizePt.coerceIn(8, 48) * (width / 384f) * 1.5f
            typeface = Typeface.create(family(doc.font), style(doc.bold, doc.italic))
        }

        val builder = StaticLayout.Builder
            .obtain(doc.text, 0, doc.text.length, textPaint, (width - 2 * padding).coerceAtLeast(8))
            .setAlignment(
                when (doc.align) {
                    TextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
                    TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
                    TextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                }
            )
            .setLineSpacing(0f, 1.15f)
            .setIncludePad(false)
        val layout = builder.build()

        val height = (layout.height + 2 * padding).coerceAtLeast(width / 2)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.translate(padding.toFloat(), padding.toFloat())
        layout.draw(canvas)
        return bitmap
    }

    private fun family(font: TextFont): String = when (font) {
        TextFont.SANS -> "sans-serif"
        TextFont.SERIF -> "serif"
        TextFont.MONO -> "monospace"
    }

    private fun style(bold: Boolean, italic: Boolean): Int {
        var flags = Typeface.NORMAL
        if (bold) flags = flags or Typeface.BOLD
        if (italic) flags = flags or Typeface.ITALIC
        return flags
    }
}
