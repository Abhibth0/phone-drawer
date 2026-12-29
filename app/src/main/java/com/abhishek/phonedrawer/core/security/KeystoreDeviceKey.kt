package com.abhishek.phonedrawer.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Non-exportable AES keys in Android Keystore. */
class KeystoreDeviceKey : DeviceKey {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(alias: String, biometric: Boolean): SecretKey = (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256)
        // New fingerprints or faces make the key unusable, so nobody can enrol their way in.
        if (biometric) spec.setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true)
        init(spec.build())
        generateKey()
    }

    override fun wrap(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key(DEVICE, false)) }
        return cipher.iv + cipher.doFinal(data)
    }

    override fun unwrap(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key(DEVICE, false), GCMParameterSpec(128, data, 0, IV)) }
        return cipher.doFinal(data, IV, data.size - IV)
    }

    /** Ciphers that only work after the biometric prompt has approved them. */
    fun biometricEncrypt(): Cipher {
        store.deleteEntry(BIOMETRIC)
        return Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key(BIOMETRIC, true)) }
    }

    /** Null when the key was invalidated, for example by a newly enrolled fingerprint. */
    fun biometricDecrypt(iv: ByteArray): Cipher? = runCatching {
        Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key(BIOMETRIC, true), GCMParameterSpec(128, iv)) }
    }.getOrNull()

    fun removeAll() {
        runCatching { store.deleteEntry(DEVICE) }
        runCatching { store.deleteEntry(BIOMETRIC) }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val DEVICE = "phonedrawer.vault.device"
        const val BIOMETRIC = "phonedrawer.vault.biometric"
        const val IV = 12
    }
}
