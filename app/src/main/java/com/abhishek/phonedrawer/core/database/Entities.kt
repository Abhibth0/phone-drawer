package com.abhishek.phonedrawer.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

/** Tables keyed by `key` store [com.abhishek.phonedrawer.core.filesystem.StorageRef.key]. */
@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val key: String,
    val name: String,
    val isDirectory: Boolean,
    val pinned: Boolean = false,
    val addedAt: Long,
)

@Entity(tableName = "recently_opened", indices = [Index("openedAt")])
data class RecentlyOpenedEntity(
    @PrimaryKey val key: String,
    val name: String,
    val openedAt: Long,
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(@PrimaryKey val query: String, val usedAt: Long)

@Entity(tableName = "saved_searches")
data class SavedSearchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Serialized [com.abhishek.phonedrawer.domain.search.SearchSpec]. */
    val spec: String,
)

@Entity(
    tableName = "indexed_files",
    indices = [Index("parent"), Index("extension"), Index("size"), Index("modified"), Index("scanId")],
)
data class IndexedFileEntity(
    @PrimaryKey val path: String,
    val parent: String,
    val name: String,
    val extension: String,
    val type: String,
    val size: Long,
    val modified: Long,
    val isDirectory: Boolean,
    val hidden: Boolean,
    /** Identifies the scan that last confirmed the row; older rows are removed afterwards. */
    val scanId: Long,
)

/** Row ids are shared with [ContentFtsEntity]. */
@Entity(tableName = "indexed_content", indices = [Index("path", unique = true)])
data class IndexedContentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val path: String,
    val modified: Long,
)

@Fts4
@Entity(tableName = "content_fts")
data class ContentFtsEntity(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Long,
    val body: String,
)

@Entity(tableName = "folder_styles", indices = [Index("fileId")])
data class FolderStyleEntity(
    @PrimaryKey val key: String,
    val color: Int?,
    val symbol: String?,
    /** Device and inode of the folder, used to find it again after another app renamed it. */
    val fileId: String? = null,
)

@Entity(tableName = "view_preferences")
data class ViewPreferenceEntity(
    @PrimaryKey val key: String,
    val mode: String,
    val sortKey: String,
    val descending: Boolean,
    val foldersFirst: Boolean,
    val columns: Int,
)

@Entity(tableName = "explorer_tabs")
data class ExplorerTabEntity(
    @PrimaryKey val id: String,
    val position: Int,
    val customTitle: String?,
    /** JSON array of storage keys from the root to the current folder; empty = storage root. */
    val stack: String,
    val active: Boolean,
)

@Entity(tableName = "transfer_jobs", indices = [Index("state")])
data class TransferJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val state: String,
    val sourceLabel: String,
    val targetKey: String?,
    val targetLabel: String,
    val sources: String,
    val options: String,
    val error: String? = null,
    val errorAmount: Long = 0,
    val createdAt: Long,
    val finishedAt: Long? = null,
    val totalBytes: Long = 0,
    val doneBytes: Long = 0,
    val totalFiles: Int = 0,
    val doneFiles: Int = 0,
    val failedFiles: Int = 0,
    val skippedFiles: Int = 0,
)

@Entity(
    tableName = "transfer_items",
    primaryKeys = ["jobId", "sourceKey"],
    foreignKeys = [
        ForeignKey(
            entity = TransferJobEntity::class,
            parentColumns = ["id"],
            childColumns = ["jobId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class TransferItemEntity(
    val jobId: Long,
    val sourceKey: String,
    val name: String,
    val state: String,
    val targetFolderKey: String?,
    val targetName: String?,
    val resultKey: String?,
    val size: Long,
    val sourceModified: Long,
    val error: String?,
)

@Entity(tableName = "trash_entries", indices = [Index("deletedAt")])
data class TrashEntity(
    @PrimaryKey val id: String,
    val name: String,
    val originalPath: String,
    val trashedPath: String,
    val isDirectory: Boolean,
    val size: Long,
    val deletedAt: Long,
)

@Entity(tableName = "playback_positions", indices = [Index("playedAt")])
data class PlaybackEntity(
    @PrimaryKey val key: String,
    val name: String,
    val positionMs: Long,
    val durationMs: Long,
    val playedAt: Long,
    val isVideo: Boolean,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
)

@Entity(
    tableName = "playlist_items",
    indices = [Index("playlistId")],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val key: String,
    val title: String,
    val position: Int,
)

@Entity(tableName = "document_bookmarks", indices = [Index("key")])
data class DocumentBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    val page: Int,
    val createdAt: Long,
)

@Entity(tableName = "reading_positions")
data class ReadingPositionEntity(@PrimaryKey val key: String, val page: Int, val offset: Int, val updatedAt: Long)

@Entity(tableName = "storage_snapshots")
data class StorageSnapshotEntity(
    /** Local date as epoch day, so there is at most one row per day. */
    @PrimaryKey val day: Long,
    val usedBytes: Long,
    val totalBytes: Long,
)

@Entity(tableName = "excluded_folders")
data class ExcludedFolderEntity(@PrimaryKey val path: String)

// ---- added in schema version 2 -------------------------------------------------------------------

@Entity(tableName = "file_tags", primaryKeys = ["key", "tag"], indices = [Index("tag")])
data class FileTagEntity(val key: String, val tag: String)

/** Built-in viewer or "system" the user prefers for an extension. */
@Entity(tableName = "file_associations")
data class FileAssociationEntity(@PrimaryKey val extension: String, val target: String)

/** Full SHA-256 results, valid only while size and modification time still match. */
@Entity(tableName = "hash_cache")
data class HashCacheEntity(@PrimaryKey val path: String, val size: Long, val modified: Long, val sha256: String)

@Entity(tableName = "automation_rules")
data class AutomationRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Serialized [com.abhishek.phonedrawer.domain.automation.RuleSpec]. */
    val spec: String,
    val enabled: Boolean,
    val lastRun: Long? = null,
)

@Entity(
    tableName = "automation_runs",
    indices = [Index("ruleId")],
    foreignKeys = [
        ForeignKey(
            entity = AutomationRuleEntity::class,
            parentColumns = ["id"],
            childColumns = ["ruleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class AutomationRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ruleId: Long,
    val startedAt: Long,
    val succeeded: Int,
    val failed: Int,
    /** JSON list of completed moves and renames, kept for undo. */
    val changes: String,
    val undone: Boolean = false,
    val error: String? = null,
)
