package com.abhishek.phonedrawer.core.media

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** A labelled value read from the file itself. Values that are missing are simply not listed. */
data class MetadataEntry(val label: Int, val value: String, val sensitive: Boolean = false)

@Singleton
class MetadataReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val gateway: StorageGateway,
    private val dispatchers: AppDispatchers,
) {
    suspend fun read(node: FileNode): List<MetadataEntry> = withContext(dispatchers.io) {
        runCatching {
            when (node.type) {
                FileType.IMAGE -> image(node)
                FileType.VIDEO -> video(node)
                FileType.AUDIO -> audio(node)
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
    }

    private fun image(node: FileNode): List<MetadataEntry> = buildList {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        gateway.openInput(node.ref).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth > 0) {
            add(MetadataEntry(R.string.meta_dimensions, "${bounds.outWidth} × ${bounds.outHeight}"))
            val mp = bounds.outWidth.toLong() * bounds.outHeight / 1_000_000.0
            add(MetadataEntry(R.string.meta_resolution, context.getString(R.string.megapixels, "%.1f".format(locale(), mp))))
        }
        val exif = gateway.openInput(node.ref).use { ExifInterface(it) }
        fun tag(name: String) = exif.getAttribute(name)?.trim()?.takeIf { it.isNotEmpty() }
        val camera = listOfNotNull(tag(ExifInterface.TAG_MAKE), tag(ExifInterface.TAG_MODEL)).distinct().joinToString(" ")
        if (camera.isNotBlank()) add(MetadataEntry(R.string.meta_camera, camera))
        tag(ExifInterface.TAG_LENS_MODEL)?.let { add(MetadataEntry(R.string.meta_lens, it)) }
        tag(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { add(MetadataEntry(R.string.meta_taken, it.replaceFirst(":", "-").replaceFirst(":", "-"))) }
        val exposure = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
        val settings = listOfNotNull(
            exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { "f/%.1f".format(locale(), it) },
            exposure.takeIf { it > 0 }?.let { if (it < 1) "1/${Math.round(1 / it)} s" else "%.1f s".format(locale(), it) },
            tag(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { "ISO $it" },
            exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 }?.let { "%.0f mm".format(locale(), it) },
        )
        if (settings.isNotEmpty()) add(MetadataEntry(R.string.meta_exposure, settings.joinToString("  ")))
        // Coordinates stay hidden until the user asks for them.
        exif.latLong?.let { add(MetadataEntry(R.string.meta_location, "%.5f, %.5f".format(Locale.ROOT, it[0], it[1]), sensitive = true)) }
    }

    private fun video(node: FileNode): List<MetadataEntry> = buildList {
        ThumbnailFetcher.retriever(context, node.key) { r ->
            fun value(key: Int) = r.extractMetadata(key)
            val w = value(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = value(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            if (w != null && h != null) add(MetadataEntry(R.string.meta_dimensions, "$w × $h"))
            value(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { add(MetadataEntry(R.string.meta_duration, Formats.duration(it))) }
            value(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { add(MetadataEntry(R.string.meta_bitrate, bitrate(it))) }
        }
        tracks(node) { mime, format ->
            if (mime.startsWith("video/")) {
                add(MetadataEntry(R.string.meta_video_codec, codec(mime)))
                rate(format)?.let { add(MetadataEntry(R.string.meta_frame_rate, context.getString(R.string.fps, Formats.number(context, it)))) }
            } else if (mime.startsWith("audio/")) {
                add(MetadataEntry(R.string.meta_audio_codec, codec(mime)))
            }
        }
    }.distinctBy { it.label }

    private fun audio(node: FileNode): List<MetadataEntry> = buildList {
        ThumbnailFetcher.retriever(context, node.key) { r ->
            fun line(label: Int, key: Int) = r.extractMetadata(key)?.takeIf { it.isNotBlank() }?.let { add(MetadataEntry(label, it)) }
            line(R.string.meta_title, MediaMetadataRetriever.METADATA_KEY_TITLE)
            line(R.string.meta_artist, MediaMetadataRetriever.METADATA_KEY_ARTIST)
            line(R.string.meta_album, MediaMetadataRetriever.METADATA_KEY_ALBUM)
            line(R.string.meta_genre, MediaMetadataRetriever.METADATA_KEY_GENRE)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { add(MetadataEntry(R.string.meta_duration, Formats.duration(it))) }
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { add(MetadataEntry(R.string.meta_bitrate, bitrate(it))) }
        }
        tracks(node) { mime, format ->
            if (mime.startsWith("audio/")) {
                add(MetadataEntry(R.string.meta_audio_codec, codec(mime)))
                if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    add(MetadataEntry(R.string.meta_sample_rate, "${Formats.number(context, format.getInteger(MediaFormat.KEY_SAMPLE_RATE) / 1000.0)} kHz"))
                }
            }
        }
    }.distinctBy { it.label }

    private fun tracks(node: FileNode, visit: (String, MediaFormat) -> Unit) {
        val extractor = MediaExtractor()
        try {
            val path = node.ref.localPath
            if (path != null) extractor.setDataSource(path) else extractor.setDataSource(context, Uri.parse(node.key), null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                format.getString(MediaFormat.KEY_MIME)?.let { visit(it, format) }
            }
        } catch (_: Exception) {
            // Unsupported container: the remaining details are still shown.
        } finally {
            extractor.release()
        }
    }

    private fun rate(format: MediaFormat): Number? = if (!format.containsKey(MediaFormat.KEY_FRAME_RATE)) null else {
        runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) as Number }.recoverCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrNull()
    }

    private fun codec(mime: String) = when (mime.substringAfter('/')) {
        "avc" -> "H.264 (AVC)"
        "hevc" -> "H.265 (HEVC)"
        "av01" -> "AV1"
        "x-vnd.on2.vp9" -> "VP9"
        "x-vnd.on2.vp8" -> "VP8"
        "mp4a-latm" -> "AAC"
        "mpeg" -> "MP3"
        else -> mime.substringAfter('/').uppercase(Locale.ROOT)
    }

    private fun bitrate(bits: Long) = if (bits >= 1_000_000) "%.1f Mbit/s".format(locale(), bits / 1_000_000.0) else "${bits / 1000} kbit/s"

    private fun locale() = context.resources.configuration.locales[0]

    /** Creation time through java.nio; many filesystems do not record one. */
    fun creationTime(node: FileNode): Long? {
        val path = (node.ref as? StorageRef.Local)?.path ?: return null
        val created = runCatching {
            java.nio.file.Files.readAttributes(File(path).toPath(), java.nio.file.attribute.BasicFileAttributes::class.java).creationTime().toMillis()
        }.getOrNull() ?: return null
        // The API returns the modification time when creation time is unsupported; do not pass that off as real.
        return created.takeIf { it > 0 && it != node.lastModified }
    }
}
