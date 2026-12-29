package com.abhishek.phonedrawer.data.files

import android.system.Os
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.AppScope
import com.abhishek.phonedrawer.core.database.FavoriteEntity
import com.abhishek.phonedrawer.core.database.FolderStyleEntity
import com.abhishek.phonedrawer.core.database.LibraryDao
import com.abhishek.phonedrawer.core.database.RecentlyOpenedEntity
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class FolderStyle(val color: Int?, val symbol: String?)

/** Favourites, opened-file history and folder appearance: metadata that never touches the files. */
@Singleton
class LibraryRepository @Inject constructor(
    private val dao: LibraryDao,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
    @AppScope scope: CoroutineScope,
) {
    val favorites = dao.favorites().stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favoriteKeys = dao.favorites().map { list -> list.mapTo(HashSet()) { it.key } as Set<String> }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    val folderStyles = dao.folderStyles()
        .map { list -> list.associate { it.key to FolderStyle(it.color, it.symbol) } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    fun recentlyOpened(limit: Int = 200) = dao.recentlyOpened(limit)

    suspend fun setFavorite(nodes: List<FileNode>, favorite: Boolean) {
        if (favorite) {
            val now = System.currentTimeMillis()
            dao.addFavorites(nodes.map { FavoriteEntity(it.key, it.name, it.isDirectory, addedAt = now) })
        } else {
            dao.removeFavorites(nodes.map { it.key })
        }
    }

    suspend fun setPinned(node: FileNode, pinned: Boolean) {
        if (pinned && node.key !in favoriteKeys.value) setFavorite(listOf(node), true)
        dao.setPinned(node.key, pinned)
    }

    suspend fun removeFavoriteKeys(keys: List<String>) = dao.removeFavorites(keys)

    suspend fun recordOpened(node: FileNode) {
        if (!settings.current().showRecentlyOpened) return
        dao.addOpened(RecentlyOpenedEntity(node.key, node.name, System.currentTimeMillis()))
        dao.trimOpened(200)
    }

    suspend fun clearOpened() = dao.clearOpened()
    suspend fun removeOpened(keys: List<String>) = dao.removeOpened(keys)

    suspend fun setFolderStyle(refs: List<StorageRef>, color: Int?, symbol: String?) = withContext(dispatchers.io) {
        if (color == null && symbol == null) {
            dao.removeFolderStyles(refs.map { it.key })
        } else {
            dao.saveFolderStyles(refs.map { FolderStyleEntity(it.key, color, symbol, fileId(it)) })
        }
    }

    /**
     * Re-attaches styles after another app renamed a folder: the stored path is gone, but a folder
     * with the same device and inode exists in [siblings].
     */
    suspend fun reconcileStyles(siblings: List<FileNode>) = withContext(dispatchers.io) {
        val parent = siblings.firstOrNull()?.parentPath ?: return@withContext
        val orphans = dao.folderStylesNow().filter {
            it.fileId != null && File(it.key).parent == parent && !File(it.key).exists()
        }
        if (orphans.isEmpty()) return@withContext
        val byId = orphans.associateBy { it.fileId }
        val styled = folderStyles.value.keys
        for (folder in siblings) {
            if (!folder.isDirectory || folder.key in styled) continue
            val style = byId[fileId(folder.ref)] ?: continue
            dao.saveFolderStyles(listOf(style.copy(key = folder.key)))
            dao.removeFolderStyles(listOf(style.key))
        }
    }

    private fun fileId(ref: StorageRef): String? = ref.localPath?.let {
        runCatching { Os.stat(it).let { s -> "${s.st_dev}:${s.st_ino}" } }.getOrNull()
    }
}
