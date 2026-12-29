package com.abhishek.phonedrawer.data.search

import androidx.sqlite.db.SimpleSQLiteQuery
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.database.IndexedFileEntity
import com.abhishek.phonedrawer.core.database.LibraryDao
import com.abhishek.phonedrawer.core.database.SearchDao
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.LocalStorageProvider
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.core.permissions.StorageAccess
import com.abhishek.phonedrawer.domain.search.SearchSpec
import com.abhishek.phonedrawer.domain.search.TextExtractor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class IndexStatus(val running: Boolean = false, val scanned: Int = 0, val lastFinished: Long = 0)

/** Local filename index (and optional text index) of everything on the mounted volumes. */
@Singleton
class IndexRepository @Inject constructor(
    private val dao: SearchDao,
    private val library: LibraryDao,
    private val volumes: VolumeRepository,
    private val access: StorageAccess,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
) {
    private val files = LocalStorageProvider()
    private val lock = Mutex()
    private val _status = MutableStateFlow(IndexStatus())
    val status = _status.asStateFlow()

    val fileCount = dao.fileCount()

    suspend fun isEmpty() = dao.fileCountNow() == 0

    /** Reconciles the index with the disk. Returns false when a scan is already running or not allowed. */
    suspend fun rebuild(): Boolean = withContext(dispatchers.io) {
        if (!access.hasFullAccess || !settings.current().searchIndexing || !lock.tryLock()) return@withContext false
        try {
            val scanId = System.currentTimeMillis()
            _status.value = IndexStatus(running = true, lastFinished = _status.value.lastFinished)
            val excluded = library.excludedPaths().toSet()
            val withContent = settings.current().contentIndexing
            val batch = ArrayList<IndexedFileEntity>(BATCH)
            var count = 0

            suspend fun flush() {
                dao.putFiles(batch.toList())
                batch.clear()
                _status.value = _status.value.copy(scanned = count)
            }

            for (root in volumes.volumeRoots()) {
                val stack = ArrayDeque<String>()
                stack += root
                while (stack.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    val dir = stack.removeLast()
                    if (skip(dir, excluded)) continue
                    val children = runCatching { files.listAll(StorageRef.Local(dir)) }.getOrNull() ?: continue
                    for (node in children) {
                        if (skip(node.key, excluded)) continue
                        batch += node.toEntity(scanId)
                        count++
                        if (node.isDirectory && !files.isSymbolicLink(node.ref)) stack += node.key
                        if (batch.size >= BATCH) flush()
                    }
                }
                flush()
                // Only reached after a complete pass, so an aborted scan never drops valid rows.
                dao.removeStale(root, scanId)
            }
            if (withContent) indexContent() else dao.clearContent()
            _status.value = IndexStatus(running = false, scanned = count, lastFinished = System.currentTimeMillis())
            true
        } finally {
            _status.value = _status.value.copy(running = false)
            lock.unlock()
        }
    }

    private fun skip(path: String, excluded: Set<String>): Boolean {
        val name = path.substringAfterLast('/')
        return name == TRASH_DIR || name.startsWith(".phonedrawer-") || path in excluded ||
            LocalStorageProvider.isRestricted(path)
    }

    private suspend fun indexContent() {
        val candidates = dao.query(
            SimpleSQLiteQuery(
                "SELECT * FROM indexed_files WHERE isDirectory = 0 AND hidden = 0 AND type IN ('TEXT','CODE','DOCUMENT','SPREADSHEET','PRESENTATION','EBOOK') AND size BETWEEN 1 AND ? LIMIT 20000",
                arrayOf<Any>(TextExtractor.MAX_BYTES),
            ),
        )
        for (file in candidates) {
            currentCoroutineContext().ensureActive()
            if (dao.content(file.path)?.modified == file.modified) continue
            val text = runCatching { TextExtractor.extract(File(file.path)) }.getOrNull() ?: continue
            dao.putContent(file.path, file.modified, text)
        }
    }

    suspend fun addTree(path: String) = withContext(dispatchers.io) {
        if (!settings.current().searchIndexing) return@withContext
        val excluded = library.excludedPaths().toSet()
        if (skip(path, excluded) || excluded.any { path.startsWith("$it/") }) return@withContext
        val now = System.currentTimeMillis()
        val rows = ArrayList<IndexedFileEntity>()
        val stack = ArrayDeque<FileNode>()
        files.stat(StorageRef.Local(path))?.let(stack::add)
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            rows += node.toEntity(now)
            if (node.isDirectory) runCatching { files.listAll(node.ref) }.getOrNull()?.let(stack::addAll)
            if (rows.size >= BATCH) {
                dao.putFiles(rows.toList())
                rows.clear()
            }
        }
        dao.putFiles(rows)
    }

    suspend fun removeTree(path: String) = dao.removeTree(path)

    suspend fun clear() {
        dao.clearFiles()
        dao.clearContent()
    }

    suspend fun clearContent() = dao.clearContent()

    suspend fun largest(minSize: Long, limit: Int) = dao.largest(minSize, limit).map { it.toNode() }

    suspend fun totalsByType() = dao.totalsByType()

    /** Indexed files matching a fixed SQL condition; [where] never contains user input. */
    suspend fun select(where: String, args: List<Any> = emptyList(), order: String = "size DESC", limit: Int = 5_000): List<FileNode> =
        dao.query(SimpleSQLiteQuery("SELECT * FROM indexed_files WHERE $where ORDER BY $order LIMIT $limit", args.toTypedArray())).map { it.toNode() }

    /** Files that satisfy the indexed part of [spec]; text and regex checks happen in the caller. */
    suspend fun search(spec: SearchSpec, limit: Int): List<FileNode> {
        val where = ArrayList<String>()
        val args = ArrayList<Any>()
        if (!spec.regex && spec.query.isNotBlank()) {
            // LIKE ignores ASCII case, so the exact case is verified by the caller.
            spec.query.trim().split(Regex("\\s+")).forEach {
                where += "name LIKE ? ESCAPE '\\'"
                args += "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            }
        }
        spec.folder?.let {
            where += "substr(path, 1, ?) = ?"
            args += it.length + 1
            args += "$it/"
        }
        val f = spec.filter
        if (!f.includeHidden) where += "hidden = 0"
        if (f.foldersOnly) where += "isDirectory = 1"
        if (f.types.isNotEmpty()) {
            where += "type IN (${f.types.joinToString { "?" }})"
            args.addAll(f.types.map { it.name })
        }
        if (f.extensions.isNotEmpty()) {
            where += "extension IN (${f.extensions.joinToString { "?" }})"
            args.addAll(f.extensions)
        }
        f.minSize?.let { where += "size >= ? AND isDirectory = 0"; args += it }
        f.maxSize?.let { where += "size <= ? AND isDirectory = 0"; args += it }
        f.modifiedAfter?.let { where += "modified >= ?"; args += it }
        f.modifiedBefore?.let { where += "modified <= ?"; args += it }
        val clause = if (where.isEmpty()) "" else " WHERE " + where.joinToString(" AND ")
        return dao.query(SimpleSQLiteQuery("SELECT * FROM indexed_files$clause ORDER BY modified DESC LIMIT $limit", args.toTypedArray()))
            .map { it.toNode() }
    }

    suspend fun searchContent(text: String): List<String> {
        val terms = text.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptyList()
        return dao.matchContent(terms.joinToString(" ") { "$it*" })
    }

    private fun FileNode.toEntity(scanId: Long) = IndexedFileEntity(
        path = key, parent = parentPath.orEmpty(), name = name, extension = extension, type = type.name, size = size,
        modified = lastModified, isDirectory = isDirectory, hidden = isHidden || "/." in key, scanId = scanId,
    )

    private fun IndexedFileEntity.toNode() = FileNode(
        ref = StorageRef.Local(path), name = name, isDirectory = isDirectory, size = size, lastModified = modified,
        parentPath = parent,
    )

    companion object {
        const val TRASH_DIR = ".PhoneDrawerTrash"
        private const val BATCH = 1_000
    }
}
