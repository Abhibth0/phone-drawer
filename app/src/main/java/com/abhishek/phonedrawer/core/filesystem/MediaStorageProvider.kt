package com.abhishek.phonedrawer.core.filesystem

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.common.toErrorKind
import java.io.InputStream

/**
 * Read access to single content URIs: MediaStore rows in limited-access mode and files shared by
 * other apps. Android requires a system dialog to change these, so writing is unsupported here;
 * deletion goes through MediaStore's own request (see FileActionsViewModel).
 */
class MediaStorageProvider(private val context: Context) : StorageProvider {
    override fun handles(ref: StorageRef) = ref is StorageRef.Media

    override fun stat(ref: StorageRef): FileNode? = try {
        val uri = Uri.parse(ref.key)
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return null
            fun index(name: String) = c.getColumnIndex(name).takeIf { it >= 0 && !c.isNull(it) }
            FileNode(
                ref = ref,
                name = index(OpenableColumns.DISPLAY_NAME)?.let(c::getString)
                    ?: uri.lastPathSegment ?: "file",
                isDirectory = false,
                size = index(OpenableColumns.SIZE)?.let(c::getLong) ?: 0,
                lastModified = index(MediaStore.MediaColumns.DATE_MODIFIED)?.let { c.getLong(it) * 1000 } ?: 0,
                mimeType = context.contentResolver.getType(uri),
                canWrite = false,
            )
        }
    } catch (_: Exception) {
        null
    }

    override fun openInput(ref: StorageRef): InputStream = try {
        context.contentResolver.openInputStream(Uri.parse(ref.key))
    } catch (e: Exception) {
        throw StorageException(e.toErrorKind(), cause = e)
    } ?: throw StorageException(ErrorKind.NOT_FOUND)

    override fun list(folder: StorageRef, batchSize: Int, onBatch: (List<FileNode>) -> Unit) = unsupported()
    override fun child(folder: StorageRef, name: String): FileNode? = null
    override fun parent(ref: StorageRef): StorageRef? = null
    override fun createDirectory(parent: StorageRef, name: String) = unsupported()
    override fun createFile(parent: StorageRef, name: String) = unsupported()
    override fun openOutput(ref: StorageRef, append: Boolean) = unsupported()
    override fun rename(ref: StorageRef, newName: String) = unsupported()
    override fun delete(ref: StorageRef) = unsupported()
    override fun moveNative(ref: StorageRef, targetFolder: StorageRef, newName: String): StorageRef? = null
    override fun freeSpace(ref: StorageRef): Long? = null

    private fun unsupported(): Nothing = throw StorageException(ErrorKind.PERMISSION_DENIED)
}
