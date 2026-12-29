package com.abhishek.phonedrawer.core.archive

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.github.junrar.exception.UnsupportedRarVersionException
import com.github.junrar.exception.WrongPasswordException
import com.github.junrar.rarfile.FileHeader as RarHeader
import com.github.junrar.rarfile.HostSystem
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.tukaani.xz.LZMA2Options
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Date

enum class ArchiveFormat(val extension: String, val canCreate: Boolean, val canEncrypt: Boolean) {
    ZIP("zip", true, true),
    SEVEN_Z("7z", true, false),
    TAR("tar", true, false),
    TAR_GZ("tar.gz", true, false),
    GZIP("gz", true, false),
    TAR_BZ2("tar.bz2", false, false),
    TAR_XZ("tar.xz", false, false),
    BZIP2("bz2", false, false),
    XZ("xz", false, false),
    RAR("rar", false, false),
    ;

    companion object {
        fun of(name: String): ArchiveFormat? {
            val n = name.lowercase()
            return when {
                n.endsWith(".tar.gz") || n.endsWith(".tgz") -> TAR_GZ
                n.endsWith(".tar.bz2") || n.endsWith(".tbz2") -> TAR_BZ2
                n.endsWith(".tar.xz") || n.endsWith(".txz") -> TAR_XZ
                n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".apk") -> ZIP
                n.endsWith(".7z") -> SEVEN_Z
                n.endsWith(".tar") -> TAR
                n.endsWith(".gz") -> GZIP
                n.endsWith(".bz2") -> BZIP2
                n.endsWith(".xz") -> XZ
                n.endsWith(".rar") -> RAR
                else -> null
            }
        }

        fun byExtension(extension: String) = entries.first { it.extension == extension }
    }
}

data class ArchiveEntryInfo(
    /** Sanitised path with '/' separators and no leading or trailing slash. */
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val compressedSize: Long,
    val modified: Long,
    val encrypted: Boolean,
) {
    val name get() = path.substringAfterLast('/')
}

data class ArchiveListing(
    val format: ArchiveFormat,
    val entries: List<ArchiveEntryInfo>,
    val encrypted: Boolean,
    /** Entries that were hidden because extracting them would write outside the target. */
    val unsafeEntries: Int,
    val archiveSize: Long,
) {
    val totalSize get() = entries.sumOf { it.size.coerceAtLeast(0) }
    val fileCount get() = entries.count { !it.isDirectory }
}

/** Guards every extraction against hostile archives. Pure functions, covered by unit tests. */
object ArchiveSafety {
    const val MAX_ENTRIES = 200_000

    /** A real-world ratio rarely exceeds a few hundred; a bomb reaches many thousands. */
    const val MAX_RATIO = 1_000L
    const val RATIO_FLOOR = 100L * 1024 * 1024

    /**
     * Normalises an entry name, or returns null when it is absolute, escapes the target through
     * "..", or contains control characters.
     */
    fun safePath(raw: String): String? {
        val unified = raw.replace('\\', '/')
        if (unified.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(unified)) return null
        if (unified.any { it.code < 0x20 }) return null
        val parts = unified.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }

    fun requirePlausible(written: Long, archiveSize: Long) {
        if (written > RATIO_FLOOR && archiveSize > 0 && written / archiveSize > MAX_RATIO) {
            throw StorageException(ErrorKind.UNSAFE_ARCHIVE)
        }
    }
}

/** Where to put an extracted file whose name is already taken. */
data class Placement(val name: String, val replace: Boolean)

/** Callbacks a running archive job uses to report progress and to honour pause and cancel. */
interface ArchiveMonitor {
    fun check()
    fun entry(name: String, size: Long)
    fun bytes(count: Long)

    object None : ArchiveMonitor {
        override fun check() = Unit
        override fun entry(name: String, size: Long) = Unit
        override fun bytes(count: Long) = Unit
    }
}

/** All methods block; call them on an I/O dispatcher. Archives are read from local files only. */
class ArchiveEngine(private val gateway: StorageGateway) {

