package com.abhishek.phonedrawer.core.transfer

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.common.stopsJob
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.core.filesystem.localPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.security.MessageDigest

/**
 * Copies and moves files without ever putting the original at risk.
 *
 * Data goes to a hidden temporary file in the target folder, is synced, compared with the source
 * and only then renamed into place. A source is deleted solely after its copy passed verification.
 * Run on an I/O dispatcher.
 */
class TransferEngine(
    private val gateway: StorageGateway,
    private val journal: TransferJournal,
    /** Tells whether two locations share a filesystem, so that a move needs no data copy. */
    private val sameVolume: (StorageRef, StorageRef) -> Boolean = { _, _ -> false },
) {
    suspend fun run(
        request: TransferRequest,
        control: TransferControl,
        /** Reports every finished change at once, so bookkeeping stays right even if the job is cancelled. */
        onChange: suspend (FileChange) -> Unit = {},
        onProgress: (TransferProgress) -> Unit = {},
    ): TransferOutcome {
        val session = Session(request, control, onChange, onProgress)
        return try {
            session.execute()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is Error && e !is OutOfMemoryError) throw e
            session.outcome(JobState.FAILED, if (e is JobStopped) e.reason else e)
        }
    }

    private inner class Session(
        private val request: TransferRequest,
        private val control: TransferControl,
        private val onChange: suspend (FileChange) -> Unit,
        private val onProgress: (TransferProgress) -> Unit,
    ) {
        private val target = request.target ?: throw StorageException(ErrorKind.INVALID_DESTINATION)
        private val moving = request.type == TransferType.MOVE
        private var policy = request.options.conflict
        private var progress = TransferProgress()
        private lateinit var previous: Map<String, TransferItem>
        private var firstError: ErrorKind? = null

        fun outcome(state: JobState, error: Throwable? = null) = TransferOutcome(
            state = state,
            error = error?.toErrorKind() ?: firstError,
            errorAmount = (error as? StorageException)?.amount ?: 0,
            progress = progress,
        )

        suspend fun execute(): TransferOutcome {
            val targetNode = gateway.stat(target) ?: throw StorageException(ErrorKind.INVALID_DESTINATION)
            if (!targetNode.isDirectory) throw StorageException(ErrorKind.INVALID_DESTINATION)

            previous = journal.load(request.jobId).associateBy { it.sourceKey }
            repairInterruptedItems()

            val sources = request.sources.mapNotNull { ref ->
                val node = gateway.stat(ref)
                if (node == null && previous[ref.key]?.state != ItemState.DONE) {
                    fail(ref.key, ref.key.substringAfterLast('/'), StorageException(ErrorKind.NOT_FOUND))
                }
                node
            }
            sources.forEach { requireOutsideSource(it) }

            measure(sources)
            for (source in sources) process(source, target)

            return outcome(
                when {
                    progress.failedFiles == 0 -> JobState.COMPLETED
                    progress.doneFiles > 0 || progress.skippedFiles > 0 -> JobState.PARTIAL
                    else -> JobState.FAILED
                },
            )
        }

        /** Rejects copying or moving a folder into itself or one of its descendants. */
        private fun requireOutsideSource(source: FileNode) {
            if (!source.isDirectory) return
            val sourcePath = canonical(source.ref)
            var folder: StorageRef? = target
            var depth = 0
            while (folder != null && depth++ < 512) {
                if (canonical(folder) == sourcePath) throw StorageException(ErrorKind.INVALID_DESTINATION)
                folder = gateway.parent(folder)
            }
        }

        private fun canonical(ref: StorageRef): String =
            ref.localPath?.let { runCatching { java.io.File(it).canonicalPath }.getOrNull() } ?: ref.key

        private suspend fun measure(sources: List<FileNode>) {
            progress = progress.copy(scanning = true)
            onProgress(progress)
            var bytes = 0L
            var files = 0
            var bytesToWrite = 0L
            for (source in sources) {
                if (moving && sameVolume(source.ref, target)) {
                    files++
                    continue
                }
                gateway.walk(source) { node ->
                    if (!node.isDirectory) {
                        files++
                        bytes += node.size
                        if (previous[node.key]?.state != ItemState.DONE) bytesToWrite += node.size
                        if (files % 200 == 0) {
                            progress = progress.copy(totalBytes = bytes, totalFiles = files)
                            onProgress(progress)
                        }
                    }
                    true
                }
                control.checkpoint()
            }
            // Fail before writing anything when the whole job cannot fit.
            val free = gateway.freeSpace(target)
            if (free != null && bytesToWrite > free) {
                throw StorageException(ErrorKind.STORAGE_FULL, amount = bytesToWrite - free)
            }
            progress = progress.copy(scanning = false, totalBytes = bytes, totalFiles = files)
            onProgress(progress)
        }

        /** Returns true when nothing of [source] is left behind, so a moved parent may be removed. */
        private suspend fun process(source: FileNode, folder: StorageRef): Boolean {
            control.checkpoint()
            val done = previous[source.key]
            if (done?.state == ItemState.DONE && !moving) {
                if (done.resultKey != null && gateway.stat(StorageRef.parse(done.resultKey))?.size == source.size) {
                    progress = progress.copy(
                        doneFiles = progress.doneFiles + 1,
                        doneBytes = progress.doneBytes + source.size,
                    )
                    onProgress(progress)
                    return true
                }
            }
            if (done?.state == ItemState.SKIPPED) return finishSkipped(source)
            return try {
                when {
                    gateway.isSymbolicLink(source.ref) && !(moving && sameVolume(source.ref, folder)) -> {
                        // Following links could leave the selection or loop forever.
                        fail(source.key, source.name, StorageException(ErrorKind.UNSUPPORTED))
                        false
                    }
                    source.isDirectory -> processFolder(source, folder)
                    else -> processFile(source, folder)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: JobStopped) {
                // Already recorded for the file that caused it; the enclosing folder is not at fault.
                throw e
            } catch (e: Exception) {
                val kind = targetAwareKind(e)
                fail(source.key, source.name, if (e is StorageException && e.kind == kind) e else StorageException(kind, cause = e))
                if (kind.stopsJob) throw JobStopped(StorageException(kind, (e as? StorageException)?.amount ?: 0, e))
                false
            } catch (e: OutOfMemoryError) {
                throw StorageException(ErrorKind.OUT_OF_MEMORY, cause = e)
            }
        }

        /** A generic I/O error usually means the drive was pulled out; check before blaming the file. */
        private fun targetAwareKind(e: Exception): ErrorKind {
            val kind = e.toErrorKind()
            if (kind != ErrorKind.IO && kind != ErrorKind.NOT_FOUND) return kind
            return if (gateway.stat(target) == null) ErrorKind.STORAGE_DISCONNECTED else kind
        }

        private suspend fun processFolder(source: FileNode, folder: StorageRef): Boolean {
            var name = source.name
            // A folder this job already created or merged into needs no second question on retry.
            var destination = previous[source.key]?.takeIf { it.state == ItemState.COMMITTED }?.resultKey
                ?.let(StorageRef::parse)?.takeIf { gateway.stat(it)?.isDirectory == true }
            val existing = if (destination == null) gateway.child(folder, name) else null
            if (existing != null) {
                if (moving && canonical(existing.ref) == canonical(source.ref)) return finishSkipped(source)
                when (val decision = decide(source, existing, folder)) {
                    is Decision.Skip -> return finishSkipped(source)
                    is Decision.UseName -> name = decision.name
                    is Decision.Replace ->
                        if (existing.isDirectory) destination = existing.ref else name = freeName(folder, source)
                }
            }
            if (destination == null) {
                if (moving && sameVolume(source.ref, folder)) {
                    gateway.moveNative(source.ref, folder, name)?.let { moved ->
                        onChange(FileChange.Relocated(source.ref, moved))
                        complete(source, folder, name, moved, bytes = 0)
                        return true
                    }
                }
                destination = gateway.createDirectory(folder, name).ref
                onChange(FileChange.Created(destination))
            }
            record(source, ItemState.COMMITTED, folder, name, destination)
            var allMoved = true
            for (child in gateway.listAll(source.ref)) {
                if (!process(child, destination)) allMoved = false
            }
            gateway.setLastModified(destination, source.lastModified)
            if (moving && allMoved && gateway.listAll(source.ref).isEmpty()) {
                gateway.delete(source.ref)
                onChange(FileChange.Relocated(source.ref, destination))
            }
            return allMoved
        }

        private suspend fun processFile(source: FileNode, folder: StorageRef): Boolean {
            if (resumeCommitted(source)) return true
            var name = source.name
            var replacing: FileNode? = null
            val existing = gateway.child(folder, name)
            if (existing != null) {
                val sameFile = canonical(existing.ref) == canonical(source.ref)
                if (sameFile && moving) return finishSkipped(source)
                if (sameFile) {
                    name = freeName(folder, source)
                } else {
                    when (val decision = decide(source, existing, folder)) {
                        is Decision.Skip -> return finishSkipped(source)
                        is Decision.UseName -> name = decision.name
                        is Decision.Replace ->
                            if (existing.isDirectory) name = freeName(folder, source) else replacing = existing
                    }
                }
            }
            progress = progress.copy(currentName = source.name, currentBytes = 0, currentTotal = source.size)
            onProgress(progress)

            if (moving && sameVolume(source.ref, folder)) {
                val moved = if (replacing == null) {
                    gateway.moveNative(source.ref, folder, name)
                } else {
                    val backup = gateway.rename(replacing.ref, backupName(source))
                    val result = try {
                        gateway.moveNative(source.ref, folder, name)
                    } catch (e: Exception) {
                        gateway.rename(backup, replacing.name)
                        throw e
                    }
                    if (result == null) gateway.rename(backup, replacing.name) else gateway.delete(backup)
                    result
                }
                if (moved != null) {
                    onChange(FileChange.Relocated(source.ref, moved))
                    complete(source, folder, name, moved, bytes = 0)
                    return true
                }
            }

            val result = copyVerified(source, folder, name, replacing)
            if (moving) {
                record(source, ItemState.COMMITTED, folder, name, result)
                gateway.delete(source.ref)
                onChange(FileChange.Relocated(source.ref, result))
            } else {
                onChange(FileChange.Created(result))
            }
            complete(source, folder, name, result, bytes = 0)
            return true
        }

        private suspend fun copyVerified(
            source: FileNode,
            folder: StorageRef,
            name: String,
            replacing: FileNode?,
        ): StorageRef {
            val free = gateway.freeSpace(folder)
            if (free != null && source.size > free) {
                throw StorageException(ErrorKind.STORAGE_FULL, amount = source.size - free)
            }
            val before = gateway.requireNode(source.ref)
            // Moving deletes the original afterwards, so its copy is always compared by content.
            val verify = moving || request.options.verify
            val tempName = tempName(source)
            var temp: StorageRef? = null
            val bytesBefore = progress.doneBytes
            try {
                record(source, ItemState.COPYING, folder, name, null)
                val leftover = gateway.child(folder, tempName)
                var offset = 0L
                val old = previous[source.key]
                if (leftover != null && old?.state == ItemState.COPYING && gateway.supportsAppend(leftover.ref) &&
                    old.size == before.size && old.sourceModified == before.lastModified && leftover.size < before.size
                ) {
                    temp = leftover.ref
                    offset = leftover.size
                } else {
                    leftover?.let { gateway.delete(it.ref) }
                    temp = gateway.createFile(folder, tempName)
                }
                // A resumed file is always compared: its first part was written by an earlier process.
                val digest = if (verify || offset > 0) MessageDigest.getInstance("SHA-256") else null
                val copied = gateway.openInput(source.ref).use { input ->
                    gateway.openOutput(temp, append = offset > 0).use { output ->
                        val buffer = ByteArray(BUFFER)
                        var position = 0L
                        while (true) {
                            control.checkpoint()
                            val read = input.readFully(buffer)
                            if (read <= 0) break
                            digest?.update(buffer, 0, read)
                            // After a resume the first [offset] bytes are only hashed, not rewritten.
                            val skip = (offset - position).coerceIn(0, read.toLong()).toInt()
                            if (read > skip) output.write(buffer, skip, read - skip)
                            position += read
                            progress = progress.copy(currentBytes = position, doneBytes = bytesBefore + position)
                            onProgress(progress)
                        }
                        output.sync()
                        position
                    }
                }
                val after = gateway.stat(source.ref)
                if (after == null || after.size != before.size || after.lastModified != before.lastModified) {
                    throw StorageException(ErrorKind.SOURCE_CHANGED)
                }
                val written = gateway.stat(temp)
                if (written == null || written.size != copied) throw StorageException(ErrorKind.VERIFICATION_FAILED)
                if (digest != null && !digest.digest().contentEquals(hash(temp))) {
                    throw StorageException(ErrorKind.VERIFICATION_FAILED)
                }
                gateway.setLastModified(temp, before.lastModified)
                return commit(source, temp, name, replacing).also { temp = null }
            } catch (e: Throwable) {
                progress = progress.copy(doneBytes = bytesBefore, currentBytes = 0)
                temp?.let { partial ->
                    withContext(NonCancellable) { runCatching { gateway.delete(partial) } }
                }
                throw e
            }
        }

        /** Renames the finished copy into place; an existing file is kept until that has succeeded. */
        private suspend fun commit(source: FileNode, temp: StorageRef, name: String, replacing: FileNode?): StorageRef =
            withContext(NonCancellable) {
                if (replacing == null) return@withContext gateway.rename(temp, name)
                val backup = gateway.rename(replacing.ref, backupName(source))
                val result = try {
                    gateway.rename(temp, name)
                } catch (e: Exception) {
                    gateway.rename(backup, replacing.name)
                    throw e
                }
                gateway.delete(backup)
                result
            }

        private suspend fun hash(ref: StorageRef): ByteArray {
            val digest = MessageDigest.getInstance("SHA-256")
            gateway.openInput(ref).use { input ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    control.checkpoint()
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest()
        }

        /** A previous run copied this file but stopped before deleting the original. */
        private suspend fun resumeCommitted(source: FileNode): Boolean {
            val item = previous[source.key] ?: return false
            if (!moving || item.state != ItemState.COMMITTED || item.resultKey == null) return false
            val result = StorageRef.parse(item.resultKey)
            val copy = gateway.stat(result) ?: return false
            if (copy.size != source.size || !hash(result).contentEquals(hash(source.ref))) return false
            gateway.delete(source.ref)
            onChange(FileChange.Relocated(source.ref, result))
            complete(source, null, item.targetName, result, bytes = source.size)
            return true
        }

        /** Undoes a replace that was cut off between moving the old file aside and committing the new one. */
        private fun repairInterruptedItems() {
            for (item in previous.values) {
                if (item.state != ItemState.COPYING || item.targetFolderKey == null || item.targetName == null) continue
                val folder = StorageRef.parse(item.targetFolderKey)
                val backup = runCatching { gateway.child(folder, backupName(item.sourceKey)) }.getOrNull() ?: continue
                runCatching {
                    restoreOrDropBackup(folder, backup, item)
                }
            }
        }

        private suspend fun decide(source: FileNode, existing: FileNode, folder: StorageRef): Decision {
            val decision = when (policy) {
                ConflictPolicy.REPLACE -> ConflictDecision(ConflictAction.REPLACE)
                ConflictPolicy.SKIP -> ConflictDecision(ConflictAction.SKIP)
                ConflictPolicy.KEEP_BOTH -> ConflictDecision(ConflictAction.KEEP_BOTH)
                ConflictPolicy.ASK -> control.resolve(Conflict(source, existing, folder))
            }
            if (decision.applyToAll) {
                when (decision.action) {
                    ConflictAction.REPLACE -> policy = ConflictPolicy.REPLACE
                    ConflictAction.SKIP -> policy = ConflictPolicy.SKIP
                    ConflictAction.KEEP_BOTH -> policy = ConflictPolicy.KEEP_BOTH
                    ConflictAction.RENAME, ConflictAction.CANCEL -> Unit
                }
            }
            return when (decision.action) {
                ConflictAction.REPLACE -> Decision.Replace
                ConflictAction.SKIP -> Decision.Skip
                ConflictAction.KEEP_BOTH -> Decision.UseName(freeName(folder, source))
                ConflictAction.RENAME -> {
                    val name = decision.newName.orEmpty()
                    if (FileNames.validate(name) != null) throw StorageException(ErrorKind.INVALID_NAME)
                    Decision.UseName(FileNames.nextAvailable(name, source.isDirectory) { gateway.child(folder, it) != null })
                }
                ConflictAction.CANCEL -> throw CancellationException("Cancelled in conflict dialog")
            }
        }

        private fun freeName(folder: StorageRef, source: FileNode) =
            FileNames.nextAvailable(source.name, source.isDirectory) { gateway.child(folder, it) != null }

        private suspend fun record(source: FileNode, state: ItemState, folder: StorageRef?, name: String?, result: StorageRef?) =
            journal.record(
                request.jobId,
                TransferItem(
                    source.key, source.name, state, folder?.key, name, result?.key, source.size, source.lastModified,
                ),
            )

        private suspend fun complete(source: FileNode, folder: StorageRef?, name: String?, result: StorageRef, bytes: Long) {
            record(source, ItemState.DONE, folder, name, result)
            val finished = progress.doneFiles + 1
            progress = progress.copy(
                doneFiles = finished,
                // Moves within a volume are counted per entry, which can exceed the initial estimate.
                totalFiles = maxOf(progress.totalFiles, finished + progress.skippedFiles + progress.failedFiles),
                doneBytes = progress.doneBytes + bytes,
            )
            onProgress(progress)
        }

        private suspend fun finishSkipped(source: FileNode): Boolean {
            record(source, ItemState.SKIPPED, null, null, null)
            progress = progress.copy(
                skippedFiles = progress.skippedFiles + 1,
                doneBytes = progress.doneBytes + if (source.isDirectory) 0 else source.size,
            )
            onProgress(progress)
            return false
        }

        private suspend fun fail(key: String, name: String, error: StorageException) {
            if (firstError == null) firstError = error.kind
            journal.record(request.jobId, TransferItem(key, name, ItemState.FAILED, error = error.kind))
            progress = progress.copy(failedFiles = progress.failedFiles + 1)
            onProgress(progress)
        }

        private fun tempName(source: FileNode) = "$TEMP_PREFIX${request.jobId}-${id(source.key)}.part"
        private fun backupName(source: FileNode) = backupName(source.key)
        private fun backupName(key: String) = "$TEMP_PREFIX${request.jobId}-${id(key)}.bak"
    }

    /** Ends the job at once; carries the reason up through nested folders. */
    private class JobStopped(val reason: StorageException) : Exception(reason)

    private sealed interface Decision {
        data object Replace : Decision
        data object Skip : Decision
        data class UseName(val name: String) : Decision
    }

    /** Removes partial files that an abandoned job left behind. Never touches finished files. */
    fun discardPartials(jobId: Long, items: List<TransferItem>) {
        for (item in items) {
            if (item.state != ItemState.COPYING || item.targetFolderKey == null) continue
            val folder = StorageRef.parse(item.targetFolderKey)
            runCatching { gateway.child(folder, "$TEMP_PREFIX$jobId-${id(item.sourceKey)}.part")?.let { gateway.delete(it.ref) } }
            runCatching {
                gateway.child(folder, "$TEMP_PREFIX$jobId-${id(item.sourceKey)}.bak")?.let { restoreOrDropBackup(folder, it, item) }
            }
        }
    }

    /**
     * [backup] is the user's previous file, set aside by a replace that never reported completion.
     * It is dropped only when the new file is demonstrably in place, otherwise it gets a name back.
     */
    private fun restoreOrDropBackup(folder: StorageRef, backup: FileNode, item: TransferItem) {
        val name = item.targetName ?: return
        val current = gateway.child(folder, name)
        when {
            current == null -> gateway.rename(backup.ref, name)
            current.size == item.size -> gateway.delete(backup.ref)
            else -> gateway.rename(backup.ref, FileNames.nextAvailable(name) { gateway.child(folder, it) != null })
        }
    }

    companion object {
        const val TEMP_PREFIX = ".phonedrawer-"
        private const val BUFFER = 512 * 1024

        /** Short stable name for a source, so a restarted job finds its own partial file. */
        internal fun id(key: String): String = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

        private fun InputStream.readFully(buffer: ByteArray): Int {
            var total = 0
            while (total < buffer.size) {
                val read = read(buffer, total, buffer.size - total)
                if (read < 0) break
                total += read
            }
            return total
        }
    }
}
