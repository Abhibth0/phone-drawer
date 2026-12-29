package com.abhishek.phonedrawer.core.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.abhishek.phonedrawer.R
import javax.crypto.Cipher

object Biometrics {
    /** Vault unlocking needs a strong sensor, because it releases a hardware key. */
    fun canUnlockVault(context: Context) = BiometricManager.from(context).canAuthenticate(Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    fun canLockApp(context: Context) =
        BiometricManager.from(context).canAuthenticate(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    fun unlockVault(activity: FragmentActivity, title: String, cipher: Cipher, onSuccess: (Cipher) -> Unit, onError: () -> Unit) {
        val info = BiometricPrompt.PromptInfo.Builder().setTitle(title).setNegativeButtonText(activity.getString(R.string.action_cancel))
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG).build()
        prompt(activity, { result -> result.cryptoObject?.cipher?.let(onSuccess) ?: onError() }, onError).authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    /** Fingerprint, face or the phone's own PIN. */
    fun unlockApp(activity: FragmentActivity, onSuccess: () -> Unit, onError: () -> Unit) {
        val info = BiometricPrompt.PromptInfo.Builder().setTitle(activity.getString(R.string.app_lock_title))
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL).build()
        prompt(activity, { onSuccess() }, onError).authenticate(info)
    }

    private fun prompt(activity: FragmentActivity, onSuccess: (BiometricPrompt.AuthenticationResult) -> Unit, onError: () -> Unit) =
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess(result)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onError()
        })
}
