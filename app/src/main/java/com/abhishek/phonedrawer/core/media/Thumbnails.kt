package com.abhishek.phonedrawer.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Size
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import androidx.core.graphics.drawable.toBitmap
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import java.io.File
import java.security.MessageDigest

/** Coil model for files whose preview has to be produced first: video, audio, PDF and APK. */
data class ThumbnailRequest(val key: String, val type: FileType, val lastModified: Long, val size: Long) {
    companion object {
        /** Null when the type has no preview. Images are loaded by Coil directly. */
        fun modelFor(node: FileNode): Any? = when (node.type) {
            FileType.IMAGE -> node.ref.localPath?.let(::File) ?: Uri.parse(node.key)
            FileType.VIDEO, FileType.AUDIO, FileType.PDF, FileType.APK ->
                ThumbnailRequest(node.key, node.type, node.lastModified, node.size)
            else -> null
        }
    }
}

/** Generated previews on disk, trimmed to a user-defined size, oldest first. */
class ThumbnailCache(private val dir: File) {
    @Volatile var maxBytes: Long = 128L * 1024 * 1024
    private var writes = 0

    private fun file(request: ThumbnailRequest): File {
        val id = MessageDigest.getInstance("SHA-1")
            .digest("${request.key}|${request.lastModified}|${request.size}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(dir, id)
    }

    fun get(request: ThumbnailRequest): Bitmap? {
        val file = file(request)
        if (!file.exists()) return null
        file.setLastModified(System.currentTimeMillis())
        return BitmapFactory.decodeFile(file.path)
    }

    fun put(request: ThumbnailRequest, bitmap: Bitmap) {
        dir.mkdirs()
        val target = file(request)
        val temp = File(dir, "${target.name}.tmp")
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        runCatching {
            temp.outputStream().use { bitmap.compress(format, 80, it) }
            temp.renameTo(target)
        }.onFailure { temp.delete() }
        if (++writes % 50 == 0) trim()
    }

    fun size(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    @Synchronized
    fun trim() {
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes) break
            total -= file.length()
            file.delete()
        }
    }
}

class ThumbnailFetcher(
    private val context: Context,
    private val request: ThumbnailRequest,
    private val cache: ThumbnailCache,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val cached = cache.get(request)
        val bitmap = cached ?: runCatching { create() }.getOrNull()?.also { cache.put(request, it) } ?: return null
        return ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = if (cached != null) DataSource.DISK else DataSource.MEMORY)
    }

    private fun create(): Bitmap? = when (request.type) {
        FileType.VIDEO -> video()
        FileType.AUDIO -> albumArt(context, request.key, EDGE)
        FileType.PDF -> pdf()
        FileType.APK -> apk()
        else -> null
    }

    private fun video(): Bitmap? {
        val path = StorageRef.parse(request.key).localPath
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && path != null) {
            runCatching { return android.media.ThumbnailUtils.createVideoThumbnail(File(path), Size(EDGE, EDGE), null) }
        }
        return retriever(context, request.key) { r ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                r.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, EDGE, EDGE)
            } else {
                r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { scale(it) }
            }
        }
    }

    private fun pdf(): Bitmap? = openDescriptor(context, request.key)?.use { fd ->
        PdfRenderer(fd).use { renderer ->
            renderer.openPage(0).use { page ->
                val scale = EDGE.toFloat() / maxOf(page.width, page.height)
                val bitmap = Bitmap.createBitmap(
                    (page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
                )
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            }
        }
    }

    private fun apk(): Bitmap? {
        val path = StorageRef.parse(request.key).localPath ?: return null
        val info = context.packageManager.getPackageArchiveInfo(path, 0)?.applicationInfo ?: return null
        info.sourceDir = path
        info.publicSourceDir = path
        return info.loadIcon(context.packageManager).toBitmap(192, 192)
    }

    class Factory(private val context: Context, private val cache: ThumbnailCache) : Fetcher.Factory<ThumbnailRequest> {
        override fun create(data: ThumbnailRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            ThumbnailFetcher(context, data, cache)
    }

    class RequestKeyer : Keyer<ThumbnailRequest> {
        override fun key(data: ThumbnailRequest, options: Options) = "thumb:${data.key}:${data.lastModified}:${data.size}"
    }

    companion object {
        const val EDGE = 384

        private fun scale(bitmap: Bitmap): Bitmap {
            val factor = EDGE.toFloat() / maxOf(bitmap.width, bitmap.height)
            return if (factor >= 1) bitmap else Bitmap.createScaledBitmap(bitmap, (bitmap.width * factor).toInt().coerceAtLeast(1), (bitmap.height * factor).toInt().coerceAtLeast(1), true)
        }

        fun openDescriptor(context: Context, key: String): ParcelFileDescriptor? =
            StorageRef.parse(key).localPath?.let { ParcelFileDescriptor.open(File(it), ParcelFileDescriptor.MODE_READ_ONLY) }
                ?: context.contentResolver.openFileDescriptor(Uri.parse(key), "r")

        fun <T> retriever(context: Context, key: String, block: (MediaMetadataRetriever) -> T): T {
            val retriever = MediaMetadataRetriever()
            try {
                val path = StorageRef.parse(key).localPath
                if (path != null) retriever.setDataSource(path) else retriever.setDataSource(context, Uri.parse(key))
                return block(retriever)
            } finally {
                runCatching { retriever.release() }
            }
        }

        fun albumArt(context: Context, key: String, edge: Int): Bitmap? = retriever(context, key) { r ->
            val bytes = r.embeddedPicture ?: return@retriever null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val options = BitmapFactory.Options().apply {
                inSampleSize = maxOf(1, Integer.highestOneBit(maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / edge)))
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }
    }
}
