package com.abhishek.phonedrawer.domain.tools

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.domain.cleanup.toHex
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.InputStream
import java.security.MessageDigest

enum class HashAlgorithm(val label: String, val length: Int) {
    SHA_256("SHA-256", 64), SHA_512("SHA-512", 128), SHA_1("SHA-1", 40), MD5("MD5", 32);

    companion object {
        /** Recognises a pasted checksum by its length. */
        fun ofChecksum(text: String): HashAlgorithm? = text.trim().takeIf { t -> t.all { it.isLetterOrDigit() } }?.let { t -> entries.firstOrNull { it.length == t.length } }
    }
}

/** Block for block difference of two files; [firstDifference] is null when they are identical. */
data class FileComparison(val identical: Boolean, val firstDifference: Long?, val sizeA: Long, val sizeB: Long)

enum class FolderDifference { ONLY_LEFT, ONLY_RIGHT, CHANGED, SAME }

data class FolderEntry(val path: String, val left: FileNode?, val right: FileNode?, val difference: FolderDifference)

/** File utilities without UI. Every method streams and can be cancelled. */
class FileTools(private val gateway: StorageGateway) {
    suspend fun hash(node: FileNode, algorithm: HashAlgorithm, onProgress: (Long) -> Unit = {}): String {
        val digest = MessageDigest.getInstance(algorithm.label)
        gateway.openInput(node.ref).use { input ->
            val buffer = ByteArray(BUFFER)
            var done = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                done += n
                onProgress(done)
            }
        }
        return digest.digest().toHex()
    }

    suspend fun compareFiles(a: FileNode, b: FileNode, onProgress: (Long) -> Unit = {}): FileComparison {
        var position = 0L
        gateway.openInput(a.ref).use { left ->
            gateway.openInput(b.ref).use { right ->
                val x = ByteArray(BUFFER)
                val y = ByteArray(BUFFER)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = left.readBlock(x)
                    val m = right.readBlock(y)
                    val common = minOf(n, m)
                    for (i in 0 until common) if (x[i] != y[i]) return FileComparison(false, position + i, a.size, b.size)
                    if (n != m) return FileComparison(false, position + common, a.size, b.size)
                    if (n == 0) return FileComparison(true, null, a.size, b.size)
                    position += n
                    onProgress(position)
                }
            }
        }
    }

    /** Compares by relative path. With [byContent], equal sizes are confirmed byte by byte. */
    suspend fun compareFolders(left: StorageRef, right: StorageRef, byContent: Boolean, onProgress: (Int) -> Unit = {}): List<FolderEntry> {
        val a = index(left)
        val b = index(right)
        var done = 0
        return (a.keys + b.keys).toSortedSet().map { path ->
            currentCoroutineContext().ensureActive()
            onProgress(++done)
            val x = a[path]
            val y = b[path]
            val difference = when {
                x == null -> FolderDifference.ONLY_RIGHT
                y == null -> FolderDifference.ONLY_LEFT
                x.isDirectory != y.isDirectory -> FolderDifference.CHANGED
                x.isDirectory -> FolderDifference.SAME
                x.size != y.size -> FolderDifference.CHANGED
                byContent -> if (compareFiles(x, y).identical) FolderDifference.SAME else FolderDifference.CHANGED
                // FAT volumes store times in two-second steps.
                kotlin.math.abs(x.lastModified - y.lastModified) > 2_000 -> FolderDifference.CHANGED
                else -> FolderDifference.SAME
            }
            FolderEntry(path, x, y, difference)
        }
    }

    private suspend fun index(root: StorageRef): Map<String, FileNode> {
        val result = HashMap<String, FileNode>()
        suspend fun visit(folder: StorageRef, prefix: String) {
            for (node in gateway.listAll(folder)) {
                currentCoroutineContext().ensureActive()
                result[prefix + node.name] = node
                if (node.isDirectory && !gateway.isSymbolicLink(node.ref)) visit(node.ref, "$prefix${node.name}/")
            }
        }
        visit(root, "")
        return result
    }

    /** Creates name.001, name.002, … and a checksum file, so that merging can prove it succeeded. */
    suspend fun split(source: FileNode, partSize: Long, folder: StorageRef, onProgress: (Long) -> Unit = {}): List<StorageRef> {
        require(partSize > 0)
        val count = (source.size + partSize - 1) / partSize
        if (count < 2) throw StorageException(ErrorKind.UNSUPPORTED)
        if (count > 999) throw StorageException(ErrorKind.TOO_LARGE)
        gateway.freeSpace(folder)?.let { if (source.size > it) throw StorageException(ErrorKind.STORAGE_FULL, amount = source.size - it) }
        val parts = ArrayList<StorageRef>()
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            var done = 0L
            gateway.openInput(source.ref).use { input ->
                val buffer = ByteArray(BUFFER)
                for (i in 1..count) {
                    val part = gateway.createFile(folder, "%s.%03d".format(java.util.Locale.ROOT, source.name, i))
                    parts += part
                    gateway.openOutput(part).use { out ->
                        var left = partSize
                        while (left > 0) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            left -= n
                            done += n
                            onProgress(done)
                        }
                        out.sync()
                    }
                }
            }
            if (done != source.size) throw StorageException(ErrorKind.SOURCE_CHANGED)
            val checksum = gateway.createFile(folder, source.name + CHECKSUM)
            parts += checksum
            gateway.openOutput(checksum).use { it.write("${digest.digest().toHex()}  ${source.name}\n".toByteArray()); it.sync() }
            return parts
        } catch (e: Throwable) {
            parts.forEach { runCatching { gateway.delete(it) } }
            throw e
        }
    }

    data class MergeResult(val file: StorageRef, /** Null when no checksum file was present. */ val verified: Boolean?)

    /** All parts belonging to the chosen one, in order; empty when the sequence has a gap. */
    fun partsOf(part: FileNode): List<FileNode> {
        val folder = gateway.parent(part.ref) ?: return emptyList()
        val stem = part.name.substringBeforeLast('.')
        val parts = gateway.listAll(folder).filter { !it.isDirectory && it.name.length == stem.length + 4 && it.name.startsWith("$stem.") && it.name.takeLast(3).all(Char::isDigit) }.sortedBy { it.name }
        return if (parts.withIndex().all { (i, n) -> n.name.takeLast(3).toInt() == i + 1 }) parts else emptyList()
    }

    suspend fun merge(part: FileNode, onProgress: (Long) -> Unit = {}): MergeResult {
        val parts = partsOf(part)
        if (parts.isEmpty()) throw StorageException(ErrorKind.CORRUPTED)
        val folder = gateway.parent(part.ref) ?: throw StorageException(ErrorKind.INVALID_DESTINATION)
        val stem = part.name.substringBeforeLast('.')
        val total = parts.sumOf { it.size }
        gateway.freeSpace(folder)?.let { if (total > it) throw StorageException(ErrorKind.STORAGE_FULL, amount = total - it) }
        val temp = gateway.createFile(folder, FileNames.nextAvailable(".phonedrawer-merge.part") { gateway.child(folder, it) != null })
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            var done = 0L
            gateway.openOutput(temp).use { out ->
                val buffer = ByteArray(BUFFER)
                for (p in parts) gateway.openInput(p.ref).use { input ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        onProgress(done)
                    }
                }
                out.sync()
            }
            val expected = gateway.child(folder, stem + CHECKSUM)?.let { c -> gateway.openInput(c.ref).use { it.readBytes().decodeToString().substringBefore(' ').trim() } }
            val verified = expected?.let { it.equals(digest.digest().toHex(), ignoreCase = true) }
            if (verified == false) throw StorageException(ErrorKind.VERIFICATION_FAILED)
            return MergeResult(gateway.rename(temp, FileNames.nextAvailable(stem) { gateway.child(folder, it) != null }), verified)
        } catch (e: Throwable) {
            runCatching { gateway.delete(temp) }
            throw e
        }
    }

    private fun InputStream.readBlock(buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    companion object {
        private const val BUFFER = 256 * 1024
        const val CHECKSUM = ".sha256"
    }
}
