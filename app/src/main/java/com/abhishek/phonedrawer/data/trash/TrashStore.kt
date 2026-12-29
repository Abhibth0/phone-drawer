package com.abhishek.phonedrawer.data.trash

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.core.filesystem.localPath
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class TrashRecord(
    val id: String,
    val name: String,
    val originalPath: String,
    val isDirectory: Boolean,
    val size: Long,
    val deletedAt: Long,
)

/**
 * File half of the Recycle Bin. Items stay on their own volume, so trashing and restoring are
 * instant renames that cannot lose data. A small info file next to each item keeps it restorable
 * even when the app was reinstalled and its database is gone.
 *
 * Layout: <volume>/.PhoneDrawerTrash/<id>/{info.json, content/<name>}
 */
class TrashStore(
    private val gateway: StorageGateway,
    private val volumeRootOf: (String) -> String?,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Only files with a path on a writable volume can be brought back safely. */
    fun canTrash(ref: StorageRef): Boolean = ref.localPath?.let { volumeRootOf(it) != null && !isTrashPath(it) } ?: false

    fun trash(node: FileNode, size: Long, now: Long): Pair<TrashRecord, StorageRef> {
        val path = node.ref.localPath ?: throw StorageException(ErrorKind.UNSUPPORTED)
        val volume = volumeRootOf(path) ?: throw StorageException(ErrorKind.UNSUPPORTED)
        val record = TrashRecord(UUID.randomUUID().toString(), node.name, path, node.isDirectory, size, now)
        val bin = ensure(StorageRef.Local(volume), DIR)
        if (gateway.child(bin, ".nomedia") == null) runCatching { gateway.createFile(bin, ".nomedia") }
        val slot = gateway.createDirectory(bin, record.id).ref
        try {
            val info = gateway.createFile(slot, INFO)
            gateway.openOutput(info).use {
                it.write(json.encodeToString(record).toByteArray())
                it.sync()
            }
            val content = gateway.createDirectory(slot, CONTENT).ref
            val moved = gateway.moveNative(node.ref, content, node.name) ?: throw StorageException(ErrorKind.UNSUPPORTED)
            return record to moved
        } catch (e: Exception) {
            // The item itself was not moved, so only the empty slot has to go.
            if (gateway.stat(node.ref) != null) gateway.stat(slot)?.let { runCatching { gateway.deleteRecursively(it) } }
            throw e
        }
    }

    private fun ensure(parent: StorageRef, name: String): StorageRef =
        gateway.child(parent, name)?.ref ?: gateway.createDirectory(parent, name).ref

    fun contentOf(record: TrashRecord, volume: String): StorageRef =
        StorageRef.Local("$volume/$DIR/${record.id}/$CONTENT/${record.name}")

    /** Moves the item to [folder] as [name]; the caller has resolved any conflict beforehand. */
    fun restore(trashed: StorageRef, folder: StorageRef, name: String): StorageRef {
        val restored = gateway.moveNative(trashed, folder, name) ?: throw StorageException(ErrorKind.UNSUPPORTED)
        slotOf(trashed)?.let { slot -> gateway.stat(slot)?.let { runCatching { gateway.deleteRecursively(it) } } }
        return restored
    }

    /** Recreates a missing original folder, so that restoring never fails only because it was removed. */
    fun ensureFolder(path: String): StorageRef {
        val ref = StorageRef.Local(path)
        gateway.stat(ref)?.let { if (it.isDirectory) return ref else throw StorageException(ErrorKind.INVALID_DESTINATION) }
        val file = File(path)
        val parent = file.parent ?: throw StorageException(ErrorKind.INVALID_DESTINATION)
        return gateway.createDirectory(ensureFolder(parent), file.name).ref
    }

    fun deleteForever(trashed: StorageRef) {
        val slot = slotOf(trashed) ?: throw StorageException(ErrorKind.INVALID_DESTINATION)
        gateway.stat(slot)?.let { gateway.deleteRecursively(it) }
    }

    /** The <id> folder, accepted only when it really lies inside a trash folder. */
    private fun slotOf(trashed: StorageRef): StorageRef? {
        val content = File(trashed.localPath ?: return null).parentFile ?: return null
        val slot = content.parentFile ?: return null
        return if (content.name == CONTENT && slot.parentFile?.name == DIR) StorageRef.Local(slot.path) else null
    }

    /** Every restorable item found on [volume], from the info files. */
    fun scan(volume: String): List<Pair<TrashRecord, StorageRef>> {
        val bin = gateway.stat(StorageRef.Local("$volume/$DIR")) ?: return emptyList()
        return gateway.listAll(bin.ref).filter { it.isDirectory }.mapNotNull { slot ->
            runCatching {
                val record = gateway.openInput(StorageRef.Local("${slot.key}/$INFO")).use {
                    json.decodeFromString<TrashRecord>(it.readBytes().decodeToString())
                }
                val content = contentOf(record, volume)
                if (record.id == slot.name && gateway.stat(content) != null) record to content else null
            }.getOrNull()
        }
    }

    companion object {
        const val DIR = ".PhoneDrawerTrash"
        private const val INFO = "info.json"
        private const val CONTENT = "content"

        fun isTrashPath(path: String) = "/$DIR/" in path || path.endsWith("/$DIR")

        fun isExpired(deletedAt: Long, retentionDays: Int, now: Long) =
            retentionDays > 0 && now - deletedAt >= retentionDays * 86_400_000L

        /** Whole days left before automatic removal; null when items are kept forever. */
        fun daysLeft(deletedAt: Long, retentionDays: Int, now: Long): Int? =
            if (retentionDays <= 0) null else (retentionDays - (now - deletedAt) / 86_400_000L).toInt().coerceAtLeast(0)
    }
}
