package com.abhishek.phonedrawer.data.vault

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.security.VaultCrypto
import com.abhishek.phonedrawer.core.security.VaultCrypto.Companion.hex
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

@Serializable
data class VaultItem(val id: String, val name: String, val size: Long, val modified: Long, val addedAt: Long, val origin: String? = null, val sha256: String = "")

/**
 * Encrypted files in the app's private folder. Names, dates and origins live only inside the
 * encrypted index; on disk there is nothing but random ids.
 */
class VaultStore(private val dir: File, master: ByteArray) {
    private val json = Json { ignoreUnknownKeys = true }
    private val fileKey = VaultCrypto.subkey(master, "files")
    private val indexKey = VaultCrypto.subkey(master, "index")
    private val index = File(dir, "index")
    private var items: List<VaultItem> = emptyList()

    init {
        dir.mkdirs()
        items = readIndex()
        // Remnants of an import that was cut off; they are not in the index and cannot be used.
        val known = items.mapTo(HashSet()) { it.id }
        dir.listFiles()?.forEach { if (it.name.endsWith(TEMP) || (it.name.endsWith(DATA) && it.name.removeSuffix(DATA) !in known)) it.delete() }
    }

    fun items() = items

    private fun readIndex(): List<VaultItem> {
        if (!index.exists()) return emptyList()
        return try {
            json.decodeFromString(VaultCrypto.sealer(indexKey).decrypt(index.readBytes(), INDEX).decodeToString())
        } catch (e: GeneralSecurityException) {
            throw StorageException(ErrorKind.CORRUPTED, cause = e)
        }
    }

    private fun writeIndex(next: List<VaultItem>) {
        val sealed = VaultCrypto.sealer(indexKey).encrypt(json.encodeToString(next).toByteArray(), INDEX)
        writeAtomically(index, sealed)
        items = next
    }

    private fun file(id: String) = File(dir, id + DATA)

    /**
     * Encrypts [source], then decrypts the result again and compares it with what was read.
     * Only a verified copy enters the index; the caller may then remove the original.
     */
    fun add(name: String, modified: Long, origin: String?, expectedSize: Long?, source: InputStream, check: () -> Unit = {}, onBytes: (Long) -> Unit = {}): VaultItem {
        val id = UUID.randomUUID().toString()
        val temp = File(dir, id + TEMP)
        try {
            if (expectedSize != null && expectedSize > dir.usableSpace) throw StorageException(ErrorKind.STORAGE_FULL, amount = expectedSize - dir.usableSpace)
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            FileOutputStream(temp).use { raw ->
                val out = VaultCrypto.encrypting(fileKey, NonClosing(raw), id)
                out.use { size = pump(DigestInputStream(source, digest), it, check, onBytes) }
                raw.fd.sync()
            }
            if (expectedSize != null && size != expectedSize) throw StorageException(ErrorKind.SOURCE_CHANGED)
            val hash = digest.digest()
            val verify = MessageDigest.getInstance("SHA-256")
            VaultCrypto.decrypting(fileKey, temp.inputStream(), id).use { pump(DigestInputStream(it, verify), null, check) {} }
            if (!verify.digest().contentEquals(hash)) throw StorageException(ErrorKind.VERIFICATION_FAILED)
            if (!temp.renameTo(file(id))) throw StorageException(ErrorKind.IO)
            val item = VaultItem(id, name, size, modified, System.currentTimeMillis(), origin, hash.hex())
            try {
                writeIndex(items + item)
            } catch (e: Exception) {
                file(id).delete()
                throw e
            }
            return item
        } catch (e: GeneralSecurityException) {
            throw StorageException(ErrorKind.VERIFICATION_FAILED, cause = e)
        } finally {
            temp.delete()
        }
    }

    /** Decrypting stream; a modified or truncated file fails while reading instead of returning wrong data. */
    fun open(item: VaultItem): InputStream = VaultCrypto.decrypting(fileKey, file(item.id).inputStream().buffered(BUFFER), item.id)

    fun channel(item: VaultItem): SeekableByteChannel = VaultCrypto.seekable(fileKey, Files.newByteChannel(file(item.id).toPath()), item.id)