    fun list(archive: File, password: CharArray? = null): ArchiveListing {
        val format = ArchiveFormat.of(archive.name) ?: throw StorageException(ErrorKind.UNSUPPORTED)
        val entries = ArrayList<ArchiveEntryInfo>()
        var unsafe = 0
        fun add(raw: String, dir: Boolean, size: Long, packed: Long, modified: Long, encrypted: Boolean, link: Boolean = false) {
            val path = ArchiveSafety.safePath(raw)
            if (path == null || link) unsafe++ else entries += ArchiveEntryInfo(path, dir, size, packed, modified, encrypted)
            if (entries.size > ArchiveSafety.MAX_ENTRIES) throw StorageException(ErrorKind.TOO_LARGE)
        }
        var encrypted = false
        translating {
            when (format) {
                ArchiveFormat.ZIP -> ZipFile(archive).use { zip ->
                    encrypted = zip.isEncrypted
                    zip.fileHeaders.forEach {
                        add(
                            it.fileName, it.isDirectory, it.uncompressedSize, it.compressedSize, it.lastModifiedTimeEpoch,
                            it.isEncrypted, isZipSymlink(it.externalFileAttributes),
                        )
                    }
                }
                ArchiveFormat.SEVEN_Z -> openSevenZ(archive, password).use { seven ->
                    for (e in seven.entries) {
                        if (e.isAntiItem) continue
                        add(e.name.orEmpty(), e.isDirectory, e.size, 0, if (e.hasLastModifiedDate) e.lastModifiedDate.time else 0, password != null)
                    }
                    encrypted = password != null
                }
                ArchiveFormat.RAR -> openRar(archive, password).use { rar ->
                    encrypted = rar.isEncrypted
                    rar.fileHeaders.forEach {
                        add(it.fileName, it.isDirectory, it.fullUnpackSize, it.fullPackSize, it.lastModifiedTime?.toMillis() ?: 0, it.isEncrypted, it.isLink())
                    }
                }
                ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ ->
                    openTar(archive, format).use { tar ->
                        while (true) {
                            val e = tar.nextEntry ?: break
                            add(e.name, e.isDirectory, e.size, 0, e.lastModifiedDate.time, false, e.isSymbolicLink || e.isLink)
                        }
                    }
                ArchiveFormat.GZIP, ArchiveFormat.BZIP2, ArchiveFormat.XZ ->
                    // Single-file formats carry no reliable size, so it is reported as unknown (-1).
                    add(archive.name.substringBeforeLast('.'), false, -1, archive.length(), archive.lastModified(), false)
            }
        }
        return ArchiveListing(format, entries, encrypted, unsafe, archive.length())
    }

    /**
     * Extracts into [target]. [selection] holds entry paths; a folder path includes its contents.
     * Existing files are never overwritten silently: [onExisting] decides, and null means skip.
     * Returns the number of extracted files.
     */
    fun extract(
        archive: File,
        target: StorageRef,
        password: CharArray?,
        selection: Set<String>,
        monitor: ArchiveMonitor = ArchiveMonitor.None,
        onExisting: (existing: FileNode, incoming: ArchiveEntryInfo, folder: StorageRef) -> Placement?,
    ): Int {
        val format = ArchiveFormat.of(archive.name) ?: throw StorageException(ErrorKind.UNSUPPORTED)
        val writer = Extractor(archive.length(), target, selection, monitor, onExisting)
        translating {
            when (format) {
                ArchiveFormat.ZIP -> ZipFile(archive, password).use { zip ->
                    if (zip.isEncrypted && password == null) throw StorageException(ErrorKind.PASSWORD_REQUIRED)
                    for (h in zip.fileHeaders) {
                        if (isZipSymlink(h.externalFileAttributes)) continue
                        writer.write(h.fileName, h.isDirectory, h.uncompressedSize, h.lastModifiedTimeEpoch) { zip.getInputStream(h) }
                    }
                }
                ArchiveFormat.SEVEN_Z -> openSevenZ(archive, password).use { seven ->
                    while (true) {
                        val e = seven.nextEntry ?: break
                        if (e.isAntiItem) continue
                        val time = if (e.hasLastModifiedDate) e.lastModifiedDate.time else 0
                        writer.write(e.name.orEmpty(), e.isDirectory, e.size, time) {
                            object : InputStream() {
                                override fun read() = seven.read()
                                override fun read(b: ByteArray, off: Int, len: Int) = seven.read(b, off, len)
                            }
                        }
                    }
                }
                ArchiveFormat.RAR -> openRar(archive, password).use { rar ->
                    for (h in rar.fileHeaders) {
                        if (h.isLink()) continue
                        writer.write(h.fileName, h.isDirectory, h.fullUnpackSize, h.lastModifiedTime?.toMillis() ?: 0) { rar.getInputStream(h) }
                    }
                }
                ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ ->
                    openTar(archive, format).use { tar ->
                        while (true) {
                            val e = tar.nextEntry ?: break
                            if (e.isSymbolicLink || e.isLink || !(e.isFile || e.isDirectory)) continue
                            writer.write(e.name, e.isDirectory, e.size, e.lastModifiedDate.time) { NonClosing(tar) }
                        }
                    }
                ArchiveFormat.GZIP, ArchiveFormat.BZIP2, ArchiveFormat.XZ ->
                    decompress(archive, format).use { stream ->
                        writer.write(archive.name.substringBeforeLast('.'), false, -1, archive.lastModified()) { stream }
                    }
            }
        }
        return writer.extracted
    }

