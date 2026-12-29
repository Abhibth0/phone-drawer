package com.abhishek.phonedrawer.core.filesystem

import java.io.InputStream
import java.io.OutputStream

/** Output that can be forced to the physical medium before a transfer is considered complete. */
abstract class SyncOutputStream : OutputStream() {
    abstract fun sync()
}

/**
 * One storage technology. All calls block and must run on an I/O dispatcher; all of them throw
 * [com.abhishek.phonedrawer.core.common.StorageException] (or another IOException) on failure.
 */
interface StorageProvider {
    fun handles(ref: StorageRef): Boolean

    /** Null when the item does not exist. */
    fun stat(ref: StorageRef): FileNode?

    /** Lists children, handing them over in batches so large folders appear incrementally. */
    fun list(folder: StorageRef, batchSize: Int = 300, onBatch: (List<FileNode>) -> Unit)

    fun child(folder: StorageRef, name: String): FileNode?

    fun parent(ref: StorageRef): StorageRef?

    fun createDirectory(parent: StorageRef, name: String): FileNode

    /** Creates an empty file and fails when the name is taken. */
    fun createFile(parent: StorageRef, name: String): StorageRef

    fun openInput(ref: StorageRef): InputStream

    fun openOutput(ref: StorageRef, append: Boolean = false): SyncOutputStream

    fun rename(ref: StorageRef, newName: String): StorageRef

    /** Deletes a file or an empty directory. */
    fun delete(ref: StorageRef)

    /**
     * Moves without copying data, or returns null when that is impossible (different volume,
     * provider without support). Never overwrites.
     */
    fun moveNative(ref: StorageRef, targetFolder: StorageRef, newName: String): StorageRef?

    /** Free bytes at the location, or null when the provider cannot tell. */
    fun freeSpace(ref: StorageRef): Long?

    fun setLastModified(ref: StorageRef, time: Long): Boolean = false

    /** True when a partially written file can be continued with [openOutput] in append mode. */
    fun supportsAppend(ref: StorageRef): Boolean = false

    /** True for a symbolic link, which is never followed while copying or deleting. */
    fun isSymbolicLink(ref: StorageRef): Boolean = false
}

fun StorageProvider.listAll(folder: StorageRef): List<FileNode> =
    buildList { list(folder) { addAll(it) } }