    fun export(item: VaultItem, out: OutputStream, check: () -> Unit = {}, onBytes: (Long) -> Unit = {}) {
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            open(item).use { pump(DigestInputStream(it, digest), out, check, onBytes) }
        } catch (e: IOException) {
            if (e is StorageException) throw e
            throw StorageException(if (e.cause is GeneralSecurityException) ErrorKind.CORRUPTED else ErrorKind.IO, cause = e)
        }
        if (item.sha256.isNotEmpty() && digest.digest().hex() != item.sha256) throw StorageException(ErrorKind.VERIFICATION_FAILED)
    }

    fun remove(ids: Set<String>) {
        writeIndex(items.filter { it.id !in ids })
        ids.forEach { file(it).delete() }
    }

    fun rename(id: String, name: String) = writeIndex(items.map { if (it.id == id) it.copy(name = name) else it })

    /** Portable copy of the whole vault, protected by its own password instead of this phone's keys. */
    fun backup(out: OutputStream, password: CharArray, check: () -> Unit = {}, onBytes: (Long) -> Unit = {}) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val header = DataOutputStream(out)
        header.write(MAGIC)
        header.writeInt(VaultCrypto.BACKUP_ITERATIONS)
        header.write(salt)
        header.flush()
        val key = VaultCrypto.derive(password, salt, VaultCrypto.BACKUP_ITERATIONS)
        VaultCrypto.encrypting(key, NonClosing(out), BACKUP).use { sealed ->
            val data = DataOutputStream(sealed)
            val list = json.encodeToString(items).toByteArray()
            data.writeInt(list.size)
            data.write(list)
            for (item in items) open(item).use { pump(it, data, check, onBytes) }
            data.flush()
        }
    }

    /** Adds the items of a backup that are not in the vault yet; returns how many were added. */
    fun restore(input: InputStream, password: CharArray, check: () -> Unit = {}, onBytes: (Long) -> Unit = {}): Int {
        val header = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        val salt = ByteArray(16)
        val iterations: Int
        try {
            header.readFully(magic)
            iterations = header.readInt()
            header.readFully(salt)
        } catch (e: IOException) {
            throw StorageException(ErrorKind.CORRUPTED, cause = e)
        }
        if (!magic.contentEquals(MAGIC) || iterations !in 100_000..5_000_000) throw StorageException(ErrorKind.CORRUPTED)
        val key = VaultCrypto.derive(password, salt, iterations)
        val data = DataInputStream(VaultCrypto.decrypting(key, input, BACKUP).buffered(BUFFER))
        val entries: List<VaultItem> = try {
            val size = data.readInt()
            if (size !in 0..64_000_000) throw StorageException(ErrorKind.CORRUPTED)
            json.decodeFromString(ByteArray(size).also { data.readFully(it) }.decodeToString())
        } catch (e: IOException) {
            // The very first block fails to authenticate when the password is wrong.
            throw if (e is StorageException) e else StorageException(ErrorKind.WRONG_PASSWORD, cause = e)
        }
        val known = items.mapTo(HashSet()) { it.sha256 to it.name }
        var added = 0
        for (entry in entries) {
            val content = Limited(data, entry.size)
            if ((entry.sha256 to entry.name) in known) {
                pump(content, null, check, onBytes)
            } else {
                val item = add(entry.name, entry.modified, entry.origin, entry.size, content, check, onBytes)
                if (entry.sha256.isNotEmpty() && item.sha256 != entry.sha256) {
                    remove(setOf(item.id))
                    throw StorageException(ErrorKind.CORRUPTED)
                }
                added++
            }
        }
        return added
    }

    private fun pump(input: InputStream, out: OutputStream?, check: () -> Unit, onBytes: (Long) -> Unit): Long {
        val buffer = ByteArray(BUFFER)
        var total = 0L
        while (true) {
            check()
            val n = input.read(buffer)
            if (n < 0) return total
            out?.write(buffer, 0, n)
            total += n
            onBytes(n.toLong())
        }
    }

    /** Tink closes the stream it writes to, but the file still has to be synced afterwards. */
    private class NonClosing(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = out.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun flush() = out.flush()
        override fun close() = out.flush()
    }

    private class Limited(private val input: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = if (left <= 0) -1 else input.read().also { if (it < 0) throw StorageException(ErrorKind.CORRUPTED) else left-- }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = input.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw StorageException(ErrorKind.CORRUPTED)
            left -= n
            return n
        }
    }

    companion object {
        private const val DATA = ".pdv"
        private const val TEMP = ".tmp"
        private const val BUFFER = 256 * 1024
        private const val BACKUP = "phonedrawer-backup"
        private val INDEX = "phonedrawer-index".toByteArray()
        private val MAGIC = "PDVAULT1".toByteArray()

        /** Replaces a small file so that either the old or the new version survives a crash. */
        fun writeAtomically(target: File, bytes: ByteArray) {
            val temp = File(target.path + ".new")
            FileOutputStream(temp).use {
                it.write(bytes)
                it.fd.sync()
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