    private inner class Extractor(
        private val archiveSize: Long,
        private val target: StorageRef,
        private val selection: Set<String>,
        private val monitor: ArchiveMonitor,
        private val onExisting: (FileNode, ArchiveEntryInfo, StorageRef) -> Placement?,
    ) {
        var extracted = 0
        private var written = 0L
        private var entries = 0
        private val folders = HashMap<String, StorageRef>()

        fun write(rawName: String, isDirectory: Boolean, size: Long, modified: Long, open: () -> InputStream) {
            monitor.check()
            if (++entries > ArchiveSafety.MAX_ENTRIES) throw StorageException(ErrorKind.UNSAFE_ARCHIVE)
            val path = ArchiveSafety.safePath(rawName) ?: return
            if (selection.isNotEmpty() && selection.none { path == it || path.startsWith("$it/") }) return
            if (isDirectory) {
                folder(path)
                return
            }
            val parent = folder(path.substringBeforeLast('/', ""))
            var name = FileNames.sanitize(path.substringAfterLast('/'))
            var replacing: FileNode? = null
            gateway.child(parent, name)?.let { existing ->
                val incoming = ArchiveEntryInfo(path, false, size, 0, modified, false)
                val placement = onExisting(existing, incoming, parent) ?: return
                name = placement.name
                if (placement.replace && !existing.isDirectory) replacing = existing
            }
            val free = gateway.freeSpace(parent)
            if (free != null && size > free) throw StorageException(ErrorKind.STORAGE_FULL, amount = size - free)
            monitor.entry(path, size)

            val temp = gateway.createFile(parent, FileNames.nextAvailable(".phonedrawer-extract.part") { gateway.child(parent, it) != null })
            try {
                gateway.openOutput(temp).use { out ->
                    open().use { input -> copy(input, out) }
                    out.sync()
                }
                gateway.setLastModified(temp, modified)
                val backup = replacing?.let {
                    gateway.rename(it.ref, FileNames.nextAvailable(".phonedrawer-extract.bak") { n -> gateway.child(parent, n) != null })
                }
                try {
                    gateway.rename(temp, name)
                } catch (e: Exception) {
                    backup?.let { gateway.rename(it, name) }
                    throw e
                }
                backup?.let { gateway.delete(it) }
                extracted++
            } catch (e: Throwable) {
                runCatching { gateway.delete(temp) }
                throw e
            }
        }

        private fun copy(input: InputStream, out: OutputStream) {
            val buffer = ByteArray(BUFFER)
            while (true) {
                monitor.check()
                val read = input.read(buffer)
                if (read < 0) break
                written += read
                // The declared size can lie, so the limit is enforced on what is really produced.
                ArchiveSafety.requirePlausible(written, archiveSize)
                out.write(buffer, 0, read)
                monitor.bytes(read.toLong())
            }
        }

        private fun folder(path: String): StorageRef {
            if (path.isEmpty()) return target
            return folders.getOrPut(path) {
                val parent = folder(path.substringBeforeLast('/', ""))
                val name = FileNames.sanitize(path.substringAfterLast('/'))
                val existing = gateway.child(parent, name)
                when {
                    existing == null -> gateway.createDirectory(parent, name).ref
                    existing.isDirectory -> existing.ref
                    else -> gateway.createDirectory(
                        parent,
                        FileNames.nextAvailable(name, true) { gateway.child(parent, it) != null },
                    ).ref
                }
            }
        }
    }

