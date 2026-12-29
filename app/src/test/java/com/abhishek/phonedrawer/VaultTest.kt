package com.abhishek.phonedrawer

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.security.DeviceKey
import com.abhishek.phonedrawer.core.security.VaultCrypto
import com.abhishek.phonedrawer.data.vault.VaultStore
import com.google.common.truth.Truth.assertThat
import com.google.crypto.tink.subtle.AesGcmJce
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.random.Random

class VaultTest {
    /** Stands in for Android Keystore. */
    private class SoftwareKey : DeviceKey {
        private val aead = AesGcmJce(ByteArray(32) { 7 })
        override fun wrap(data: ByteArray): ByteArray = aead.encrypt(data, null)
        override fun unwrap(data: ByteArray): ByteArray = aead.decrypt(data, null)
    }

    private val crypto = VaultCrypto(SoftwareKey(), iterations = 1_000)
    private lateinit var root: File

    @Before fun setUp() { root = tempDir() }
    @After fun tearDown() { root.deleteRecursively() }

    private fun kind(block: () -> Unit) = assertThrows(StorageException::class.java) { block() }.kind
    private fun vault(master: ByteArray = ByteArray(32) { 1 }, name: String = "vault") = VaultStore(File(root, name), master)
    private fun VaultStore.put(name: String, bytes: ByteArray) = add(name, 5, "/storage/emulated/0/DCIM", bytes.size.toLong(), ByteArrayInputStream(bytes))

    @Test fun `opens with the secret or the recovery code and nothing else`() {
        val created = crypto.create("482913".toCharArray(), "pin")
        assertThat(crypto.unlock(created.header, "482913".toCharArray())).isEqualTo(created.masterKey)
        assertThat(kind { crypto.unlock(created.header, "482914".toCharArray()) }).isEqualTo(ErrorKind.WRONG_PASSWORD)
        assertThat(created.recoveryCode).matches("([A-HJ-NP-Z2-9]{4}-){5}[A-HJ-NP-Z2-9]{4}")
        assertThat(crypto.recover(created.header, created.recoveryCode.lowercase().replace("-", " "))).isEqualTo(created.masterKey)
        assertThat(kind { crypto.recover(created.header, "AAAA-AAAA-AAAA-AAAA-AAAA-AAAA") }).isEqualTo(ErrorKind.WRONG_PASSWORD)
    }

    @Test fun `header contains neither secret nor key`() {
        val created = crypto.create("sunflower-42".toCharArray(), "password")
        val text = kotlinx.serialization.json.Json.encodeToString(created.header)
        assertThat(text).doesNotContain("sunflower")
        assertThat(text).doesNotContain(created.recoveryCode)
        assertThat(text).doesNotContain(created.masterKey.joinToString("") { "%02x".format(it) })
    }

    @Test fun `changing the secret and code keeps the contents readable`() {
        val created = crypto.create("111222".toCharArray(), "pin")
        val changed = crypto.changeSecret(created.header, created.masterKey, "new password".toCharArray(), "password")
        assertThat(crypto.unlock(changed, "new password".toCharArray())).isEqualTo(created.masterKey)
        assertThat(kind { crypto.unlock(changed, "111222".toCharArray()) }).isEqualTo(ErrorKind.WRONG_PASSWORD)
        val (renewed, code) = crypto.renewRecovery(changed, created.masterKey)
        assertThat(crypto.recover(renewed, code)).isEqualTo(created.masterKey)
        assertThat(kind { crypto.recover(renewed, created.recoveryCode) }).isEqualTo(ErrorKind.WRONG_PASSWORD)
    }

    @Test fun `files survive reopening and are unreadable on disk`() {
        val secret = "my very private text ".repeat(100_000).toByteArray()
        vault().put("diary.txt", secret)
        val reopened = vault()
        val item = reopened.items().single()
        assertThat(item.name).isEqualTo("diary.txt")
        assertThat(reopened.open(item).use { it.readBytes() }).isEqualTo(secret)
        for (file in File(root, "vault").listFiles()!!) {
            val raw = file.readBytes().toString(Charsets.ISO_8859_1)
            assertThat(raw).doesNotContain("private text")
            assertThat(raw).doesNotContain("diary")
            assertThat(file.name).doesNotContain("diary")
        }
    }

    @Test fun `wrong key cannot read the index`() {
        vault().put("a", ByteArray(10))
        assertThat(kind { vault(ByteArray(32) { 2 }) }).isEqualTo(ErrorKind.CORRUPTED)
    }

