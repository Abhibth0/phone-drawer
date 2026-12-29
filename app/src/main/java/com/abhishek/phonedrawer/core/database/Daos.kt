package com.abhishek.phonedrawer.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT * FROM favorites ORDER BY pinned DESC, isDirectory DESC, name COLLATE NOCASE")
    fun favorites(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites")
    suspend fun favoritesNow(): List<FavoriteEntity>

    @Upsert
    suspend fun addFavorites(items: List<FavoriteEntity>)

    @Query("DELETE FROM favorites WHERE key IN (:keys)")
    suspend fun removeFavorites(keys: List<String>)

    @Query("UPDATE favorites SET pinned = :pinned WHERE key = :key")
    suspend fun setPinned(key: String, pinned: Boolean)

    @Query("SELECT * FROM recently_opened ORDER BY openedAt DESC LIMIT :limit")
    fun recentlyOpened(limit: Int): Flow<List<RecentlyOpenedEntity>>

    @Upsert
    suspend fun addOpened(item: RecentlyOpenedEntity)

    @Query("DELETE FROM recently_opened WHERE key NOT IN (SELECT key FROM recently_opened ORDER BY openedAt DESC LIMIT :keep)")
    suspend fun trimOpened(keep: Int)

    @Query("DELETE FROM recently_opened")
    suspend fun clearOpened()

    @Query("DELETE FROM recently_opened WHERE key IN (:keys)")
    suspend fun removeOpened(keys: List<String>)

    @Query("SELECT * FROM folder_styles")
    fun folderStyles(): Flow<List<FolderStyleEntity>>

    @Query("SELECT * FROM folder_styles")
    suspend fun folderStylesNow(): List<FolderStyleEntity>

    @Upsert
    suspend fun saveFolderStyles(styles: List<FolderStyleEntity>)

    @Query("DELETE FROM folder_styles WHERE key IN (:keys)")
    suspend fun removeFolderStyles(keys: List<String>)

    @Query("SELECT * FROM view_preferences WHERE key = :key")
    fun viewPreference(key: String): Flow<ViewPreferenceEntity?>

    @Upsert
    suspend fun saveViewPreference(preference: ViewPreferenceEntity)

    @Query("DELETE FROM view_preferences WHERE key = :key")
    suspend fun removeViewPreference(key: String)

    @Query("SELECT * FROM explorer_tabs ORDER BY position")
    suspend fun explorerTabs(): List<ExplorerTabEntity>

    @Query("DELETE FROM explorer_tabs")
    suspend fun clearExplorerTabs()

    @Insert
    suspend fun insertExplorerTabs(tabs: List<ExplorerTabEntity>)

    @Transaction
    suspend fun replaceExplorerTabs(tabs: List<ExplorerTabEntity>) {
        clearExplorerTabs()
        insertExplorerTabs(tabs)
    }

    @Query("SELECT * FROM excluded_folders ORDER BY path")
    fun excludedFolders(): Flow<List<ExcludedFolderEntity>>

    @Query("SELECT path FROM excluded_folders")
    suspend fun excludedPaths(): List<String>

    @Upsert
    suspend fun addExcluded(folder: ExcludedFolderEntity)

    @Query("DELETE FROM excluded_folders WHERE path = :path")
    suspend fun removeExcluded(path: String)

    @Query("SELECT * FROM storage_snapshots ORDER BY day DESC LIMIT :limit")
    fun snapshots(limit: Int): Flow<List<StorageSnapshotEntity>>

    @Upsert
    suspend fun saveSnapshot(snapshot: StorageSnapshotEntity)
}

/**
 * Keeps user metadata attached to a file when Phone Drawer renames or moves it. Prefix matching
 * uses substr because LIKE would treat '_' and '%' in file names as wildcards.
 */
@Dao
interface RelocationDao {
    @Query("UPDATE OR REPLACE favorites SET key = :new || substr(key, length(:old) + 1) WHERE key = :old OR substr(key, 1, length(:old) + 1) = :old || '/'")
    suspend fun favorites(old: String, new: String)

    @Query("UPDATE favorites SET name = :name WHERE key = :key")
    suspend fun favoriteName(key: String, name: String)

