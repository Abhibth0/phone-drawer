package com.abhishek.phonedrawer.core.filesystem

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException

/** Routes every call to the provider responsible for the reference. */
class StorageGateway(private val providers: List<StorageProvider>) : StorageProvider {

    private fun of(ref: StorageRef) =
        providers.firstOrNull { it.handles(ref) } ?: throw StorageException(ErrorKind.UNSUPPORTED)

    override fun handles(ref: StorageRef) = providers.any { it.handles(ref) }
    override fun stat(ref: StorageRef) = of(ref).stat(ref)
    override fun list(folder: StorageRef, batchSize: Int, onBatch: (List<FileNode>) -> Unit) =
        of(folder).list(folder, batchSize, onBatch)

    override fun child(folder: StorageRef, name: String) = of(folder).child(folder, name)
    override fun parent(ref: StorageRef) = of(ref).parent(ref)
    override fun createDirectory(parent: StorageRef, name: String) = of(parent).createDirectory(parent, name)
    override fun createFile(parent: StorageRef, name: String) = of(parent).createFile(parent, name)
    override fun openInput(ref: StorageRef) = of(ref).openInput(ref)
    override fun openOutput(ref: StorageRef, append: Boolean) = of(ref).openOutput(ref, append)
    override fun rename(ref: StorageRef, newName: String) = of(ref).rename(ref, newName)
    override fun delete(ref: StorageRef) = of(ref).delete(ref)
    override fun freeSpace(ref: StorageRef) = of(ref).freeSpace(ref)
    override fun setLastModified(ref: StorageRef, time: Long) = of(ref).setLastModified(ref, time)
    override fun supportsAppend(ref: StorageRef) = of(ref).supportsAppend(ref)
    override fun isSymbolicLink(ref: StorageRef) = of(ref).isSymbolicLink(ref)

    override fun moveNative(ref: StorageRef, targetFolder: StorageRef, newName: String): StorageRef? {
        val provider = of(ref)
        return if (provider === of(targetFolder)) provider.moveNative(ref, targetFolder, newName) else null
    }

    /** Deletes a tree bottom-up without following links. [onDeleted] receives each removed item. */
    fun deleteRecursively(node: FileNode, onDeleted: (FileNode) -> Unit = {}) {
        if (node.isDirectory && !isSymbolicLink(node.ref)) {
            for (child in listAll(node.ref)) deleteRecursively(child, onDeleted)
        }
        delete(node.ref)
        onDeleted(node)
    }

    /** Depth-first walk. Links to folders are reported but never entered, so cycles cannot occur. */
    fun walk(root: FileNode, visit: (FileNode) -> Boolean) {
        if (!visit(root) || !root.isDirectory || isSymbolicLink(root.ref)) return
        val children = try {
            listAll(root.ref)
        } catch (_: StorageException) {
            return
        }
        for (child in children) walk(child, visit)
    }

    fun requireNode(ref: StorageRef): FileNode = stat(ref) ?: throw StorageException(ErrorKind.NOT_FOUND)
}