    @Test fun `manipulated files are detected`() {
        val store = vault()
        val a = store.put("a.bin", Random(1).nextBytes(3_000_000))
        val b = store.put("b.bin", Random(2).nextBytes(3_000_000))
        val fileA = File(root, "vault/${a.id}.pdv")
        val fileB = File(root, "vault/${b.id}.pdv")
        val original = fileA.readBytes()
        fileA.writeBytes(original.copyOf().also { it[2_000_000] = (it[2_000_000] + 1).toByte() })
        assertThat(kind { store.export(a, ByteArrayOutputStream()) }).isAnyOf(ErrorKind.IO, ErrorKind.CORRUPTED, ErrorKind.VERIFICATION_FAILED)
        fileA.writeBytes(original.copyOf(original.size - 500_000))
        assertThrows(IOException::class.java) { store.open(a).use { it.readBytes() } }
        // Swapping two encrypted files is noticed because each is bound to its id.
        fileA.writeBytes(fileB.readBytes())
        assertThrows(IOException::class.java) { store.open(a).use { it.readBytes() } }
    }

    @Test fun `failed import leaves nothing behind`() {
        val store = vault()
        val broken = object : InputStream() {
            private var n = 0
            override fun read(): Int = if (n++ < 2_000_000) 1 else throw IOException("EIO")
        }
        assertThrows(IOException::class.java) { store.add("x", 0, null, 3_000_000, broken) }
        assertThat(kind { store.add("short", 0, null, 100, ByteArrayInputStream(ByteArray(50))) }).isEqualTo(ErrorKind.SOURCE_CHANGED)
        assertThat(store.items()).isEmpty()
        assertThat(File(root, "vault").names()).isEmpty()
    }

    @Test fun `interrupted import is cleaned up at the next start`() {
        vault().put("ok", ByteArray(5))
        File(root, "vault/deadbeef.tmp").writeText("partial")
        File(root, "vault/orphan.pdv").writeText("not in index")
        assertThat(vault().items()).hasSize(1)
        assertThat(File(root, "vault").names()).hasSize(2)
    }

    @Test fun `random access for encrypted playback`() {
        val data = Random(3).nextBytes(5_000_000)
        val store = vault()
        val item = store.put("clip.mp4", data)
        store.channel(item).use { channel ->
            assertThat(channel.size()).isEqualTo(data.size.toLong())
            for (at in listOf(4_999_000L, 10L, 2_500_000L)) {
                channel.position(at)
                val buffer = ByteBuffer.allocate(900)
                while (buffer.hasRemaining()) channel.read(buffer)
                assertThat(buffer.array()).isEqualTo(data.copyOfRange(at.toInt(), at.toInt() + 900))
            }
        }
    }

    @Test fun `backup restores into another vault with its own password`() {
        val source = vault()
        val bytes = Random(4).nextBytes(1_500_000)
        source.put("photo.jpg", bytes)
        source.put("empty.txt", ByteArray(0))
        val file = ByteArrayOutputStream().also { source.backup(it, "correct horse battery".toCharArray()) }.toByteArray()
        assertThat(file.toString(Charsets.ISO_8859_1)).doesNotContain("photo.jpg")

        val target = vault(ByteArray(32) { 9 }, "other")
        assertThat(kind { target.restore(ByteArrayInputStream(file), "wrong".toCharArray()) }).isEqualTo(ErrorKind.WRONG_PASSWORD)
        assertThat(target.restore(ByteArrayInputStream(file), "correct horse battery".toCharArray())).isEqualTo(2)
        assertThat(target.open(target.items().first { it.name == "photo.jpg" }).use { it.readBytes() }).isEqualTo(bytes)
        // Restoring twice does not create duplicates.
        assertThat(target.restore(ByteArrayInputStream(file), "correct horse battery".toCharArray())).isEqualTo(0)
        assertThat(kind { target.restore(ByteArrayInputStream("not a backup, just text".repeat(9).toByteArray()), "x".toCharArray()) }).isEqualTo(ErrorKind.CORRUPTED)
    }

    @Test fun `repeated wrong attempts have to wait`() {
        assertThat((1..4).map(VaultCrypto::lockoutMillis)).containsExactly(0L, 0L, 0L, 0L)
        assertThat(VaultCrypto.lockoutMillis(5)).isEqualTo(30_000)
        assertThat(VaultCrypto.lockoutMillis(6)).isEqualTo(60_000)
        assertThat(VaultCrypto.lockoutMillis(500)).isEqualTo(3_600_000)
    }
}