    /** Reads every entry completely so that checksums and passwords are verified, writing nothing. */
    fun test(archive: File, password: CharArray?, monitor: ArchiveMonitor = ArchiveMonitor.None) {
        val format = ArchiveFormat.of(archive.name) ?: throw StorageException(ErrorKind.UNSUPPORTED)
        val buffer = ByteArray(BUFFER)
        fun drain(name: String, size: Long, input: InputStream) {
            monitor.entry(name, size)
            while (true) {
                monitor.check()
                val read = input.read(buffer)
                if (read < 0) break
                monitor.bytes(read.toLong())
            }
        }
        translating {
            when (format) {
                ArchiveFormat.ZIP -> ZipFile(archive, password).use { zip ->
                    if (zip.isEncrypted && password == null) throw StorageException(ErrorKind.PASSWORD_REQUIRED)
                    zip.fileHeaders.filter { !it.isDirectory }.forEach { h ->
                        zip.getInputStream(h).use { drain(h.fileName, h.uncompressedSize, it) }
                    }
                }
                ArchiveFormat.SEVEN_Z -> openSevenZ(archive, password).use { seven ->
                    while (true) {
                        val e = seven.nextEntry ?: break
                        if (!e.isDirectory) drain(e.name.orEmpty(), e.size, seven.getInputStream(e))
                    }
                }
                ArchiveFormat.RAR -> openRar(archive, password).use { rar ->
                    rar.fileHeaders.filter { !it.isDirectory }.forEach { h ->
                        rar.getInputStream(h).use { drain(h.fileName, h.fullUnpackSize, it) }
                    }
                }
                ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ ->
                    openTar(archive, format).use { tar ->
                        while (true) {
                            val e = tar.nextEntry ?: break
                            drain(e.name, e.size, tar)
                        }
                    }
                ArchiveFormat.GZIP, ArchiveFormat.BZIP2, ArchiveFormat.XZ ->
                    decompress(archive, format).use { drain(archive.name, -1, it) }
            }
        }
    }

    /**
     * Creates an archive next to its final location and renames it when complete. 7z needs a
     * seekable file, so it is only offered for local folders.
     */
    fun create(
        sources: List<FileNode>,
        folder: StorageRef,
        fileName: String,
        format: ArchiveFormat,
        level: Int,
        password: CharArray?,
        monitor: ArchiveMonitor = ArchiveMonitor.None,
    ): StorageRef {
        if (!format.canCreate) throw StorageException(ErrorKind.UNSUPPORTED)
        if (password != null && !format.canEncrypt) throw StorageException(ErrorKind.UNSUPPORTED)
        val name = FileNames.nextAvailable(fileName) { gateway.child(folder, it) != null }
        val temp = gateway.createFile(folder, FileNames.nextAvailable(".phonedrawer-archive.part") { gateway.child(folder, it) != null })
        try {
            when (format) {
                ArchiveFormat.ZIP -> output(temp) { out -> writeZip(sources, out, level, password, monitor) }
                ArchiveFormat.TAR -> output(temp) { out -> writeTar(sources, out, monitor) }
                ArchiveFormat.TAR_GZ -> output(temp) { out ->
                    val parameters = GzipParameters().apply { compressionLevel = level.coerceIn(1, 9) }
                    GzipCompressorOutputStream(out, parameters).use { writeTar(sources, it, monitor) }
                }
                ArchiveFormat.GZIP -> {
                    val source = sources.singleOrNull()?.takeIf { !it.isDirectory } ?: throw StorageException(ErrorKind.UNSUPPORTED)
                    output(temp) { out ->
                        val parameters = GzipParameters().apply {
                            compressionLevel = level.coerceIn(1, 9)
                            setFileName(source.name)
                        }
                        GzipCompressorOutputStream(out, parameters).use { gz ->
                            monitor.entry(source.name, source.size)
                            pump(source, gz, monitor)
                        }
                    }
                }
                ArchiveFormat.SEVEN_Z -> writeSevenZ(sources, File(temp.localPath ?: throw StorageException(ErrorKind.UNSUPPORTED)), level, monitor)
                else -> throw StorageException(ErrorKind.UNSUPPORTED)
            }
            return gateway.rename(temp, name)
        } catch (e: Throwable) {
            runCatching { gateway.delete(temp) }
            throw e
        }
    }

