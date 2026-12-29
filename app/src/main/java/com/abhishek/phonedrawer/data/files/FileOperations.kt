package com.abhishek.phonedrawer.data.files

import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.transfer.FileChange
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class FolderStats(val files: Int = 0, val folders: Int = 0, val bytes: Long = 0, val finished: Boolean = false)

/** Quick single-item operations. Anything that copies data goes through TransferManager instead. */
@Singleton
class FileOperations @Inject constructor(
    private val gateway: StorageGateway,
    private val events: FileEvents,
    private val dispatchers: AppDispatchers,
) {
    suspend fun stat(ref: StorageRef): FileNode? = withContext(dispatchers.io) { gateway.stat(ref) }

    suspend fun stats(refs: List<StorageRef>): List<FileNode> =
        withContext(dispatchers.io) { refs.mapNotNull { runCatching { gateway.stat(it) }.getOrNull() } }

    suspend fun parent(ref: StorageRef): StorageRef? = withContext(dispatchers.io) { gateway.parent(ref) }

    /** Emits the growing list while a folder is read, so large folders show content immediately. */
    fun list(folder: StorageRef): Flow<List<FileNode>> = channelFlow {
        val all = ArrayList<FileNode>()
        gateway.list(folder) { batch ->
            all += batch
            channel.trySend(all.toList())
        }
    }.conflate().flowOn(dispatchers.io)

    suspend fun createFolder(parent: StorageRef, name: String): FileNode = withContext(dispatchers.io) {
        gateway.createDirectory(parent, name).also { events.publish(FileChange.Created(it.ref)) }
    }

    suspend fun createFile(parent: StorageRef, name: String): StorageRef = withContext(dispatchers.io) {
        gateway.createFile(parent, name).also { events.publish(FileChange.Created(it)) }
    }

    suspend fun rename(node: FileNode, newName: String): StorageRef = withContext(dispatchers.io) {
        gateway.rename(node.ref, newName).also {
            if (it != node.ref) events.publish(FileChange.Relocated(node.ref, it))
        }
    }

    /** Saves by writing a sibling file first, so a crash cannot leave a half-written document. */
    suspend fun writeSafely(ref: StorageRef, bytes: ByteArray): StorageRef = withContext(dispatchers.io) {
        val node = gateway.requireNode(ref)
        val parent = gateway.parent(ref)
        if (ref !is StorageRef.Local || parent == null) {
            // Document providers keep their own identity per file, so the content is replaced in place.
            gateway.openOutput(ref).use { it.write(bytes); it.sync() }
        } else {
            val temp = gateway.createFile(parent, FileNames.nextAvailable(".phonedrawer-save.part") { gateway.child(parent, it) != null })
            try {
                gateway.openOutput(temp).use { it.write(bytes); it.sync() }
                val backup = gateway.rename(ref, FileNames.nextAvailable(".phonedrawer-save.bak") { gateway.child(parent, it) != null })
                try {
                    gateway.rename(temp, node.name)
                } catch (e: Exception) {
                    gateway.rename(backup, node.name)
                    throw e
                }
                gateway.delete(backup)
            } catch (e: Exception) {
                runCatching { gateway.delete(temp) }
                throw e
            }
        }
        events.publish(FileChange.Created(ref))
        ref
    }

    suspend fun freeName(parent: StorageRef, name: String, directory: Boolean): String = withContext(dispatchers.io) {
        FileNames.nextAvailable(name, directory) { gateway.child(parent, it) != null }
    }

    /** Counts recursively, reporting partial results; cancel the collector to stop. */
    fun folderStats(roots: List<StorageRef>): Flow<FolderStats> = channelFlow {
        var stats = FolderStats()
        var last = 0L
        val context = currentCoroutineContext()
        for (ref in roots) {
            val root = gateway.stat(ref) ?: continue
            gateway.walk(root) { node ->
                context.ensureActive()
                stats = when {
                    !node.isDirectory -> stats.copy(files = stats.files + 1, bytes = stats.bytes + node.size)
                    node.key != root.key -> stats.copy(folders = stats.folders + 1)
                    else -> stats
                }
                val now = System.nanoTime()
                if (now - last > 100_000_000) {
                    last = now
                    channel.trySend(stats)
                }
                true
            }
        }
        send(stats.copy(finished = true))
    }.flowOn(dispatchers.io)
}
