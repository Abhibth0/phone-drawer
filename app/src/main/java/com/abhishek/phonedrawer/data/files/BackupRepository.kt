package com.abhishek.phonedrawer.data.files

import android.content.Context
import android.net.Uri
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.database.FavoriteEntity
import com.abhishek.phonedrawer.core.database.FileAssociationEntity
import com.abhishek.phonedrawer.core.database.FileTagEntity
import com.abhishek.phonedrawer.core.database.FolderStyleEntity
import com.abhishek.phonedrawer.core.database.LibraryDao
import com.abhishek.phonedrawer.core.database.ToolsDao
import com.abhishek.phonedrawer.core.datastore.AppSettings
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

enum class BackupPart { SETTINGS, FAVORITES, FOLDER_STYLES, TAGS }

@Serializable
data class BackupFile(
    val app: String = APP,
    val version: Int = 1,
    val settings: AppSettings? = null,
    val favorites: List<Favorite>? = null,
    val folderStyles: List<Style>? = null,
    val tags: List<Tag>? = null,
    val associations: Map<String, String>? = null,
) {
    @Serializable data class Favorite(val key: String, val name: String, val folder: Boolean, val pinned: Boolean)
    @Serializable data class Style(val key: String, val color: Int?, val symbol: String?)
    @Serializable data class Tag(val key: String, val tag: String)

    companion object {
        const val APP = "PhoneDrawer"
    }
}

/** Preferences and organisation data as readable JSON, written to a place the user picks. Never contains files or vault data. */
@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val library: LibraryDao,
    private val tools: ToolsDao,
    private val dispatchers: AppDispatchers,
) {
    suspend fun export(target: Uri, parts: Set<BackupPart>) = withContext(dispatchers.io) {
        val backup = BackupFile(
            settings = if (BackupPart.SETTINGS in parts) settings.current() else null,
            favorites = if (BackupPart.FAVORITES in parts) library.favoritesNow().map { BackupFile.Favorite(it.key, it.name, it.isDirectory, it.pinned) } else null,
            folderStyles = if (BackupPart.FOLDER_STYLES in parts) library.folderStylesNow().map { BackupFile.Style(it.key, it.color, it.symbol) } else null,
            tags = if (BackupPart.TAGS in parts) tools.tags().first().map { BackupFile.Tag(it.key, it.tag) } else null,
            associations = if (BackupPart.SETTINGS in parts) tools.associations().first().associate { it.extension to it.target } else null,
        )
        val out = context.contentResolver.openOutputStream(target, "wt") ?: throw StorageException(ErrorKind.READ_ONLY)
        out.use { it.write(SettingsRepository.json.encodeToString(backup).toByteArray()) }
    }

    /** Merges the file into the current data; nothing that exists is removed. Returns the parts found. */
    suspend fun import(source: Uri): Set<BackupPart> = withContext(dispatchers.io) {
        val text = context.contentResolver.openInputStream(source)?.use { it.readUpTo(LIMIT) } ?: throw StorageException(ErrorKind.NOT_FOUND)
        val backup = decode(text.decodeToString()) ?: throw StorageException(ErrorKind.CORRUPTED)
        val now = System.currentTimeMillis()
        buildSet {
            backup.settings?.let { imported ->
                // Security choices of this phone are not overwritten by a file.
                settings.update { it.merge(imported) }
                add(BackupPart.SETTINGS)
            }
            backup.associations?.forEach { (ext, target) -> tools.saveAssociation(FileAssociationEntity(ext, target)) }
            backup.favorites?.let { list ->
                library.addFavorites(list.map { FavoriteEntity(it.key, it.name, it.folder, it.pinned, now) })
                add(BackupPart.FAVORITES)
            }
            backup.folderStyles?.let { list ->
                library.saveFolderStyles(list.map { FolderStyleEntity(it.key, it.color, it.symbol) })
                add(BackupPart.FOLDER_STYLES)
            }
            backup.tags?.let { list ->
                tools.addTags(list.map { FileTagEntity(it.key, it.tag) })
                add(BackupPart.TAGS)
            }
        }
    }

    private fun InputStream.readUpTo(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > limit) throw StorageException(ErrorKind.TOO_LARGE)
        }
    }

    companion object {
        private const val LIMIT = 20 * 1024 * 1024

        /** Null when the text is not a Phone Drawer backup. */
        fun decode(text: String): BackupFile? = runCatching { SettingsRepository.json.decodeFromString<BackupFile>(text) }.getOrNull()?.takeIf { it.app == BackupFile.APP && "\"app\"" in text }

        fun AppSettings.merge(imported: AppSettings) = imported.copy(
            onboardingDone = onboardingDone, notificationsAsked = notificationsAsked, appLock = appLock, vaultLockOnLeave = vaultLockOnLeave, vaultTimeout = vaultTimeout, startFolder = startFolder,
        )
    }
}