    private inline fun output(ref: StorageRef, block: (OutputStream) -> Unit) {
        gateway.openOutput(ref).use { out ->
            val buffered = BufferedOutputStream(NonClosingOutput(out), BUFFER)
            block(buffered)
            buffered.flush()
            out.sync()
        }
    }

    private fun forEachEntry(sources: List<FileNode>, monitor: ArchiveMonitor, action: (path: String, node: FileNode) -> Unit) {
        fun visit(prefix: String, node: FileNode) {
            monitor.check()
            if (gateway.isSymbolicLink(node.ref)) return
            val path = prefix + node.name
            action(path, node)
            if (node.isDirectory) gateway.listAll(node.ref).forEach { visit("$path/", it) }
        }
        sources.forEach { visit("", it) }
    }

    private fun writeZip(sources: List<FileNode>, out: OutputStream, level: Int, password: CharArray?, monitor: ArchiveMonitor) {
        ZipOutputStream(out, password).use { zip ->
            forEachEntry(sources, monitor) { path, node ->
                val parameters = ZipParameters().apply {
                    fileNameInZip = if (node.isDirectory) "$path/" else path
                    compressionMethod = if (level == 0 || node.isDirectory) CompressionMethod.STORE else CompressionMethod.DEFLATE
                    if (level > 0) compressionLevel = CompressionLevel.entries.minBy { kotlin.math.abs(it.level - level) }
                    if (compressionMethod == CompressionMethod.STORE) entrySize = if (node.isDirectory) 0 else node.size
                    if (node.lastModified > 0) setLastModifiedFileTime(node.lastModified)
                    if (password != null && !node.isDirectory) {
                        isEncryptFiles = true
                        encryptionMethod = EncryptionMethod.AES
                        aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                    }
                }
                zip.putNextEntry(parameters)
                if (!node.isDirectory) {
                    monitor.entry(path, node.size)
                    pump(node, zip, monitor)
                }
                zip.closeEntry()
            }
        }
    }

