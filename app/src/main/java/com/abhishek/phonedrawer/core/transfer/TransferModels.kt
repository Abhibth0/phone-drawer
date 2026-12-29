package com.abhishek.phonedrawer.core.transfer

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import kotlinx.serialization.Serializable

enum class TransferType { COPY, MOVE, DELETE, TRASH, COMPRESS, EXTRACT }

enum class JobState {
    QUEUED, SCANNING, RUNNING, PAUSED, WAITING, COMPLETED, PARTIAL, FAILED, CANCELLED, INTERRUPTED;

    val isActive get() = this == SCANNING || this == RUNNING || this == PAUSED || this == WAITING
    val isFinished get() = this == COMPLETED || this == PARTIAL || this == FAILED || this == CANCELLED
    val canRetry get() = this == PARTIAL || this == FAILED || this == CANCELLED || this == INTERRUPTED

    fun canBecome(next: JobState): Boolean = when (this) {
        QUEUED -> next == SCANNING || next == CANCELLED || next == INTERRUPTED
        SCANNING -> next == RUNNING || next.isFinished || next == PAUSED || next == INTERRUPTED
        RUNNING -> next == PAUSED || next == WAITING || next.isFinished || next == INTERRUPTED
        PAUSED, WAITING -> next == RUNNING || next == SCANNING || next == CANCELLED || next == INTERRUPTED
        PARTIAL, FAILED, CANCELLED, INTERRUPTED -> next == QUEUED
        COMPLETED -> false
    }
}

/** Life of one file inside a job. COMMITTED means the verified copy exists but the source is not yet removed. */
enum class ItemState { COPYING, COMMITTED, DONE, SKIPPED, FAILED }

data class TransferItem(
    val sourceKey: String,
    val name: String,
    val state: ItemState,
    val targetFolderKey: String? = null,
    val targetName: String? = null,
    val resultKey: String? = null,
    val size: Long = 0,
    val sourceModified: Long = 0,
    val error: ErrorKind? = null,
)

/** Durable record of what happened to each file; lets an interrupted job continue safely. */
interface TransferJournal {
    suspend fun load(jobId: Long): List<TransferItem>
    suspend fun record(jobId: Long, item: TransferItem)
}

enum class ConflictAction { REPLACE, SKIP, KEEP_BOTH, RENAME, CANCEL }

data class ConflictDecision(
    val action: ConflictAction,
    val newName: String? = null,
    val applyToAll: Boolean = false,
)

data class Conflict(val incoming: FileNode, val existing: FileNode, val targetFolder: StorageRef)

data class TransferProgress(
    val scanning: Boolean = false,
    val currentName: String = "",
    val currentBytes: Long = 0,
    val currentTotal: Long = 0,
    val doneBytes: Long = 0,
    val totalBytes: Long = 0,
    val doneFiles: Int = 0,
    val totalFiles: Int = 0,
    val failedFiles: Int = 0,
    val skippedFiles: Int = 0,
) {
    val fraction: Float
        get() = when {
            totalBytes > 0 -> (doneBytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
            totalFiles > 0 -> (doneFiles.toFloat() / totalFiles).coerceIn(0f, 1f)
            else -> 0f
        }
}

data class TransferOutcome(
    val state: JobState,
    val error: ErrorKind? = null,
    val errorAmount: Long = 0,
    val progress: TransferProgress = TransferProgress(),
)

sealed interface FileChange {
    data class Created(val ref: StorageRef) : FileChange
    data class Removed(val ref: StorageRef) : FileChange
    data class Relocated(val from: StorageRef, val to: StorageRef) : FileChange
}

@Serializable
data class ArchiveOptions(
    val name: String = "",
    val format: String = "zip",
    val level: Int = 5,
    /** Only the fact is stored; the password itself is never written to disk. */
    val encrypted: Boolean = false,
    /** Entry paths to extract; empty means everything. */
    val entries: List<String> = emptyList(),
    val intoNewFolder: Boolean = false,
)

@Serializable
data class TransferOptions(
    val verify: Boolean = true,
    val conflict: ConflictPolicy = ConflictPolicy.ASK,
    val archive: ArchiveOptions? = null,
)

@Serializable
enum class ConflictPolicy { ASK, REPLACE, SKIP, KEEP_BOTH }

data class TransferRequest(
    val jobId: Long,
    val type: TransferType,
    val sources: List<StorageRef>,
    val target: StorageRef?,
    val options: TransferOptions = TransferOptions(),
)
