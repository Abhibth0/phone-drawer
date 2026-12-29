package com.abhishek.phonedrawer.data.files

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import com.abhishek.phonedrawer.core.common.AppScope
import com.abhishek.phonedrawer.core.database.RelocationDao
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.core.transfer.FileChange
import com.abhishek.phonedrawer.data.search.IndexRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Every change Phone Drawer makes goes through here, so that open folders, the search index,
 * Android's media database and stored metadata all follow it.
 */
@Singleton
class FileEvents @Inject constructor(
    @ApplicationContext private val context: Context,
    private val relocation: RelocationDao,
    private val index: IndexRepository,
    private val gateway: StorageGateway,
    @AppScope private val scope: CoroutineScope,
) {
    private val _changes = MutableSharedFlow<FileChange>(extraBufferCapacity = 512)
    val changes = _changes.asSharedFlow()

    private val followUp = Channel<FileChange>(Channel.UNLIMITED)

    init {
        // Index and media updates may lag behind; the job itself does not wait for them.
        scope.launch {
            for (change in followUp) runCatching { propagate(change) }
        }
    }

    suspend fun publish(change: FileChange) {
        if (change is FileChange.Relocated) {
            // Document URIs carry the path percent-encoded.
            val name = (change.to.localPath ?: Uri.decode(change.to.key)).substringAfterLast('/').substringAfterLast(':')
            relocation.relocate(change.from.key, change.to.key, name)
        }
        _changes.emit(change)
        followUp.trySend(change)
    }

    private suspend fun propagate(change: FileChange) {
        when (change) {
            is FileChange.Created -> added(change.ref)
            is FileChange.Removed -> removed(change.ref)
            is FileChange.Relocated -> {
                removed(change.from)
                added(change.to)
            }
        }
    }

    private suspend fun added(ref: StorageRef) {
        val path = ref.localPath ?: return
        index.addTree(path)
        val node = gateway.stat(ref) ?: return
        if (node.isDirectory) {
            val paths = ArrayList<String>()
            gateway.walk(node) {
                if (!it.isDirectory) it.ref.localPath?.let(paths::add)
                paths.size < 20_000
            }
            paths.chunked(500).forEach { scan(it) }
        } else {
            scan(listOf(path))
        }
    }

    private suspend fun removed(ref: StorageRef) {
        val path = ref.localPath ?: return
        index.removeTree(path)
        scan(listOf(path))
    }

    private fun scan(paths: List<String>) {
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
    }

    companion object {
        /** True when [change] affects the direct contents of [folder]. */
        fun touches(change: FileChange, folder: StorageRef): Boolean = when (change) {
            is FileChange.Created -> parentKey(change.ref) == folder.key
            is FileChange.Removed -> parentKey(change.ref) == folder.key
            is FileChange.Relocated -> parentKey(change.from) == folder.key || parentKey(change.to) == folder.key
        } || folder is StorageRef.Document

        private fun parentKey(ref: StorageRef): String? = ref.localPath?.let { File(it).parent }
    }
}
