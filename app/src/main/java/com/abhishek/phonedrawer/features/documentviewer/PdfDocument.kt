package com.abhishek.phonedrawer.features.documentviewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.util.LruCache
import androidx.annotation.ChecksSdkIntAtLeast
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.media.ThumbnailFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PdfHit(val page: Int, val areas: List<RectF>)

/** Android's own renderer, which allows one open page at a time; [lock] enforces that. */
class PdfDocument private constructor(private val renderer: PdfRenderer) {
    private val lock = Mutex()
    private var closed = false
    val pageCount = renderer.pageCount

    /** Width divided by height, read lazily because large files have thousands of pages. */
    private val ratios = HashMap<Int, Float>()
    private val cache = object : LruCache<String, Bitmap>(64 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    suspend fun ratio(page: Int): Float = ratios[page] ?: use { r ->
        r.openPage(page).use { it.width.toFloat() / it.height }.also { ratios[page] = it }
    } ?: 0.707f

    suspend fun render(page: Int, width: Int): Bitmap? {
        val key = "$page@$width"
        cache.get(key)?.let { return it }
        return use { r ->
            r.openPage(page).use { p ->
                // Very tall pages are capped so that one bitmap can never exhaust memory.
                val w = width.coerceIn(1, 3_000)
                val h = (w.toLong() * p.height / p.width).toInt().coerceIn(1, 6_000)
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(Color.WHITE)
                    p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put(key, it)
                }
            }
        }
    }

    /** Matches on one page; areas are fractions of the page size. */
    suspend fun search(page: Int, text: String): PdfHit? {
        if (!supportsText) return null
        return use { r ->
            r.openPage(page).use { p ->
                val areas = p.searchText(text).flatMap { it.bounds }.map { RectF(it.left / p.width, it.top / p.height, it.right / p.width, it.bottom / p.height) }
                if (areas.isEmpty()) null else PdfHit(page, areas)
            }
        }
    }

    suspend fun text(page: Int): String? = if (!supportsText) null else use { r -> r.openPage(page).use { p -> p.textContents.joinToString("\n") { it.text } } }

    private suspend fun <T> use(block: (PdfRenderer) -> T): T? = withContext(Dispatchers.IO) {
        lock.withLock { if (closed) null else runCatching { block(renderer) }.getOrNull() }
    }

    suspend fun close() = lock.withLock {
        if (!closed) {
            closed = true
            runCatching { renderer.close() }
            cache.evictAll()
        }
    }

    companion object {
        /** Text search, text extraction and passwords arrived in the platform renderer with Android 15. */
        @get:ChecksSdkIntAtLeast(api = 35)
        val supportsText: Boolean get() = Build.VERSION.SDK_INT >= 35

        suspend fun open(context: Context, key: String, password: String?): PdfDocument = withContext(Dispatchers.IO) {
            val descriptor = ThumbnailFetcher.openDescriptor(context, key) ?: throw StorageException(ErrorKind.NOT_FOUND)
            try {
                val renderer = if (Build.VERSION.SDK_INT >= 35 && password != null) {
                    PdfRenderer(descriptor, LoadParams.Builder().setPassword(password).build())
                } else {
                    PdfRenderer(descriptor)
                }
                PdfDocument(renderer)
            } catch (e: SecurityException) {
                descriptor.close()
                throw StorageException(if (password == null) ErrorKind.PASSWORD_REQUIRED else ErrorKind.WRONG_PASSWORD, cause = e)
            } catch (e: java.io.IOException) {
                descriptor.close()
                throw StorageException(ErrorKind.CORRUPTED, cause = e)
            }
        }
    }
}
