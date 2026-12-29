package com.abhishek.phonedrawer.data.trash

import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.database.TrashDao
import com.abhishek.phonedrawer.core.database.TrashEntity
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.core.transfer.ConflictAction
import com.abhishek.phonedrawer.core.transfer.ConflictDecision
import com.abhishek.phonedrawer.core.transfer.FileChange
import com.abhishek.phonedrawer.data.files.FileEvents
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TrashRepository @Inject constructor(
    private val dao: TrashDao,
    private val store: TrashStore,
    private val gateway: StorageGateway,
    private val volumes: VolumeRepository,
    private val events: FileEvents,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
) {
    val entries = dao.entries()

    fun canTrash(ref: StorageRef) = store.canTrash(ref)

    suspend fun trash(node: FileNode) = withContext(dispatchers.io) {
        var size = node.size
        if (node.isDirectory) gateway.walk(node) { if (!it.isDirectory) size += it.size; true }
        val (record, moved) = store.trash(node, size, System.currentTimeMillis())
        dao.put(record.toEntity(moved))
        events.publish(FileChange.Removed(node.ref))
    }

    private fun TrashRecord.toEntity(content: StorageRef) =
        TrashEntity(id, name, originalPath, content.key, isDirectory, size, deletedAt)

    /** Drops rows whose files are gone and adopts items from an earlier installation. */
    suspend fun reconcile() = withContext(dispatchers.io) {
        val roots = volumes.volumeRoots()
        val known = dao.entriesNow().associateBy { it.id }
        val found = roots.flatMap { root -> runCatching { store.scan(root) }.getOrDefault(emptyList()) }
        found.filter { it.first.id !in known }.forEach { (record, ref) -> dao.put(record.toEntity(ref)) }
        val foundIds = found.mapTo(HashSet()) { it.first.id }
        // Items on a card that is currently removed are kept.
        known.values.filter { it.id !in foundIds && roots.any { r -> it.trashedPath.startsWith("$r/") } }
            .forEach { dao.remove(it.id) }
    }

    suspend fun purgeExpired() {
        val days = settings.current().trashDays
        val now = System.currentTimeMillis()
        dao.entriesNow().filter { TrashStore.isExpired(it.deletedAt, days, now) }
            .forEach { runCatching { deleteForever(it) } }
    }

    /** The file that already occupies the restore location, if any. */
    suspend fun conflictFor(entry: TrashEntity, folder: String? = null): FileNode? = withContext(dispatchers.io) {
        gateway.stat(StorageRef.Local((folder ?: File(entry.originalPath).parent) + "/" + entry.name))
    }

    /** Returns the restored location, or null when the decision was to leave the item in the bin. */
    suspend fun restore(entry: TrashEntity, folder: String?, decision: ConflictDecision?): StorageRef? =
        withContext(dispatchers.io) {
            val target = store.ensureFolder(folder ?: File(entry.originalPath).parent ?: return@withContext null)
            val existing = gateway.child(target, entry.name)
            var name = entry.name
            if (existing != null) {
                when (decision?.action) {
                    null, ConflictAction.SKIP, ConflictAction.CANCEL -> return@withContext null
                    ConflictAction.REPLACE -> trash(existing)
                    ConflictAction.KEEP_BOTH ->
                        name = FileNames.nextAvailable(entry.name, entry.isDirectory) { gateway.child(target, it) != null }
                    ConflictAction.RENAME ->
                        name = FileNames.nextAvailable(decision.newName ?: entry.name, entry.isDirectory) { gateway.child(target, it) != null }
                }
            }
            val restored = store.restore(StorageRef.Local(entry.trashedPath), target, name)
            dao.remove(entry.id)
            events.publish(FileChange.Created(restored))
            restored
        }

    suspend fun deleteForever(entry: TrashEntity) = withContext(dispatchers.io) {
        store.deleteForever(StorageRef.Local(entry.trashedPath))
        dao.remove(entry.id)
    }
}
