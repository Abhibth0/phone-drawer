package com.abhishek.phonedrawer.features.vault

import android.content.Context
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.Diagnostics
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.security.Biometrics
import com.abhishek.phonedrawer.core.transfer.TransferType
import com.abhishek.phonedrawer.data.transfer.TransferManager
import com.abhishek.phonedrawer.data.vault.VaultItem
import com.abhishek.phonedrawer.data.vault.VaultRepository
import com.abhishek.phonedrawer.features.common.HandoffStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class VaultViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val vault: VaultRepository,
    private val transfers: TransferManager,
    private val settings: SettingsRepository,
    private val handoff: HandoffStore,
) : ViewModel() {
    val state = vault.state
    val progress = vault.progress

    /** Files sent here with "Move to Vault", waiting for the vault to be open. */
    private val _pending = MutableStateFlow(handoff.selection)
    val pending = _pending.asStateFlow()

    /** Shown once after creation or renewal. */
    private val _recoveryCode = MutableStateFlow<String?>(null)
    val recoveryCode = _recoveryCode.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    /** Verified imports whose originals can now be removed. */
    private val _imported = MutableStateFlow<List<FileNode>>(emptyList())
    val imported = _imported.asStateFlow()

    /** Preview currently open; decrypted on demand, never written to storage. */
    private val _viewing = MutableStateFlow<VaultItem?>(null)
    val viewing = _viewing.asStateFlow()
    private var work: Job? = null

    init {
        handoff.selection = emptyList()
    }

    private fun run(block: suspend () -> Unit) {
        work = viewModelScope.launch {
            _busy.value = true
            _error.value = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diagnostics.record("vault", e)
                val wait = vault.waitMillis()
                _error.value = if (e.toErrorKind() == ErrorKind.PERMISSION_DENIED && wait > 0 || e.toErrorKind() == ErrorKind.WRONG_PASSWORD && wait > 0) {
                    context.resources.getQuantityString(R.plurals.vault_wait, (wait / 1000 + 1).toInt(), (wait / 1000 + 1).toInt())
                } else {
                    ErrorText.of(context, e.toErrorKind(), (e as? StorageException)?.amount ?: 0)
                }
            } finally {
                _busy.value = false
            }
        }
    }

    fun cancelWork() {
        work?.cancel()
    }

    fun create(secret: String, kind: String) = run { _recoveryCode.value = vault.create(secret, kind) }
    fun unlock(secret: String) = run { vault.unlock(secret) }
    fun recover(code: String, secret: String, kind: String) = run { vault.recover(code, secret, kind) }
    fun changeSecret(secret: String, kind: String) = run { vault.changeSecret(secret, kind); _message.value = context.getString(R.string.vault_secret_changed) }
    fun renewCode() = run { _recoveryCode.value = vault.renewRecoveryCode() }
    fun codeSaved() { _recoveryCode.value = null }
    fun messageShown() { _message.value = null }
    fun lock() = vault.lock()
    fun clearError() { _error.value = null }

    fun unlockWithBiometric(activity: FragmentActivity) {
        val cipher = vault.biometricUnlockCipher()
        if (cipher == null) {
            run {
                vault.disableBiometric()
                throw StorageException(ErrorKind.UNSUPPORTED)
            }
            return
        }
        Biometrics.unlockVault(activity, context.getString(R.string.vault_unlock_title), cipher, onSuccess = { run { vault.unlockWithBiometric(it) } }, onError = { })
    }

    fun setBiometric(activity: FragmentActivity, on: Boolean) {
        if (!on) {
            run { vault.disableBiometric() }
            return
        }
        val cipher = runCatching { vault.biometricEnrolCipher() }.getOrNull() ?: return
        Biometrics.unlockVault(activity, context.getString(R.string.vault_biometric_enable), cipher, onSuccess = { run { vault.enableBiometric(it) } }, onError = { })
    }

    fun import(nodes: List<FileNode>) {
        _pending.value = emptyList()
        run { _imported.value = vault.import(nodes) }
    }

    fun dismissPending() { _pending.value = emptyList() }

    /** Originals are deleted for good: leaving a readable copy in the Recycle Bin would defeat the purpose. */
    fun removeOriginals(remove: Boolean) {
        val files = _imported.value
        _imported.value = emptyList()
        if (remove && files.isNotEmpty()) run { transfers.enqueue(TransferType.DELETE, files.filter { it.canWrite }, null) }
    }

    fun export(items: List<VaultItem>, folder: StorageRef, removeAfter: Boolean) = run {
        vault.export(items, folder, removeAfter)
        _message.value = context.resources.getQuantityString(R.plurals.vault_exported, items.size, items.size)
    }

    fun delete(items: List<VaultItem>) = run { vault.delete(items) }
    fun rename(item: VaultItem, name: String) = run { vault.rename(item, name.trim()) }
    fun view(item: VaultItem?) { _viewing.value = item; vault.touch() }

    fun backup(folder: StorageRef, password: String) = run { _message.value = context.getString(R.string.vault_backup_done, vault.backup(folder, password)) }
    fun restore(file: StorageRef, password: String) = run {
        val added = vault.restore(file, password)
        _message.value = context.resources.getQuantityString(R.plurals.vault_restored, added, added)
    }

    fun destroy() = run { vault.destroy() }
    fun setLockOnLeave(on: Boolean) { viewModelScope.launch { settings.update { it.copy(vaultLockOnLeave = on) } } }
    fun setTimeout(minutes: Int) { viewModelScope.launch { settings.update { it.copy(vaultTimeout = minutes) }; vault.touch() } }
}