    @Query("UPDATE OR REPLACE recently_opened SET key = :new || substr(key, length(:old) + 1) WHERE key = :old OR substr(key, 1, length(:old) + 1) = :old || '/'")
    suspend fun opened(old: String, new: String)

    @Query("UPDATE recently_opened SET name = :name WHERE key = :key")
    suspend fun openedName(key: String, name: String)

    @Query("UPDATE OR REPLACE folder_styles SET key = :new || substr(key, length(:old) + 1) WHERE key = :old OR substr(key, 1, length(:old) + 1) = :old || '/'")
    suspend fun styles(old: String, new: String)

    @Query("UPDATE OR REPLACE view_preferences SET key = :new || substr(key, length(:old) + 1) WHERE key = :old OR substr(key, 1, length(:old) + 1) = :old || '/'")
    suspend fun views(old: String, new: String)

    @Query("UPDATE OR REPLACE playback_positions SET key = :new || substr(key, length(:old) + 1) WHERE key = :old OR substr(key, 1, length(:old) + 1) = :old || '/'")
    suspend fun playback(old: String, new: String)

    @Query("UPDATE playlist_items SET key = :new || substr(key, length(:old) + 1) WHERE key = :old OR substr(key, 1, length(:old) + 1) = :old || '/'")
    suspend fun playlists(old: String, new: String)

    @Query("UPDATE document_bookmarks SET key = :new || substr(key, length(:old) + 1) WHERE key = :old OR substr(key, 1, length(:old) + 1) = :old || '/'")
    suspend fun bookmarks(old: String, new: String)

    @Query("UPDATE OR REPLACE reading_positions SET key = :new || substr(key, length(:old) + 1) WHERE key = :old OR substr(key, 1, length(:old) + 1) = :old || '/'")
    suspend fun reading(old: String, new: String)

    @Query("UPDATE OR REPLACE excluded_folders SET path = :new || substr(path, length(:old) + 1) WHERE path = :old OR substr(path, 1, length(:old) + 1) = :old || '/'")
    suspend fun excluded(old: String, new: String)

    @Query("UPDATE OR REPLACE file_tags SET key = :new || substr(key, length(:old) + 1) WHERE key = :old OR substr(key, 1, length(:old) + 1) = :old || '/'")
    suspend fun tags(old: String, new: String)

    @Transaction
    suspend fun relocate(old: String, new: String, newName: String) {
        if (old == new) return
        favorites(old, new)
        favoriteName(new, newName)
        opened(old, new)
        openedName(new, newName)
        styles(old, new)
        views(old, new)
        playback(old, new)
        playlists(old, new)
        bookmarks(old, new)
        reading(old, new)
        excluded(old, new)
        tags(old, new)
    }
}

@Dao
interface SearchDao {
    @Query("SELECT * FROM search_history ORDER BY usedAt DESC LIMIT 20")
    fun history(): Flow<List<SearchHistoryEntity>>

    @Upsert
    suspend fun addHistory(item: SearchHistoryEntity)

    @Query("DELETE FROM search_history")
    suspend fun clearHistory()

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun removeHistory(query: String)

    @Query("SELECT * FROM saved_searches ORDER BY name COLLATE NOCASE")
    fun savedSearches(): Flow<List<SavedSearchEntity>>

    @Insert
    suspend fun saveSearch(search: SavedSearchEntity)

