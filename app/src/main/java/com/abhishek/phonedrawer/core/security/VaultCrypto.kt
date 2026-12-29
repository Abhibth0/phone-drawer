package com.abhishek.phonedrawer.core.security

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import kotlinx.serialization.Serializable
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Extra layer that ties a wrapped key to this phone's secure hardware. */
interface DeviceKey {
    fun wrap(data: ByteArray): ByteArray
    fun unwrap(data: ByteArray): ByteArray
}

@Serializable
class WrappedKey(val salt: String, val iterations: Int, val data: String)

/** Everything needed to open the vault, except the secret itself. Safe to store in plain form. */
@Serializable
data class VaultHeader(
    val version: Int = 1,
    /** "pin" or "password"; only decides which keyboard is shown. */
    val kind: String,
    val secret: WrappedKey,
    val recovery: WrappedKey,
    val biometricIv: String? = null,
    val biometricKey: String? = null,
)

/**
 * Key handling for the vault, built only from established primitives: AES-256-GCM and its streaming
 * form from Google Tink, HKDF and PBKDF2-HMAC-SHA256.
 *
 * A random master key encrypts everything. It is stored twice: wrapped by the PIN or password
 * (and additionally by [DeviceKey]), and wrapped by the recovery code.
 */
class VaultCrypto(private val device: DeviceKey, private val iterations: Int = 210_000) {
    private val random = SecureRandom()

    class Created(val header: VaultHeader, val masterKey: ByteArray, val recoveryCode: String)

    fun create(secret: CharArray, kind: String): Created {
        val master = ByteArray(32).also(random::nextBytes)
        val code = newRecoveryCode()
        return Created(VaultHeader(kind = kind, secret = wrapSecret(master, secret), recovery = wrapRecovery(master, code)), master, code)
    }

    fun unlock(header: VaultHeader, secret: CharArray): ByteArray = opening {
        val key = derive(secret, header.secret.salt.unhex(), header.secret.iterations)
        AesGcmJce(key).decrypt(device.unwrap(header.secret.data.unhex()), SECRET)
    }

    /** Does not involve the device key, so it still works when Android discarded that key. */
    fun recover(header: VaultHeader, code: String): ByteArray = opening {
        AesGcmJce(recoveryKey(code, header.recovery.salt.unhex())).decrypt(header.recovery.data.unhex(), RECOVERY)
    }

    fun changeSecret(header: VaultHeader, master: ByteArray, secret: CharArray, kind: String) = header.copy(kind = kind, secret = wrapSecret(master, secret))

    fun renewRecovery(header: VaultHeader, master: ByteArray): Pair<VaultHeader, String> {
        val code = newRecoveryCode()
        return header.copy(recovery = wrapRecovery(master, code)) to code
    }

    private fun wrapSecret(master: ByteArray, secret: CharArray): WrappedKey {
        val salt = ByteArray(16).also(random::nextBytes)
        val inner = AesGcmJce(derive(secret, salt, iterations)).encrypt(master, SECRET)
        return WrappedKey(salt.hex(), iterations, device.wrap(inner).hex())
    }

    private fun wrapRecovery(master: ByteArray, code: String): WrappedKey {
        val salt = ByteArray(16).also(random::nextBytes)
        return WrappedKey(salt.hex(), 0, AesGcmJce(recoveryKey(code, salt)).encrypt(master, RECOVERY).hex())
    }

    /** The code carries 120 random bits, so a fast derivation is sufficient. */
    private fun recoveryKey(code: String, salt: ByteArray) =
        Hkdf.computeHkdf("HMACSHA256", normalize(code).toByteArray(), salt, "phonedrawer-recovery".toByteArray(), 32)

    private fun newRecoveryCode(): String = (1..24).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("").chunked(4).joinToString("-")

    companion object {
        private val SECRET = "phonedrawer-secret".toByteArray()
        private val RECOVERY = "phonedrawer-recovery".toByteArray()

        /** 32 symbols without the look-alikes 0/O and 1/I. */
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private const val SEGMENT = 1024 * 1024
        const val BACKUP_ITERATIONS = 600_000

        fun normalize(code: String) = code.uppercase().filter { it.isLetterOrDigit() }

        fun derive(secret: CharArray, salt: ByteArray, iterations: Int): ByteArray {
            val spec = PBEKeySpec(secret, salt, iterations, 256)
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }

        /** Separate keys per purpose, so index and file contents never share one. */
        fun subkey(master: ByteArray, purpose: String): ByteArray = Hkdf.computeHkdf("HMACSHA256", master, null, "phonedrawer-$purpose".toByteArray(), 32)

        fun sealer(key: ByteArray) = AesGcmJce(key)

        private fun streaming(key: ByteArray) = AesGcmHkdfStreaming(key, "HmacSha256", 32, SEGMENT, 0)

        /** [context] binds the data to its id, so encrypted files cannot be swapped unnoticed. */
        fun encrypting(key: ByteArray, out: OutputStream, context: String): OutputStream = streaming(key).newEncryptingStream(out, context.toByteArray())
        fun decrypting(key: ByteArray, input: InputStream, context: String): InputStream = streaming(key).newDecryptingStream(input, context.toByteArray())
        fun seekable(key: ByteArray, channel: SeekableByteChannel, context: String): SeekableByteChannel = streaming(key).newSeekableDecryptingChannel(channel, context.toByteArray())

        private inline fun <T> opening(block: () -> T): T = try {
            block()
        } catch (e: GeneralSecurityException) {
            throw StorageException(ErrorKind.WRONG_PASSWORD, cause = e)
        }

        fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
        fun String.unhex() = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }

        /** Waiting time after repeated wrong attempts: none for the first four, then doubling to an hour. */
        fun lockoutMillis(failures: Int): Long = if (failures < 5) 0 else minOf(30_000L shl (failures - 5).coerceAtMost(7), 3_600_000L)
    }
}
