package dev.wayprint.client.print

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import java.io.Closeable
import java.io.IOException
import kotlin.math.roundToInt

/** Renders PDF pages to bitmaps with the Android PdfRenderer. */
class PdfDocument(context: Context, uri: Uri) : Closeable {

    private val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
        ?: throw IOException("Cannot open this PDF")
    private val renderer = PdfRenderer(descriptor)

    val pageCount: Int
        get() = renderer.pageCount

    fun renderPage(index: Int, widthDots: Int): Bitmap {
        val width = (widthDots.coerceIn(64, 1664) / 8) * 8
        val page = renderer.openPage(index)
        try {
            val height = maxOf(1, (width.toFloat() * page.height / page.width).roundToInt())
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            return bitmap
        } finally {
            page.close()
        }
    }

    override fun close() {
        runCatching { renderer.close() }
        runCatching { descriptor.close() }
    }
}
