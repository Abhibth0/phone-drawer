package com.abhishek.phonedrawer.core.filesystem

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class VolumeType { INTERNAL, SD_CARD, USB, GRANTED_FOLDER }

data class StorageVolumeInfo(
    val id: String,
    val name: String,
    val type: VolumeType,
    val root: StorageRef,
    val totalBytes: Long?,
    val freeBytes: Long?,
    val connected: Boolean = true,
    val readOnly: Boolean = false,
) {
    val usedBytes: Long? get() = if (totalBytes != null && freeBytes != null) totalBytes - freeBytes else null
    val usedFraction: Float
        get() = if (totalBytes == null || totalBytes <= 0) 0f else (usedBytes ?: 0).toFloat() / totalBytes
}

/** Internal storage, SD cards, USB drives and folders granted through the system picker. */
@Singleton
class VolumeRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: AppDispatchers,
    @AppScope scope: CoroutineScope,
) {
    private val storageManager = context.getSystemService(StorageManager::class.java)
    private val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val volumes = merge(refreshes, mountEvents())
        .debounce(150)
        .onStart { emit(Unit) }
        .map { load() }
        .flowOn(dispatchers.io)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun refresh() {
        refreshes.tryEmit(Unit)
    }

    private fun mountEvents(): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                trySend(Unit)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        awaitClose { context.unregisterReceiver(receiver) }
    }

    fun load(): List<StorageVolumeInfo> = mountedVolumes() + grantedFolders()

    private fun mountedVolumes(): List<StorageVolumeInfo> = storageManager.storageVolumes.mapNotNull { volume ->
        val dir = volume.dir() ?: return@mapNotNull null
        val mounted = volume.state == Environment.MEDIA_MOUNTED ||
            volume.state == Environment.MEDIA_MOUNTED_READ_ONLY
        val stat = if (mounted) runCatching { StatFs(dir.path) }.getOrNull() else null
        val type = when {
            volume.isPrimary -> VolumeType.INTERNAL
            isUsb(volume) -> VolumeType.USB
            else -> VolumeType.SD_CARD
        }
        StorageVolumeInfo(
            id = volume.uuid ?: "primary",
            name = if (volume.isPrimary) {
                context.getString(R.string.volume_internal)
            } else {
                volume.getDescription(context) ?: dir.name
            },
            type = type,
            root = StorageRef.Local(dir.path),
            totalBytes = stat?.totalBytes,
            freeBytes = stat?.availableBytes,
            connected = mounted,
            readOnly = volume.state == Environment.MEDIA_MOUNTED_READ_ONLY,
        )
    }

    private fun StorageVolume.dir(): File? = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> directory
        isPrimary -> Environment.getExternalStorageDirectory()
        else -> uuid?.let { File("/storage/$it") }?.takeIf { it.exists() }
    }

    /** There is no public "is USB" flag; the platform puts it in the volume description. */
    private fun isUsb(volume: StorageVolume) =
        volume.isRemovable && volume.getDescription(context).orEmpty().contains("usb", ignoreCase = true)

    private fun grantedFolders(): List<StorageVolumeInfo> =
        context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.mapNotNull { permission ->
            val tree = permission.uri
            if (!DocumentsContract.isTreeUri(tree)) return@mapNotNull null
            val document = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val ref = StorageRef.Document(document.toString())
            val provider = DocumentStorageProvider(context)
            val node = runCatching { provider.stat(ref) }.getOrNull()
            StorageVolumeInfo(
                id = tree.toString(),
                name = node?.name ?: DocumentsContract.getTreeDocumentId(tree).substringAfterLast(':').ifEmpty { "?" },
                type = VolumeType.GRANTED_FOLDER,
                root = ref,
                totalBytes = null,
                freeBytes = provider.freeSpace(ref),
                connected = node != null,
                readOnly = !permission.isWritePermission,
            )
        }

    fun addGrantedFolder(tree: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(tree, flags) }
            .recoverCatching {
                context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        refresh()
    }

    fun removeGrantedFolder(id: String) {
        val permission = context.contentResolver.persistedUriPermissions.firstOrNull { it.uri.toString() == id } ?: return
        var flags = 0
        if (permission.isReadPermission) flags = flags or Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (permission.isWritePermission) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.releasePersistableUriPermission(permission.uri, flags)
        refresh()
    }

    /** Root directory of the volume that contains [path], or null when it is on none. */
    fun rootOf(path: String): String? = volumeRoots().filter { path == it || path.startsWith("$it/") }.maxByOrNull { it.length }

    /** "Internal storage/Download/Projects" instead of the raw mount path. */
    fun displayPath(ref: StorageRef): String = when (ref) {
        is StorageRef.Local -> {
            val root = rootOf(ref.path)
            if (root == null) ref.path else volumeName(root) + ref.path.removePrefix(root)
        }
        is StorageRef.Document -> Uri.decode(ref.uri).substringAfter("/document/", "").substringAfter(':').ifEmpty { "/" }
        is StorageRef.Media -> context.getString(R.string.volume_media_library)
    }

    private fun volumeName(root: String): String {
        val volume = storageManager.storageVolumes.firstOrNull { it.dir()?.path == root }
        return when {
            volume == null -> root.substringAfterLast('/')
            volume.isPrimary -> context.getString(R.string.volume_internal)
            else -> volume.getDescription(context) ?: root.substringAfterLast('/')
        }
    }

    fun volumeRoots(): List<String> = storageManager.storageVolumes
        .filter { it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY }
        .mapNotNull { it.dir()?.path }
}