    private fun writeTar(sources: List<FileNode>, out: OutputStream, monitor: ArchiveMonitor) {
        TarArchiveOutputStream(out, "UTF-8").use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            forEachEntry(sources, monitor) { path, node ->
                val entry = TarArchiveEntry(if (node.isDirectory) "$path/" else path)
                if (!node.isDirectory) entry.size = node.size
                if (node.lastModified > 0) entry.setModTime(node.lastModified)
                tar.putArchiveEntry(entry)
                if (!node.isDirectory) {
                    monitor.entry(path, node.size)
                    pump(node, tar, monitor)
                }
                tar.closeArchiveEntry()
            }
        }
    }

    private fun writeSevenZ(sources: List<FileNode>, file: File, level: Int, monitor: ArchiveMonitor) {
        SevenZOutputFile(file).use { seven ->
            // Small dictionaries keep memory use safe on low-end phones.
            val preset = LZMA2Options(level.coerceIn(0, 6)).apply { dictSize = dictSize.coerceAtMost(8 shl 20) }
            seven.setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, preset)))
            forEachEntry(sources, monitor) { path, node ->
                val entry = SevenZArchiveEntry().apply {
                    name = path
                    isDirectory = node.isDirectory
                    if (node.lastModified > 0) lastModifiedDate = Date(node.lastModified)
                }
                seven.putArchiveEntry(entry)
                if (!node.isDirectory) {
                    monitor.entry(path, node.size)
                    val sink = object : OutputStream() {
                        override fun write(b: Int) = seven.write(b)
                        override fun write(b: ByteArray, off: Int, len: Int) = seven.write(b, off, len)
                    }
                    pump(node, sink, monitor)
                }
                seven.closeArchiveEntry()
            }
        }
    }

    private fun pump(node: FileNode, out: OutputStream, monitor: ArchiveMonitor) {
        gateway.openInput(node.ref).use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                monitor.check()
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                monitor.bytes(read.toLong())
            }
        }
    }

    private fun isZipSymlink(attributes: ByteArray?): Boolean {
        if (attributes == null || attributes.size < 4) return false
        val mode = ((attributes[3].toInt() and 0xff) shl 8) or (attributes[2].toInt() and 0xff)
        return mode and 0xF000 == 0xA000
    }

    /** Unix archives store the link flag in the high bits of the file mode. */
    private fun RarHeader.isLink() =
        redirection != null || (hostOS == HostSystem.unix && fileAttr and 0xF000 == 0xA000)

    private fun openRar(archive: File, password: CharArray?) = try {
        com.github.junrar.Archive(archive, password?.concatToString())
    } catch (e: UnsupportedRarVersionException) {
        throw StorageException(ErrorKind.UNSUPPORTED, cause = e)
    }

    private fun openSevenZ(archive: File, password: CharArray?): SevenZFile =
        SevenZFile.builder().setFile(archive).setPassword(password).setMaxMemoryLimitKiB(256 * 1024).get()

    private fun openTar(archive: File, format: ArchiveFormat) = TarArchiveInputStream(
        when (format) {
            ArchiveFormat.TAR -> BufferedInputStream(archive.inputStream(), BUFFER)
            ArchiveFormat.TAR_GZ -> decompress(archive, ArchiveFormat.GZIP)
            ArchiveFormat.TAR_BZ2 -> decompress(archive, ArchiveFormat.BZIP2)
            else -> decompress(archive, ArchiveFormat.XZ)
        },
        "UTF-8",
    )

    private fun decompress(archive: File, format: ArchiveFormat): InputStream {
        val input = BufferedInputStream(archive.inputStream(), BUFFER)
        return when (format) {
            ArchiveFormat.GZIP -> GzipCompressorInputStream(input, true)
            ArchiveFormat.BZIP2 -> BZip2CompressorInputStream(input, true)
            else -> XZCompressorInputStream(input, true, 128 * 1024)
        }
    }

    private inline fun <T> translating(block: () -> T): T = try {
        block()
    } catch (e: StorageException) {
        throw e
    } catch (e: ZipException) {
        throw StorageException(
            when (e.type) {
                ZipException.Type.WRONG_PASSWORD -> ErrorKind.WRONG_PASSWORD
                ZipException.Type.UNSUPPORTED_ENCRYPTION, ZipException.Type.UNKNOWN_COMPRESSION_METHOD -> ErrorKind.UNSUPPORTED
                else -> ErrorKind.CORRUPTED
            },
            cause = e,
        )
    } catch (e: PasswordRequiredException) {
        throw StorageException(ErrorKind.PASSWORD_REQUIRED, cause = e)
    } catch (e: WrongPasswordException) {
        throw StorageException(ErrorKind.WRONG_PASSWORD, cause = e)
    } catch (e: com.github.junrar.exception.RarException) {
        throw StorageException(ErrorKind.CORRUPTED, cause = e)
    } catch (e: java.io.EOFException) {
        throw StorageException(ErrorKind.CORRUPTED, cause = e)
    } catch (e: IOException) {
        // Codecs report damaged data as a plain IOException, so anything unspecific means corruption.
        val kind = e.toErrorKind()
        throw StorageException(if (kind == ErrorKind.IO) ErrorKind.CORRUPTED else kind, cause = e)
    }

    private class NonClosing(private val stream: InputStream) : InputStream() {
        override fun read() = stream.read()
        override fun read(b: ByteArray, off: Int, len: Int) = stream.read(b, off, len)
    }

    private class NonClosingOutput(private val stream: OutputStream) : OutputStream() {
        override fun write(b: Int) = stream.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = stream.write(b, off, len)
        override fun flush() = stream.flush()
    }

    private companion object {
        const val BUFFER = 256 * 1024
    }
}
