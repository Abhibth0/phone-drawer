package com.abhishek.phonedrawer.data.vault

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.AppScope
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.security.KeystoreDeviceKey
import com.abhishek.phonedrawer.core.security.VaultCrypto
import com.abhishek.phonedrawer.core.security.VaultCrypto.Companion.hex
import com.abhishek.phonedrawer.core.security.VaultCrypto.Companion.unhex
import com.abhishek.phonedrawer.core.security.VaultHeader
import com.abhishek.phonedrawer.core.transfer.FileChange
import com.abhishek.phonedrawer.data.files.FileEvents
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import javax.crypto.Cipher
import javax.inject.Inject
import javax.inject.Singleton

sealed interface VaultState {
    data object Loading : VaultState
    data object NotCreated : VaultState
    data class Locked(val kind: String, val biometric: Boolean) : VaultState
    data class Open(val items: List<VaultItem>) : VaultState
}

data class VaultProgress(val name: String, val done: Long, val total: Long)

/** Lifecycle of the vault: creation, unlocking, automatic locking and every access to its contents. */
@Singleton
class VaultRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val gateway: StorageGateway,
    private val events: FileEvents,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
    @AppScope private val scope: CoroutineScope,
) {
    private val dir = File(context.noBackupFilesDir, "vault")
    private val headerFile = File(dir, "header.json")
    private val device by lazy { KeystoreDeviceKey() }
    private val crypto by lazy { VaultCrypto(device) }
    private val attempts: SharedPreferences = context.getSharedPreferences("vault_attempts", Context.MODE_PRIVATE)
    private val lock = Mutex()

    private var master: ByteArray? = null
    private var store: VaultStore? = null
    private var idle: Job? = null

    private val _state = MutableStateFlow<VaultState>(VaultState.Loading)
    val state = _state.asStateFlow()
    private val _progress = MutableStateFlow<VaultProgress?>(null)
    val progress = _progress.asStateFlow()

    init {
        scope.launch(dispatchers.io) { _state.value = closedState() }
        scope.launch(dispatchers.main) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onStop(owner: LifecycleOwner) {
                    if (settings.settings.value.vaultLockOnLeave) lock()
                }
            })
        }
    }

    private fun header(): VaultHeader? = if (headerFile.exists()) SettingsRepository.json.decodeFromString<VaultHeader>(headerFile.readText()) else null
    private fun save(header: VaultHeader) {
        dir.mkdirs()
        VaultStore.writeAtomically(headerFile, SettingsRepository.json.encodeToString(header).toByteArray())
    }

    private fun closedState(): VaultState = runCatching { header() }.getOrNull()?.let { VaultState.Locked(it.kind, it.biometricKey != null) } ?: VaultState.NotCreated

    /** Returns the recovery code, which is shown once and never stored. */
    suspend fun create(secret: String, kind: String): String = withContext(dispatchers.io) {
        lock.withLock {
            if (headerFile.exists()) throw StorageException(ErrorKind.ALREADY_EXISTS)
            val created = crypto.create(secret.toCharArray(), kind)
            save(created.header)
            open(created.masterKey)
            created.recoveryCode
        }
    }

    private fun open(key: ByteArray) {
        master = key
        val opened = VaultStore(File(dir, "data"), key)
        store = opened
        attempts.edit { clear() }
        _state.value = VaultState.Open(opened.items())
        touch()
    }

    /** Milliseconds until another attempt is allowed. */
    fun waitMillis(): Long {
        val until = attempts.getLong("until", 0)
        // A clock that was turned back must not shorten the wait to nothing, nor extend it forever.
        return (until - System.currentTimeMillis()).coerceIn(0, 3_600_000)
    }

    private fun <T> counted(block: () -> T): T {
        if (waitMillis() > 0) throw StorageException(ErrorKind.PERMISSION_DENIED, amount = waitMillis())
        try {
            return block()
        } catch (e: StorageException) {
            if (e.kind == ErrorKind.WRONG_PASSWORD) {
                val failures = attempts.getInt("failures", 0) + 1
                attempts.edit { putInt("failures", failures).putLong("until", System.currentTimeMillis() + VaultCrypto.lockoutMillis(failures)) }
            }
            throw e
        }
    }

    suspend fun unlock(secret: String) = withContext(dispatchers.io) {
        lock.withLock { open(counted { crypto.unlock(header() ?: throw StorageException(ErrorKind.NOT_FOUND), secret.toCharArray()) }) }
    }

    /** Opens with the recovery code and replaces the forgotten PIN or password. */
    suspend fun recover(code: String, newSecret: String, kind: String) = withContext(dispatchers.io) {
        lock.withLock {
            val header = header() ?: throw StorageException(ErrorKind.NOT_FOUND)
            val key = counted { crypto.recover(header, code) }
            save(crypto.changeSecret(header, key, newSecret.toCharArray(), kind))
            open(key)
        }
    }

    suspend fun changeSecret(secret: String, kind: String) = withContext(dispatchers.io) {
        lock.withLock { save(crypto.changeSecret(header()!!, master ?: locked(), secret.toCharArray(), kind)) }
    }

    suspend fun renewRecoveryCode(): String = withContext(dispatchers.io) {
        lock.withLock {
            val (next, code) = crypto.renewRecovery(header()!!, master ?: locked())
            save(next)
            code
        }
    }

    // ---- biometrics: the prompt approves a hardware key that holds a second copy of the master key ----

    fun biometricEnabled() = header()?.biometricKey != null
    fun biometricEnrolCipher(): Cipher = device.biometricEncrypt()
    fun biometricUnlockCipher(): Cipher? = header()?.biometricIv?.let { device.biometricDecrypt(it.unhex()) }

    suspend fun enableBiometric(cipher: Cipher) = withContext(dispatchers.io) {
        lock.withLock { save(header()!!.copy(biometricIv = cipher.iv.hex(), biometricKey = cipher.doFinal(master ?: locked()).hex())) }
    }

    suspend fun disableBiometric() = withContext(dispatchers.io) {
        lock.withLock { save(header()!!.copy(biometricIv = null, biometricKey = null)) }
        if (_state.value is VaultState.Locked) _state.value = closedState()
    }

    suspend fun unlockWithBiometric(cipher: Cipher) = withContext(dispatchers.io) {
        lock.withLock { open(cipher.doFinal(header()!!.biometricKey!!.unhex())) }
    }

    fun lock() {
        idle?.cancel()
        master?.fill(0)
        master = null
        store = null
        if (_state.value is VaultState.Open) _state.value = closedState()
    }

    /** Restarts the inactivity timer; called on every interaction with vault screens. */
    fun touch() {
        idle?.cancel()
        if (store == null) return
        idle = scope.launch {
            delay(settings.settings.value.vaultTimeout.coerceIn(1, 60) * 60_000L)
            // A running import or backup keeps the vault open until it has finished.
            while (_progress.value != null) delay(1_000)
            lock()
        }
    }

    private fun locked(): Nothing = throw StorageException(ErrorKind.PASSWORD_REQUIRED)
    fun openStore(): VaultStore = store ?: locked()

    private fun publish() {
        store?.let { _state.value = VaultState.Open(it.items()) }
        touch()
    }

    private suspend fun <T> tracked(name: String, total: Long, block: suspend (check: () -> Unit, onBytes: (Long) -> Unit) -> T): T = withContext(dispatchers.io) {
        val job = currentCoroutineContext()
        var done = 0L
        _progress.value = VaultProgress(name, 0, total)
        try {
            block({ job.ensureActive() }) { n ->
                done += n
                _progress.value = VaultProgress(name, done, total)
            }
        } finally {
            _progress.value = null
        }
    }

    /** Imports and verifies; the originals stay where they are. Returns the files that made it in. */
    suspend fun import(nodes: List<FileNode>): List<FileNode> {
        openStore()
        val imported = ArrayList<FileNode>()
        var error: Exception? = null
        for (node in nodes) {
            try {
                tracked(node.name, node.size) { check, onBytes ->
                    // The store is looked up per file: once the vault has locked, nothing more is added.
                    lock.withLock { gateway.openInput(node.ref).use { openStore().add(node.name, node.lastModified, node.parentPath, node.size.takeIf { node.ref is StorageRef.Local }, it, check, onBytes) } }
                }
                imported += node
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
            } finally {
                publish()
            }
        }
        if (imported.isEmpty() && error != null) throw error
        return imported
    }

    suspend fun export(items: List<VaultItem>, folder: StorageRef, removeAfter: Boolean) {
        val vault = openStore()
        for (item in items) tracked(item.name, item.size) { check, onBytes ->
            gateway.freeSpace(folder)?.let { if (item.size > it) throw StorageException(ErrorKind.STORAGE_FULL, amount = item.size - it) }
            val temp = gateway.createFile(folder, FileNames.nextAvailable(".phonedrawer-export.part") { gateway.child(folder, it) != null })
            try {
                gateway.openOutput(temp).use { vault.export(item, it, check, onBytes); it.sync() }
                gateway.setLastModified(temp, item.modified)
                val name = FileNames.nextAvailable(FileNames.sanitize(item.name)) { gateway.child(folder, it) != null }
                events.publish(FileChange.Created(gateway.rename(temp, name)))
            } catch (e: Throwable) {
                runCatching { gateway.delete(temp) }
                throw e
            }
            if (removeAfter) lock.withLock { openStore().remove(setOf(item.id)) }
        }
        publish()
    }

    suspend fun delete(items: List<VaultItem>) = withContext(dispatchers.io) {
        lock.withLock { openStore().remove(items.mapTo(HashSet()) { it.id }) }
        publish()
    }

    suspend fun rename(item: VaultItem, name: String) = withContext(dispatchers.io) {
        lock.withLock { openStore().rename(item.id, name) }
        publish()
    }

    suspend fun backup(folder: StorageRef, password: String): String {
        val vault = openStore()
        return tracked("", vault.items().sumOf { it.size }) { check, onBytes ->
            val name = FileNames.nextAvailable("PhoneDrawer-Vault-${LocalDate.now()}.pdvault") { gateway.child(folder, it) != null }
            val temp = gateway.createFile(folder, FileNames.nextAvailable(".phonedrawer-backup.part") { gateway.child(folder, it) != null })
            try {
                gateway.openOutput(temp).use { vault.backup(it, password.toCharArray(), check, onBytes); it.sync() }
                events.publish(FileChange.Created(gateway.rename(temp, name)))
                name
            } catch (e: Throwable) {
                runCatching { gateway.delete(temp) }
                throw e
            }
        }
    }

    suspend fun restore(file: StorageRef, password: String): Int {
        val vault = openStore()
        val size = withContext(dispatchers.io) { gateway.requireNode(file).size }
        return try {
            tracked("", size) { check, onBytes -> lock.withLock { gateway.openInput(file).use { vault.restore(it, password.toCharArray(), check, onBytes) } } }
        } finally {
            publish()
        }
    }

    /** Destroys the vault and its keys. There is no way back. */
    suspend fun destroy() = withContext(dispatchers.io) {
        lock()
        lock.withLock {
            dir.deleteRecursively()
            device.removeAll()
            attempts.edit { clear() }
        }
        _state.value = VaultState.NotCreated
    }
}
