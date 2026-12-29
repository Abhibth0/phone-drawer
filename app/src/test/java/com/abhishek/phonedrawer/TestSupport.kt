package com.abhishek.phonedrawer

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.filesystem.LocalStorageProvider
import com.abhishek.phonedrawer.core.filesystem.StorageProvider
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.SyncOutputStream
import com.abhishek.phonedrawer.core.transfer.TransferItem
import com.abhishek.phonedrawer.core.transfer.TransferJournal
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import kotlin.random.Random

/** Real files with switchable faults, standing in for full, unplugged or lying storage. */
class FaultyProvider(private val real: StorageProvider = LocalStorageProvider()) : StorageProvider by real {
    /** Fails writes below this folder after the given number of bytes. */
    var failWritesUnder: File? = null
    var failAfterBytes = Long.MAX_VALUE
    var failure: () -> Exception = { StorageException(ErrorKind.STORAGE_FULL) }

    /** Reported free space; null asks the real disk. */
    var free: Long? = null

    /** Flips one bit of everything written, as a failing card would. */
    var corruptWrites = false

    /** Runs once after the first chunk of any source was read. */
    var afterFirstRead: (() -> Unit)? = null

    /** Folder that vanishes together with everything in it once [failure] was raised. */
    var disconnected: File? = null

    private fun gone(ref: StorageRef) = disconnected?.let { ref.key == it.path || ref.key.startsWith(it.path + "/") } ?: false

    override fun stat(ref: StorageRef) = if (gone(ref)) null else real.stat(ref)
    override fun freeSpace(ref: StorageRef) = free ?: real.freeSpace(ref)

    override fun openInput(ref: StorageRef): InputStream {
        val input = real.openInput(ref)
        return object : InputStream() {
            override fun read() = input.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = input.read(b, off, len)
                afterFirstRead?.let { afterFirstRead = null; it() }
                return n
            }
            override fun close() = input.close()
        }
    }

    override fun openOutput(ref: StorageRef, append: Boolean): SyncOutputStream {
        val out = real.openOutput(ref, append)
        val limited = failWritesUnder?.let { ref.key.startsWith(it.path) } ?: false
        var written = 0L
        return object : SyncOutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (limited && written + len > failAfterBytes) {
                    out.write(b, off, (failAfterBytes - written).toInt().coerceAtLeast(0))
                    throw failure()
                }
                written += len
                if (corruptWrites && len > 0) {
                    val copy = b.copyOfRange(off, off + len)
                    copy[0] = (copy[0].toInt() xor 1).toByte()
                    out.write(copy, 0, len)
                } else {
                    out.write(b, off, len)
                }
            }
            override fun flush() = out.flush()
            override fun close() = out.close()
            override fun sync() = out.sync()
        }
    }
}

class MemoryJournal : TransferJournal {
    val items = LinkedHashMap<String, TransferItem>()
    var onRecord: (TransferItem) -> Unit = {}
    override suspend fun load(jobId: Long) = items.values.toList()
    override suspend fun record(jobId: Long, item: TransferItem) {
        items[item.sourceKey] = item
        onRecord(item)
    }
}

fun tempDir(): File = Files.createTempDirectory("pd-test").toFile().canonicalFile

fun File.randomFile(name: String, size: Int, seed: Int = size): File {
    val file = File(this, name)
    file.parentFile!!.mkdirs()
    file.writeBytes(Random(seed).nextBytes(size))
    file.setLastModified(1_700_000_000_000)
    return file
}

fun File.names(): List<String> = list().orEmpty().sorted()
val File.ref get() = StorageRef.Local(path)
