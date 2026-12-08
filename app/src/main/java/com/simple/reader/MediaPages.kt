package com.simple.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.roundToInt

internal abstract class MediaPages : Closeable {
    abstract val count: Int
    abstract fun render(index: Int, width: Int, height: Int): Bitmap
    override fun close() = Unit

    companion object {
        private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")
        private val imageTypes = setOf("image/jpeg", "image/png", "image/webp")

        fun detect(file: File, name: String, mime: String?): BookFormat {
            val extension = name.substringAfterLast('.', "").lowercase()
            val pdfHeader = file.inputStream().buffered().use {
                it.read() == '%'.code && it.read() == 'P'.code && it.read() == 'D'.code &&
                    it.read() == 'F'.code && it.read() == '-'.code
            }
            return when {
                pdfHeader || extension == "pdf" || mime == "application/pdf" -> BookFormat.PDF
                extension in imageExtensions || mime in imageTypes -> BookFormat.IMAGE
                else -> BookFormat.TEXT
            }
        }

        fun open(file: File, format: BookFormat): MediaPages {
            if (format == BookFormat.IMAGE) return ImagePages(file)
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (e: Exception) {
                descriptor.close()
                throw e
            }
            return PdfPages(renderer)
        }
    }
}

private fun fittedSize(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
    val scale = minOf(maxWidth.toFloat() / width, maxHeight.toFloat() / height)
    return (width * scale).roundToInt().coerceAtLeast(1) to
        (height * scale).roundToInt().coerceAtLeast(1)
}

private class PdfPages(private val renderer: PdfRenderer) : MediaPages() {
    override val count = renderer.pageCount

    override fun render(index: Int, width: Int, height: Int): Bitmap = renderer.openPage(index).use { page ->
        val (w, h) = fittedSize(page.width, page.height, width, height)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        } catch (e: Exception) {
            bitmap.recycle()
            throw e
        }
    }

    override fun close() = renderer.close()
}

private class ImagePages(private val file: File) : MediaPages() {
    private val bounds = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        BitmapFactory.decodeFile(file.path, this)
        if (outWidth <= 0 || outHeight <= 0) throw IOException()
    }
    override val count = 1

    override fun render(index: Int, width: Int, height: Int): Bitmap {
        val (w, h) = fittedSize(bounds.outWidth, bounds.outHeight, width, height)
        var sample = 1
        while (bounds.outWidth / sample > w || bounds.outHeight / sample > h) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException()
    }
}

internal class MediaPageView(context: Context, private val document: MediaPages, start: Int) : PagedView(context) {
    private val worker = Executors.newSingleThreadExecutor()
    private var render: Future<*>? = null
    private var generation = 0
    private var closed = false
    private var page: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val target = RectF()
    val count = document.count
    var index = start.coerceIn(0, count - 1)
        private set
    var onRenderError: (() -> Unit)? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        renderPage()
    }

    override fun next() = goTo(index + 1)
    override fun prev() = goTo(index - 1)

    fun goTo(destination: Int) {
        if (destination !in 0 until count || destination == index) return
        index = destination
        renderPage()
        onTurn?.invoke()
    }

    private fun renderPage() {
        if (closed || width <= 0 || height <= 0) return
        val request = ++generation
        val current = index
        val w = width.coerceAtMost(2048)
        val h = height.coerceAtMost(2048)
        render?.cancel(false)
        render = worker.submit {
            val bitmap = try {
                document.render(current, w, h)
            } catch (_: Exception) {
                null
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (!closed && request == generation) {
                    page = bitmap
                    invalidate()
                    if (bitmap == null) onRenderError?.invoke()
                } else bitmap?.recycle()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val bitmap = page ?: return
        val (w, h) = fittedSize(bitmap.width, bitmap.height, width, height)
        val x = (width - w) / 2f
        val y = (height - h) / 2f
        target.set(x, y, x + w, y + h)
        canvas.drawBitmap(bitmap, null, target, paint)
    }

    fun close() {
        closed = true
        page = null
        render?.cancel(false)
        worker.execute { document.close() }
        worker.shutdown()
    }
}
