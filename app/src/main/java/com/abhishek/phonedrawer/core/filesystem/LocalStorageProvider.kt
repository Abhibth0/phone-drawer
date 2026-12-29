package com.abhishek.phonedrawer.core.filesystem

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.common.toErrorKind
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

/** java.nio implementation. Has no Android dependency so the transfer engine is testable on the JVM. */
class LocalStorageProvider : StorageProvider {

    override fun handles(ref: StorageRef) = ref is StorageRef.Local

    private fun file(ref: StorageRef) = File((ref as StorageRef.Local).path)

    override fun stat(ref: StorageRef): FileNode? {
        val file = file(ref)
        return try {
            node(file.toPath(), Files.readAttributes(file.toPath(), BasicFileAttributes::class.java))
        } catch (_: IOException) {
            null
        }
    }

    private fun node(path: Path, attributes: BasicFileAttributes): FileNode {
        val file = path.toFile()
        return FileNode(
            ref = StorageRef.Local(file.path),
            name = file.name.ifEmpty { file.path },
            isDirectory = attributes.isDirectory,
            size = if (attributes.isDirectory) 0 else attributes.size(),
            lastModified = attributes.lastModifiedTime().toMillis(),
            parentPath = file.parent,
        )
    }

    override fun list(folder: StorageRef, batchSize: Int, onBatch: (List<FileNode>) -> Unit) {
        val dir = file(folder)
        val stream = try {
            Files.newDirectoryStream(dir.toPath())
        } catch (e: IOException) {
            throw when {
                !dir.exists() -> StorageException(ErrorKind.NOT_FOUND, cause = e)
                isRestricted(dir.path) -> StorageException(ErrorKind.RESTRICTED_LOCATION, cause = e)
                else -> StorageException(e.toErrorKind(), cause = e)
            }
        }
        stream.use { entries ->
            val batch = ArrayList<FileNode>(batchSize)
            for (path in entries) {
                val attributes = try {
                    Files.readAttributes(path, BasicFileAttributes::class.java)
                } catch (_: IOException) {
                    // Broken link or a file that vanished while listing.
                    runCatching {
                        Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    }.getOrNull() ?: continue
                }
                batch += node(path, attributes)
                if (batch.size >= batchSize) {
                    onBatch(batch.toList())
                    batch.clear()
                }
            }
            onBatch(batch)
        }
    }

    override fun child(folder: StorageRef, name: String): FileNode? =
        stat(StorageRef.Local(File(file(folder), name).path))

    override fun parent(ref: StorageRef): StorageRef? = file(ref).parent?.let { StorageRef.Local(it) }

    override fun createDirectory(parent: StorageRef, name: String): FileNode {
        val target = target(parent, name)
        translating { Files.createDirectory(target.toPath()) }
        return stat(StorageRef.Local(target.path)) ?: throw StorageException(ErrorKind.IO)
    }

    override fun createFile(parent: StorageRef, name: String): StorageRef {
        val target = target(parent, name)
        translating { Files.createFile(target.toPath()) }
        return StorageRef.Local(target.path)
    }

    private fun target(parent: StorageRef, name: String): File {
        if (FileNames.validate(name) != null) throw StorageException(ErrorKind.INVALID_NAME)
        val dir = file(parent)
        if (!dir.isDirectory) throw StorageException(ErrorKind.NOT_FOUND)
        val target = File(dir, name)
        if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            throw StorageException(ErrorKind.ALREADY_EXISTS)
        }
        return target
    }

    override fun openInput(ref: StorageRef): InputStream = translating { FileInputStream(file(ref)) }

    override fun openOutput(ref: StorageRef, append: Boolean): SyncOutputStream {
        val out = translating { FileOutputStream(file(ref), append) }
        return object : SyncOutputStream() {
            override fun write(b: Int) = out.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun flush() = out.flush()
            override fun close() = out.close()
            override fun sync() {
                out.flush()
                out.fd.sync()
            }
        }
    }

    override fun rename(ref: StorageRef, newName: String): StorageRef {
        if (FileNames.validate(newName) != null) throw StorageException(ErrorKind.INVALID_NAME)
        val source = file(ref)
        if (source.name == newName) return ref
        val target = File(source.parentFile, newName)
        if (source.name.equals(newName, ignoreCase = true)) {
            // Shared storage is case-insensitive, so change only the case through a temporary name.
            val temp = File(source.parentFile, ".pdrename-${System.nanoTime()}")
            atomicMove(source, temp)
            try {
                if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    throw StorageException(ErrorKind.ALREADY_EXISTS)
                }
                atomicMove(temp, target)
            } catch (e: IOException) {
                atomicMove(temp, source)
                throw e
            }
        } else {
            if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                throw StorageException(ErrorKind.ALREADY_EXISTS)
            }
            atomicMove(source, target)
        }
        return StorageRef.Local(target.path)
    }

    private fun atomicMove(source: File, target: File) = translating {
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    override fun delete(ref: StorageRef) {
        translating { Files.delete(file(ref).toPath()) }
    }

    override fun moveNative(ref: StorageRef, targetFolder: StorageRef, newName: String): StorageRef? {
        if (targetFolder !is StorageRef.Local) return null
        val target = target(targetFolder, newName)
        return try {
            Files.move(file(ref).toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            StorageRef.Local(target.path)
        } catch (_: AtomicMoveNotSupportedException) {
            null
        } catch (e: IOException) {
            // FUSE reports a cross-volume rename as a generic error; copying is the safe fallback,
            // unless the source is really gone or not writable.
            when (e.toErrorKind()) {
                ErrorKind.NOT_FOUND, ErrorKind.PERMISSION_DENIED, ErrorKind.READ_ONLY -> throw StorageException(e.toErrorKind(), cause = e)
                else -> null
            }
        }
    }

    override fun freeSpace(ref: StorageRef): Long? {
        var dir: File? = file(ref)
        while (dir != null && !dir.exists()) dir = dir.parentFile
        return dir?.usableSpace?.takeIf { it > 0 || dir.totalSpace > 0 }
    }

    override fun setLastModified(ref: StorageRef, time: Long) = time > 0 && file(ref).setLastModified(time)

    override fun supportsAppend(ref: StorageRef) = true

    override fun isSymbolicLink(ref: StorageRef) = Files.isSymbolicLink(file(ref).toPath())

    private inline fun <T> translating(block: () -> T): T = try {
        block()
    } catch (e: StorageException) {
        throw e
    } catch (e: IOException) {
        throw StorageException(e.toErrorKind(), cause = e)
    }

    companion object {
        private val restricted = Regex("""^/storage/(emulated/\d+|[^/]+)/Android/(data|obb)(/.*)?$""")

        /** Android blocks these folders for every app, even with all-files access. */
        fun isRestricted(path: String) = restricted.matches(path)
    }
}
