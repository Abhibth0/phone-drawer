package com.abhishek.phonedrawer.core.filesystem

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.Os
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.common.toErrorKind
import java.io.FileOutputStream
import java.io.InputStream

/** Folders the user granted through the system picker, including USB drives and cloud-free providers. */
class DocumentStorageProvider(private val context: Context) : StorageProvider {
    private val resolver: ContentResolver get() = context.contentResolver

    override fun handles(ref: StorageRef) = ref is StorageRef.Document

    private fun uri(ref: StorageRef): Uri = Uri.parse(ref.key)

    private val columns = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE,
        Document.COLUMN_LAST_MODIFIED,
        Document.COLUMN_FLAGS,
    )

    override fun stat(ref: StorageRef): FileNode? = try {
        query(uri(ref), uri(ref)).firstOrNull()
    } catch (e: StorageException) {
        if (e.kind == ErrorKind.PERMISSION_DENIED) throw e else null
    }

    private fun query(target: Uri, tree: Uri, limit: Int = Int.MAX_VALUE, onRow: ((FileNode) -> Unit)? = null): List<FileNode> {
        val rows = ArrayList<FileNode>()
        translating {
            resolver.query(target, columns, null, null, null)?.use { c ->
                while (c.moveToNext() && rows.size < limit) {
                    val mime = c.getString(2)
                    val flags = c.getInt(5)
                    val isDir = mime == Document.MIME_TYPE_DIR
                    val node = FileNode(
                        ref = StorageRef.Document(
                            DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)).toString(),
                        ),
                        name = c.getString(1) ?: c.getString(0).substringAfterLast('/'),
                        isDirectory = isDir,
                        size = if (isDir || c.isNull(3)) 0 else c.getLong(3),
                        lastModified = if (c.isNull(4)) 0 else c.getLong(4),
                        mimeType = if (isDir) null else mime,
                        canWrite = flags and (Document.FLAG_SUPPORTS_WRITE or Document.FLAG_DIR_SUPPORTS_CREATE) != 0,
                    )
                    if (onRow != null) onRow(node) else rows += node
                }
            } ?: throw StorageException(ErrorKind.STORAGE_DISCONNECTED)
        }
        return rows
    }

    private fun childrenUri(folder: StorageRef): Uri {
        val u = uri(folder)
        return DocumentsContract.buildChildDocumentsUriUsingTree(u, DocumentsContract.getDocumentId(u))
    }

    override fun list(folder: StorageRef, batchSize: Int, onBatch: (List<FileNode>) -> Unit) {
        val batch = ArrayList<FileNode>(batchSize)
        query(childrenUri(folder), uri(folder)) {
            batch += it
            if (batch.size >= batchSize) {
                onBatch(batch.toList())
                batch.clear()
            }
        }
        onBatch(batch)
    }

    override fun child(folder: StorageRef, name: String): FileNode? {
        var match: FileNode? = null
        query(childrenUri(folder), uri(folder)) { if (it.name.equals(name, ignoreCase = true)) match = it }
        return match
    }

    /** Works for providers with path-like document IDs, which covers Android's own storage providers. */
    override fun parent(ref: StorageRef): StorageRef? {
        val u = uri(ref)
        val id = DocumentsContract.getDocumentId(u)
        val treeId = DocumentsContract.getTreeDocumentId(u)
        if (id == treeId || !id.startsWith(treeId)) return null
        val parentId = id.substringBeforeLast('/', missingDelimiterValue = treeId).let {
            if (it.length < treeId.length) treeId else it
        }
        return StorageRef.Document(DocumentsContract.buildDocumentUriUsingTree(u, parentId).toString())
    }

    override fun createDirectory(parent: StorageRef, name: String): FileNode {
        val ref = create(parent, name, Document.MIME_TYPE_DIR)
        return stat(ref) ?: throw StorageException(ErrorKind.IO)
    }

    override fun createFile(parent: StorageRef, name: String): StorageRef {
        // A generic type stops providers from appending a second extension to the requested name.
        val ref = create(parent, name, "application/octet-stream")
        val actual = stat(ref)?.name
        if (actual != null && actual != name) {
            return runCatching { rename(ref, name) }.getOrDefault(ref)
        }
        return ref
    }

    private fun create(parent: StorageRef, name: String, mime: String): StorageRef {
        if (FileNames.validate(name) != null) throw StorageException(ErrorKind.INVALID_NAME)
        if (child(parent, name) != null) throw StorageException(ErrorKind.ALREADY_EXISTS)
        val created = translating { DocumentsContract.createDocument(resolver, uri(parent), mime, name) }
            ?: throw StorageException(ErrorKind.READ_ONLY)
        return StorageRef.Document(created.toString())
    }

    override fun openInput(ref: StorageRef): InputStream =
        translating { resolver.openInputStream(uri(ref)) } ?: throw StorageException(ErrorKind.NOT_FOUND)

    override fun openOutput(ref: StorageRef, append: Boolean): SyncOutputStream {
        if (append) throw StorageException(ErrorKind.UNSUPPORTED)
        val descriptor = translating { resolver.openFileDescriptor(uri(ref), "wt") }
            ?: throw StorageException(ErrorKind.READ_ONLY)
        val out = FileOutputStream(descriptor.fileDescriptor)
        return object : SyncOutputStream() {
            override fun write(b: Int) = out.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun close() {
                out.close()
                descriptor.close()
            }

            override fun sync() {
                out.flush()
                // Pipes used by some providers cannot be synced; verification still protects the data.
                runCatching { Os.fsync(descriptor.fileDescriptor) }
            }
        }
    }

    override fun rename(ref: StorageRef, newName: String): StorageRef {
        if (FileNames.validate(newName) != null) throw StorageException(ErrorKind.INVALID_NAME)
        parent(ref)?.let { if (child(it, newName) != null) throw StorageException(ErrorKind.ALREADY_EXISTS) }
        val renamed = translating { DocumentsContract.renameDocument(resolver, uri(ref), newName) }
        return if (renamed == null) ref else StorageRef.Document(renamed.toString())
    }

    override fun delete(ref: StorageRef) {
        val deleted = translating { DocumentsContract.deleteDocument(resolver, uri(ref)) }
        if (!deleted) throw StorageException(ErrorKind.PERMISSION_DENIED)
    }

    override fun moveNative(ref: StorageRef, targetFolder: StorageRef, newName: String): StorageRef? {
        val source = stat(ref) ?: throw StorageException(ErrorKind.NOT_FOUND)
        if (source.name != newName) return null
        val from = parent(ref) ?: return null
        if (uri(ref).authority != uri(targetFolder).authority) return null
        if (child(targetFolder, newName) != null) throw StorageException(ErrorKind.ALREADY_EXISTS)
        return try {
            DocumentsContract.moveDocument(resolver, uri(ref), uri(from), uri(targetFolder))
                ?.let { StorageRef.Document(it.toString()) }
        } catch (_: Exception) {
            null
        }
    }

    override fun freeSpace(ref: StorageRef): Long? = runCatching {
        resolver.openFileDescriptor(uri(ref), "r")?.use {
            val s = Os.fstatvfs(it.fileDescriptor)
            s.f_bavail * s.f_frsize
        }
    }.getOrNull()

    /** Providers throw every kind of unchecked exception, so none may escape untranslated. */
    private inline fun <T> translating(block: () -> T): T = try {
        block()
    } catch (e: StorageException) {
        throw e
    } catch (e: SecurityException) {
        throw StorageException(ErrorKind.PERMISSION_DENIED, cause = e)
    } catch (e: IllegalArgumentException) {
        throw StorageException(ErrorKind.NOT_FOUND, cause = e)
    } catch (e: Exception) {
        throw StorageException(e.toErrorKind(), cause = e)
    }
}