    @Query("DELETE FROM saved_searches WHERE id = :id")
    suspend fun deleteSavedSearch(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFiles(files: List<IndexedFileEntity>)

    @Query("DELETE FROM indexed_files WHERE scanId < :scanId AND (path = :root OR substr(path, 1, length(:root) + 1) = :root || '/')")
    suspend fun removeStale(root: String, scanId: Long)

    @Query("DELETE FROM indexed_files WHERE path = :path OR substr(path, 1, length(:path) + 1) = :path || '/'")
    suspend fun removeTree(path: String)

    @Query("DELETE FROM indexed_files")
    suspend fun clearFiles()

    @Query("SELECT COUNT(*) FROM indexed_files")
    fun fileCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM indexed_files")
    suspend fun fileCountNow(): Int

    @RawQuery
    suspend fun query(query: SupportSQLiteQuery): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE isDirectory = 0 AND size >= :minSize AND hidden = 0 ORDER BY size DESC LIMIT :limit")
    suspend fun largest(minSize: Long, limit: Int): List<IndexedFileEntity>

    @Query("SELECT type, COUNT(*) AS count, SUM(size) AS bytes FROM indexed_files WHERE isDirectory = 0 GROUP BY type")
    suspend fun totalsByType(): List<TypeTotal>

    @Query("SELECT * FROM indexed_content WHERE path = :path")
    suspend fun content(path: String): IndexedContentEntity?

    @Insert
    suspend fun insertContent(entity: IndexedContentEntity): Long

    @Query("DELETE FROM content_fts WHERE rowid = :id")
    suspend fun deleteFts(id: Long)

    @Query("INSERT INTO content_fts(rowid, body) VALUES (:id, :body)")
    suspend fun insertFts(id: Long, body: String)

    @Query("DELETE FROM indexed_content WHERE id = :id")
    suspend fun deleteContent(id: Long)

    @Transaction
    suspend fun putContent(path: String, modified: Long, body: String) {
        content(path)?.let {
            deleteFts(it.id)
            deleteContent(it.id)
        }
        insertFts(insertContent(IndexedContentEntity(path = path, modified = modified)), body)
    }

    @Query("SELECT path FROM indexed_content JOIN content_fts ON content_fts.rowid = indexed_content.id WHERE content_fts MATCH :match LIMIT 500")
    suspend fun matchContent(match: String): List<String>

    @Query("SELECT path FROM indexed_content")
    suspend fun contentPaths(): List<String>

    @Query("DELETE FROM indexed_content")
    suspend fun clearContentRows()

    @Query("DELETE FROM content_fts")
    suspend fun clearFts()

    @Transaction
    suspend fun clearContent() {
        clearFts()
        clearContentRows()
    }
}

data class TypeTotal(val type: String, val count: Int, val bytes: Long)

@Dao
interface TransferDao {
    @Query("SELECT * FROM transfer_jobs ORDER BY createdAt DESC")
    fun jobs(): Flow<List<TransferJobEntity>>

    @Query("SELECT * FROM transfer_jobs WHERE id = :id")
    fun job(id: Long): Flow<TransferJobEntity?>

    @Query("SELECT * FROM transfer_jobs WHERE id = :id")
    suspend fun jobNow(id: Long): TransferJobEntity?

    @Query("SELECT * FROM transfer_jobs WHERE state = 'QUEUED' ORDER BY id LIMIT 1")
    suspend fun nextQueued(): TransferJobEntity?

    @Query("SELECT * FROM transfer_jobs WHERE state IN (:states)")
    suspend fun inStates(states: List<String>): List<TransferJobEntity>

    @Insert
    suspend fun insertJob(job: TransferJobEntity): Long

    @androidx.room.Update
    suspend fun updateJob(job: TransferJobEntity)

    @Query("UPDATE transfer_jobs SET state = :state WHERE id = :id")
    suspend fun setState(id: Long, state: String)

    @Query("DELETE FROM transfer_jobs WHERE id = :id")
    suspend fun deleteJob(id: Long)

    @Query("DELETE FROM transfer_jobs WHERE state IN (:states)")
    suspend fun deleteInStates(states: List<String>)

    @Upsert
    suspend fun putItem(item: TransferItemEntity)

    @Query("SELECT * FROM transfer_items WHERE jobId = :jobId")
    suspend fun items(jobId: Long): List<TransferItemEntity>

    @Query("SELECT * FROM transfer_items WHERE jobId = :jobId AND state = 'FAILED' LIMIT 200")
    fun failedItems(jobId: Long): Flow<List<TransferItemEntity>>
}

@Dao
interface TrashDao {
    @Query("SELECT * FROM trash_entries ORDER BY deletedAt DESC")
    fun entries(): Flow<List<TrashEntity>>

    @Query("SELECT * FROM trash_entries")
    suspend fun entriesNow(): List<TrashEntity>

    @Upsert
    suspend fun put(entry: TrashEntity)

    @Query("DELETE FROM trash_entries WHERE id = :id")
    suspend fun remove(id: String)
}

@Dao
interface MediaDao {
    @Query("SELECT * FROM playback_positions WHERE key = :key")
    suspend fun position(key: String): PlaybackEntity?

