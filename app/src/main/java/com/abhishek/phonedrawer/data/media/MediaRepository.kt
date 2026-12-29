package com.abhishek.phonedrawer.data.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileSorting
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.SortKey
import com.abhishek.phonedrawer.core.filesystem.SortOrder
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.permissions.StorageAccess
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class Song(
    val node: FileNode,
    val mediaId: Long,
    val title: String,
    val artist: String?,
    val album: String?,
    val albumId: Long,
    val genre: String?,
    val durationMs: Long,
    val track: Int,
    val addedAt: Long,
)

/** Reads Android's media database, which already knows every file on shared storage. */
@Singleton
class MediaRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val access: StorageAccess,
    private val dispatchers: AppDispatchers,
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val files: Uri = MediaStore.Files.getContentUri("external")

    /** Emits whenever anything on shared storage was added, changed or removed. */
    fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(files, true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.conflate()

    private data class Selection(val where: String, val args: List<String> = emptyList(), val order: String? = null)

    private val downloads: String
        get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path

    private fun mediaType(type: Int) = "${FileColumns.MEDIA_TYPE} = $type"

    private fun extensions(vararg types: FileType): Selection {
        val list = FileType.extensionsOf(*types)
        return Selection(
            list.joinToString(" OR ", "(", ")") { "${FileColumns.DATA} LIKE ?" },
            list.map { "%.$it" },
        )
    }

    private fun selectionOf(category: QuickCategory): Selection = when (category) {
        QuickCategory.IMAGES -> Selection(mediaType(FileColumns.MEDIA_TYPE_IMAGE))
        QuickCategory.VIDEOS -> Selection(mediaType(FileColumns.MEDIA_TYPE_VIDEO))
        QuickCategory.AUDIO -> Selection(mediaType(FileColumns.MEDIA_TYPE_AUDIO))
        QuickCategory.DOWNLOADS -> Selection("${FileColumns.DATA} LIKE ?", listOf("$downloads/%"))
        QuickCategory.DOCUMENTS -> extensions(
            FileType.PDF, FileType.DOCUMENT, FileType.SPREADSHEET, FileType.PRESENTATION, FileType.EBOOK, FileType.TEXT,
        )
        QuickCategory.PDF -> extensions(FileType.PDF)
        QuickCategory.APKS -> extensions(FileType.APK)
        QuickCategory.ARCHIVES -> extensions(FileType.ARCHIVE)
        QuickCategory.SCREENSHOTS -> Selection(
            "${mediaType(FileColumns.MEDIA_TYPE_IMAGE)} AND (${FileColumns.DATA} LIKE '%/Screenshots/%' OR ${FileColumns.DISPLAY_NAME} LIKE 'Screenshot%')",
        )
        QuickCategory.CAMERA -> Selection(
            "(${mediaType(FileColumns.MEDIA_TYPE_IMAGE)} OR ${mediaType(FileColumns.MEDIA_TYPE_VIDEO)}) AND ${FileColumns.DATA} LIKE '%/DCIM/Camera/%'",
        )
        QuickCategory.LARGE_FILES -> Selection("${FileColumns.SIZE} >= 100000000", order = "${FileColumns.SIZE} DESC")
        QuickCategory.RECENT -> Selection("1 = 1")
        QuickCategory.MUSIC, QuickCategory.FAVORITES, QuickCategory.VAULT, QuickCategory.RECYCLE_BIN -> error("Not a media category")
    }.let {
        // Folders have rows too: a NULL mime type since Android 11, the "association" format before.
        it.copy(
            where = "(${it.where}) AND ${FileColumns.DATA} NOT LIKE '%/.%' AND ${FileColumns.SIZE} > 0" +
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) " AND format != 12289" else " AND ${FileColumns.MIME_TYPE} IS NOT NULL",
            order = it.order ?: "${FileColumns.DATE_ADDED} DESC, ${FileColumns._ID} DESC",
        )
    }

    suspend fun page(category: QuickCategory, offset: Int, limit: Int, sort: SortOrder? = null): List<FileNode> = withContext(dispatchers.io) {
        if (category == QuickCategory.MUSIC) {
            val songs = songs().map { it.node }
            val sorted = if (sort == null) songs.sortedByDescending { it.addedAt } else FileSorting.sort(songs, sort)
            return@withContext sorted.drop(offset).take(limit)
        }
        val base = selectionOf(category)
        val direction = if (sort?.descending == true) "DESC" else "ASC"
        val selection = when (sort?.key) {
            null -> base
            SortKey.NAME -> base.copy(order = "${FileColumns.DISPLAY_NAME} COLLATE NOCASE $direction")
            SortKey.DATE -> base.copy(order = "${FileColumns.DATE_ADDED} $direction, ${FileColumns._ID} $direction")
            SortKey.SIZE -> base.copy(order = "${FileColumns.SIZE} $direction")
            SortKey.TYPE -> base.copy(order = "${FileColumns.MIME_TYPE} $direction, ${FileColumns.DISPLAY_NAME} COLLATE NOCASE")
        }
        val full = access.hasFullAccess
        query(projection, selection, limit, offset)?.use { c ->
            buildList {
                while (c.moveToNext()) add(c.toNode(full))
            }
        }.orEmpty()
    }

    /** Name search for limited access, where the app cannot build its own index. */
    suspend fun search(text: String, limit: Int): List<FileNode> = withContext(dispatchers.io) {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val base = selectionOf(QuickCategory.RECENT)
        val selection = base.copy(
            where = words.fold(base.where) { where, _ -> "$where AND ${FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'" },
            args = base.args + words.map { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" },
        )
        val full = access.hasFullAccess
        query(projection, selection, limit, 0)?.use { c -> buildList { while (c.moveToNext()) add(c.toNode(full)) } }.orEmpty()
    }

    private val projection = arrayOf(
        FileColumns._ID, FileColumns.DATA, FileColumns.DISPLAY_NAME, FileColumns.SIZE, FileColumns.DATE_ADDED,
        FileColumns.DATE_MODIFIED, FileColumns.MIME_TYPE, FileColumns.MEDIA_TYPE, "duration",
    )

    private fun Cursor.toNode(full: Boolean): FileNode {
        val id = getLong(0)
        val path = getString(1)
        val name = getString(2) ?: path?.substringAfterLast('/') ?: id.toString()
        val added = getLong(4) * 1000
        val base = when (getInt(7)) {
            FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            FileColumns.MEDIA_TYPE_AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            else -> files
        }
        return FileNode(
            ref = if (full && path != null) StorageRef.Local(path) else StorageRef.Media(ContentUris.withAppendedId(base, id).toString()),
            name = name,
            isDirectory = false,
            size = getLong(3),
            lastModified = getLong(5) * 1000,
            mimeType = getString(6),
            canWrite = full,
            parentPath = path?.let { File(it).parent },
            addedAt = added.takeIf { it > 0 },
            durationMs = if (isNull(8)) null else getLong(8).takeIf { it > 0 },
        )
    }

    suspend fun count(category: QuickCategory): Int = withContext(dispatchers.io) {
        if (category == QuickCategory.MUSIC) return@withContext songs().size
        query(arrayOf(FileColumns._ID), selectionOf(category), null, 0)?.use { it.count } ?: 0
    }

    private fun query(projection: Array<String>, s: Selection, limit: Int?, offset: Int): Cursor? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val args = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, s.where)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, s.args.toTypedArray())
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, s.order)
                if (limit != null) {
                    putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
                    putInt(ContentResolver.QUERY_ARG_OFFSET, offset)
                }
            }
            return resolver.query(files, projection, args, null)
        }
        // Older media providers accept a LIMIT clause only as part of the sort order.
        val order = s.order + if (limit != null) " LIMIT $limit OFFSET $offset" else ""
        return resolver.query(files, projection, s.where, s.args.toTypedArray(), order)
    }

    /** Size of files under each top-level type, straight from the media database. */
    suspend fun totals(): Map<QuickCategory, Long> = withContext(dispatchers.io) {
        listOf(QuickCategory.IMAGES, QuickCategory.VIDEOS, QuickCategory.AUDIO).associateWith { category ->
            query(arrayOf(FileColumns.SIZE), selectionOf(category), null, 0)?.use { c ->
                var sum = 0L
                while (c.moveToNext()) sum += c.getLong(0)
                sum
            } ?: 0
        }
    }

    suspend fun songs(): List<Song> = withContext(dispatchers.io) {
        val hasGenre = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val projection = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.MIME_TYPE,
        ) + if (hasGenre) arrayOf(MediaStore.Audio.Media.GENRE) else emptyArray()
        val full = access.hasFullAccess
        val songs = resolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val path = c.getString(1)
                    val name = c.getString(2) ?: path?.substringAfterLast('/') ?: "$id"
                    val ref = if (full && path != null) {
                        StorageRef.Local(path)
                    } else {
                        StorageRef.Media(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString())
                    }
                    add(
                        Song(
                            node = FileNode(
                                ref, name, false, c.getLong(8), c.getLong(10) * 1000, c.getString(12), canWrite = full,
                                parentPath = path?.let { File(it).parent }, addedAt = c.getLong(9) * 1000,
                                durationMs = c.getLong(7),
                            ),
                            mediaId = id,
                            title = c.getString(3) ?: name,
                            artist = c.getString(4).known(),
                            album = c.getString(5).known(),
                            albumId = c.getLong(6),
                            genre = if (hasGenre) c.getString(13).known() else null,
                            durationMs = c.getLong(7),
                            track = c.getInt(11),
                            addedAt = c.getLong(9),
                        ),
                    )
                }
            }
        }.orEmpty()
        if (hasGenre) songs else withLegacyGenres(songs)
    }

    /** Before Android 11 genres live in their own table. */
    private fun withLegacyGenres(songs: List<Song>): List<Song> {
        val byId = HashMap<Long, String>()
        resolver.query(
            MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME), null, null, null,
        )?.use { genres ->
            while (genres.moveToNext()) {
                val name = genres.getString(1).known() ?: continue
                val members = MediaStore.Audio.Genres.Members.getContentUri("external", genres.getLong(0))
                resolver.query(members, arrayOf(MediaStore.Audio.Genres.Members.AUDIO_ID), null, null, null)?.use { m ->
                    while (m.moveToNext()) byId[m.getLong(0)] = name
                }
            }
        }
        return songs.map { it.copy(genre = byId[it.mediaId]) }
    }

    private fun String?.known() = this?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }

    /** MediaStore row for a file path, needed for sharing and for system trash requests. */
    suspend fun contentUriFor(path: String): Uri? = withContext(dispatchers.io) {
        resolver.query(files, arrayOf(FileColumns._ID, FileColumns.MEDIA_TYPE), "${FileColumns.DATA} = ?", arrayOf(path), null)?.use { c ->
            if (!c.moveToFirst()) null else ContentUris.withAppendedId(
                when (c.getInt(1)) {
                    FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    FileColumns.MEDIA_TYPE_AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    else -> files
                },
                c.getLong(0),
            )
        }
    }

    data class SystemTrashItem(val uri: Uri, val name: String, val size: Long, val expiresAt: Long, val mimeType: String?)

    /** Media other apps moved to Android's own trash (Android 11+). */
    suspend fun systemTrash(): List<SystemTrashItem> = withContext(dispatchers.io) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext emptyList()
        val sources = listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        sources.flatMap { base ->
            val args = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.MediaColumns.DATE_EXPIRES} ASC")
            }
            val projection = arrayOf(
                MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_EXPIRES, MediaStore.MediaColumns.MIME_TYPE,
            )
            runCatching {
                resolver.query(base, projection, args, null)?.use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            add(
                                SystemTrashItem(
                                    ContentUris.withAppendedId(base, c.getLong(0)), c.getString(1).orEmpty(), c.getLong(2),
                                    c.getLong(3) * 1000, c.getString(4),
                                ),
                            )
                        }
                    }
                }
            }.getOrNull().orEmpty()
        }
    }
}