    @Query("SELECT * FROM playback_positions WHERE isVideo = :video ORDER BY playedAt DESC LIMIT 50")
    fun history(video: Boolean): Flow<List<PlaybackEntity>>

    @Upsert
    suspend fun savePosition(entity: PlaybackEntity)

    @Query("DELETE FROM playback_positions")
    suspend fun clearHistory()

    @Query("SELECT p.id AS id, p.name AS name, COUNT(i.id) AS count FROM playlists p LEFT JOIN playlist_items i ON i.playlistId = p.id GROUP BY p.id ORDER BY p.name COLLATE NOCASE")
    fun playlists(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlist_items WHERE playlistId = :id ORDER BY position")
    fun playlistItems(id: Long): Flow<List<PlaylistItemEntity>>

    @Insert
    suspend fun createPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_items WHERE playlistId = :id")
    suspend fun nextPosition(id: Long): Int

    @Insert
    suspend fun insertItems(items: List<PlaylistItemEntity>)

    @Query("DELETE FROM playlist_items WHERE id = :id")
    suspend fun removeItem(id: Long)

    @Query("SELECT * FROM document_bookmarks WHERE key = :key ORDER BY page")
    fun bookmarks(key: String): Flow<List<DocumentBookmarkEntity>>

    @Insert
    suspend fun addBookmark(bookmark: DocumentBookmarkEntity)

    @Query("DELETE FROM document_bookmarks WHERE key = :key AND page = :page")
    suspend fun removeBookmark(key: String, page: Int)

    @Query("SELECT * FROM reading_positions WHERE key = :key")
    suspend fun readingPosition(key: String): ReadingPositionEntity?

    @Upsert
    suspend fun saveReadingPosition(position: ReadingPositionEntity)
}

data class PlaylistSummary(val id: Long, val name: String, val count: Int)

@Dao
interface ToolsDao {
    @Query("SELECT * FROM file_tags")
    fun tags(): Flow<List<FileTagEntity>>

    @Query("SELECT DISTINCT tag FROM file_tags ORDER BY tag COLLATE NOCASE")
    fun tagNames(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTags(tags: List<FileTagEntity>)

    @Query("DELETE FROM file_tags WHERE tag = :tag AND key IN (:keys)")
    suspend fun removeTag(tag: String, keys: List<String>)

    @Query("SELECT * FROM file_associations ORDER BY extension")
    fun associations(): Flow<List<FileAssociationEntity>>

    @Query("SELECT target FROM file_associations WHERE extension = :extension")
    suspend fun association(extension: String): String?

    @Upsert
    suspend fun saveAssociation(association: FileAssociationEntity)

    @Query("DELETE FROM file_associations WHERE extension = :extension")
    suspend fun removeAssociation(extension: String)

    @Query("SELECT * FROM hash_cache WHERE path = :path")
    suspend fun cachedHash(path: String): HashCacheEntity?

    @Upsert
    suspend fun saveHash(hash: HashCacheEntity)

    @Query("SELECT * FROM automation_rules ORDER BY name COLLATE NOCASE")
    fun rules(): Flow<List<AutomationRuleEntity>>

    @Query("SELECT * FROM automation_rules")
    suspend fun rulesNow(): List<AutomationRuleEntity>

    @Query("SELECT * FROM automation_rules WHERE id = :id")
    suspend fun rule(id: Long): AutomationRuleEntity?

    @Upsert
    suspend fun saveRule(rule: AutomationRuleEntity): Long

    @Query("UPDATE automation_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setRuleEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE automation_rules SET lastRun = :time WHERE id = :id")
    suspend fun setLastRun(id: Long, time: Long)

    @Query("DELETE FROM automation_rules WHERE id = :id")
    suspend fun deleteRule(id: Long)

    @Query("SELECT * FROM automation_runs ORDER BY startedAt DESC LIMIT 100")
    fun runs(): Flow<List<AutomationRunEntity>>

    @Insert
    suspend fun addRun(run: AutomationRunEntity): Long

    @Query("UPDATE automation_runs SET undone = 1 WHERE id = :id")
    suspend fun markUndone(id: Long)

    @Query("DELETE FROM automation_runs WHERE id NOT IN (SELECT id FROM automation_runs ORDER BY startedAt DESC LIMIT 200)")
    suspend fun trimRuns()
}
