package com.abhishek.phonedrawer.features.common

import android.app.Activity
import android.app.WallpaperManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhishek.phonedrawer.MainActivity
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.archive.ArchiveFormat
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.Diagnostics
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.database.ToolsDao
import com.abhishek.phonedrawer.core.database.TransferJobEntity
import com.abhishek.phonedrawer.core.datastore.ExtractDefault
import com.abhishek.phonedrawer.core.datastore.MediaOpener
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.MimeTypes
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.core.media.MetadataReader
import com.abhishek.phonedrawer.core.transfer.ArchiveOptions
import com.abhishek.phonedrawer.core.transfer.ConflictPolicy
import com.abhishek.phonedrawer.core.transfer.JobState
import com.abhishek.phonedrawer.core.transfer.TransferType
import com.abhishek.phonedrawer.data.files.FileOperations
import com.abhishek.phonedrawer.data.files.LibraryRepository
import com.abhishek.phonedrawer.data.media.MediaRepository
import com.abhishek.phonedrawer.data.transfer.TransferManager
import com.abhishek.phonedrawer.data.trash.TrashRepository
import com.abhishek.phonedrawer.domain.documents.OfficeText
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** What the root shows on top of the current screen. */
sealed interface ActionDialog {
    data class Menu(val node: FileNode, val inExplorer: Boolean) : ActionDialog
    data class Rename(val node: FileNode) : ActionDialog
    data class ConfirmTrash(val nodes: List<FileNode>) : ActionDialog
    data class ConfirmDelete(val nodes: List<FileNode>, val notRecoverable: Boolean) : ActionDialog
    data class Properties(val nodes: List<FileNode>) : ActionDialog
    data class FolderLook(val nodes: List<FileNode>) : ActionDialog
    data class Compress(val nodes: List<FileNode>) : ActionDialog
    data class ExtractTarget(val nodes: List<FileNode>) : ActionDialog
    data class ExtractPassword(val nodes: List<FileNode>, val target: StorageRef, val options: ArchiveOptions) : ActionDialog
    data class RetryPassword(val job: TransferJobEntity) : ActionDialog
    data class NewItem(val parent: StorageRef, val folder: Boolean) : ActionDialog
    data class PickFolder(val nodes: List<FileNode>, val purpose: Purpose) : ActionDialog
    data class ClipContents(val nodes: List<FileNode>) : ActionDialog
    data class Tags(val nodes: List<FileNode>) : ActionDialog
}

enum class Purpose { MOVE, COPY, EXTRACT }

sealed interface UiEvent {
    data class Navigate(val route: Route) : UiEvent
    data class ShowInFolder(val folder: StorageRef, val highlight: String?) : UiEvent
    data class OpenFolder(val folder: StorageRef, val newTab: Boolean = false, val otherPane: Boolean = false) : UiEvent
    data class Launch(val intent: Intent) : UiEvent
    data class LaunchSender(val sender: IntentSender) : UiEvent
    data class Message(val text: String, val actionLabel: String? = null, val action: (() -> Unit)? = null) : UiEvent
}

/** The single place that carries out file actions, whichever screen they were started from. */
@HiltViewModel
class FileActionsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val operations: FileOperations,
    private val transfers: TransferManager,
    private val trash: TrashRepository,
    private val library: LibraryRepository,
    private val clipboard: ClipboardStore,
    private val handoff: HandoffStore,
    private val volumes: VolumeRepository,
    private val settings: SettingsRepository,
    private val media: MediaRepository,
    private val tools: ToolsDao,
    private val dispatchers: AppDispatchers,
    val metadata: MetadataReader,
) : ViewModel() {
    private val _dialog = MutableStateFlow<ActionDialog?>(null)
    val dialog = _dialog.asStateFlow()

    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    val clip = clipboard.content
    val conflict = transfers.conflict
    val active = transfers.active
    val favorites = library.favoriteKeys
    val folderStyles = library.folderStyles

    private var pendingMediaDelete: List<FileNode> = emptyList()

    init {
        viewModelScope.launch { transfers.finished.collect(::onJobFinished) }
    }

    fun dismiss() {
        _dialog.value = null
    }

    fun show(dialog: ActionDialog) {
        _dialog.value = dialog
    }

    fun message(text: String) = send(UiEvent.Message(text))
    fun navigate(route: Route) = send(UiEvent.Navigate(route))

    private fun send(event: UiEvent) {
        viewModelScope.launch { _events.send(event) }
    }

    private fun attempt(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diagnostics.record("action", e)
                send(UiEvent.Message(ErrorText.of(context, e)))
            }
        }
    }

    // ---- opening -------------------------------------------------------------------------------

    fun open(node: FileNode, siblings: List<FileNode> = listOf(node)) {
        if (node.isDirectory) {
            send(UiEvent.OpenFolder(node.ref))
            return
        }
        attempt {
            if (operations.stat(node.ref) == null) {
                library.removeOpened(listOf(node.key))
                message(ErrorText.of(context, ErrorKind.NOT_FOUND))
                return@attempt
            }
            library.recordOpened(node)
            handoff.siblings = siblings.filter { it.type == node.type }
            val s = settings.current()
            when (tools.association(node.extension)) {
                "system" -> {
                    openWith(node)
                    return@attempt
                }
                "text" -> {
                    navigate(Route.TextEditor(node.key))
                    return@attempt
                }
            }
            val route: Route? = when (node.type) {
                FileType.IMAGE -> Route.ImageViewer(node.key).takeIf { s.imageOpener == MediaOpener.BUILT_IN }
                FileType.VIDEO -> Route.VideoPlayer(node.key).takeIf { s.videoOpener == MediaOpener.BUILT_IN }
                FileType.AUDIO -> Route.MusicPlayer.takeIf { s.audioOpener == MediaOpener.BUILT_IN }
                FileType.PDF -> Route.PdfViewer(node.key)
                FileType.TEXT, FileType.CODE -> Route.TextEditor(node.key)
                FileType.APK -> Route.ApkViewer(node.key)
                FileType.ARCHIVE -> Route.ArchiveBrowser(node.key).takeIf { ArchiveFormat.of(node.name) != null }
                FileType.DOCUMENT, FileType.SPREADSHEET, FileType.PRESENTATION, FileType.EBOOK ->
                    Route.DocumentViewer(node.key).takeIf { node.extension in OfficeText.supported || node.extension == "csv" || node.extension == "tsv" }
                FileType.OTHER, FileType.FOLDER -> null
            }
            if (route == Route.MusicPlayer) _playRequest.value = node to handoff.siblings
            if (route != null) navigate(route) else openWith(node)
        }
    }

    private val _playRequest = MutableStateFlow<Pair<FileNode, List<FileNode>>?>(null)

    /** Audio the player should start with; consumed by the player's view model. */
    val playRequest = _playRequest.asStateFlow()

    fun consumePlayRequest() {
        _playRequest.value = null
    }

    /** content:// address other apps can read, never a file:// path. */
    fun shareableUri(node: FileNode): Uri = node.ref.localPath?.let {
        FileProvider.getUriForFile(context, "${context.packageName}.files", File(it))
    } ?: Uri.parse(node.key)

    private fun mimeOf(node: FileNode) = node.mimeType ?: MimeTypes.of(node.name)

    fun openWith(node: FileNode) = attempt {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(shareableUri(node), mimeOf(node))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send(UiEvent.Launch(Intent.createChooser(view, context.getString(R.string.action_open_with))))
    }

    /** Hands over to Android's crop-and-set screen, so no wallpaper permission is needed. */
    fun setWallpaper(node: FileNode) = attempt {
        val uri = node.ref.localPath?.let { media.contentUriFor(it) } ?: shareableUri(node)
        val intent = runCatching { WallpaperManager.getInstance(context).getCropAndSetWallpaperIntent(uri) }
            .getOrElse { Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(uri, mimeOf(node)).putExtra("mimeType", mimeOf(node)) }
        send(UiEvent.Launch(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)))
    }

    fun share(nodes: List<FileNode>) {
        val files = nodes.filter { !it.isDirectory }
        if (files.isEmpty()) {
            message(context.getString(R.string.share_no_folders))
            return
        }
        attempt {
            val uris = ArrayList(files.map(::shareableUri))
            val types = files.map(::mimeOf).distinct()
            val type = when {
                types.size == 1 -> types.first()
                types.map { it.substringBefore('/') }.distinct().size == 1 -> types.first().substringBefore('/') + "/*"
                else -> "*/*"
            }
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
            intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            send(UiEvent.Launch(Intent.createChooser(intent, null)))
            if (files.size < nodes.size) message(context.getString(R.string.share_folders_skipped))
        }
    }

    fun showInFolder(node: FileNode) = attempt {
        val parent = node.parentPath?.let { StorageRef.Local(it) } ?: operations.parent(node.ref)
        if (parent == null || operations.stat(parent) == null) {
            message(context.getString(R.string.location_unavailable))
        } else {
            send(UiEvent.ShowInFolder(parent, (node.parentPath?.let { "$it/${node.name}" }) ?: node.key))
        }
    }

    fun openFolder(folder: StorageRef, newTab: Boolean = false, otherPane: Boolean = false) =
        send(UiEvent.OpenFolder(folder, newTab, otherPane))

    // ---- clipboard and transfers -----------------------------------------------------------------

    fun pickUp(nodes: List<FileNode>, cut: Boolean) = attempt {
        if (nodes.isEmpty()) return@attempt
        if (cut && nodes.any { !it.canWrite }) {
            message(ErrorText.of(context, ErrorKind.PERMISSION_DENIED))
            return@attempt
        }
        val first = nodes.first()
        val label = (first.parentPath?.let { StorageRef.Local(it) } ?: operations.parent(first.ref))?.let(volumes::displayPath).orEmpty()
        clipboard.set(ClipContent(nodes, cut, label))
    }

    fun clearClip() = clipboard.clear()

    fun paste(target: StorageRef) {
        val content = clipboard.content.value ?: return
        clipboard.clear()
        transferTo(content.nodes, target, move = content.cut)
    }

    fun transferTo(nodes: List<FileNode>, target: StorageRef, move: Boolean) = attempt {
        transfers.enqueue(if (move) TransferType.MOVE else TransferType.COPY, nodes, target)
    }

    fun duplicate(nodes: List<FileNode>) = attempt {
        nodes.groupBy { operations.parent(it.ref) }.forEach { (parent, group) ->
            if (parent != null) transfers.enqueue(TransferType.COPY, group, parent, ConflictPolicy.KEEP_BOTH)
        }
    }

    private suspend fun onJobFinished(job: TransferJobEntity) {
        val state = JobState.valueOf(job.state)
        val type = TransferType.valueOf(job.type)
        val error = job.error?.let { ErrorKind.valueOf(it) }
        val details = context.getString(R.string.action_details) to { navigate(Route.TransferDetails(job.id)) }
        when {
            error == ErrorKind.PASSWORD_REQUIRED || error == ErrorKind.WRONG_PASSWORD ->
                if (type == TransferType.EXTRACT) _dialog.value = ActionDialog.RetryPassword(job)
            state == JobState.COMPLETED -> when (type) {
                TransferType.TRASH -> send(
                    UiEvent.Message(context.getString(R.string.done_trash, job.sourceLabel), context.getString(R.string.action_undo)) { undoTrash(job) },
                )
                TransferType.DELETE -> message(context.getString(R.string.done_delete, job.sourceLabel))
                TransferType.COPY -> message(context.getString(R.string.done_copy, job.sourceLabel))
                TransferType.MOVE -> message(context.getString(R.string.done_move, job.sourceLabel))
                TransferType.COMPRESS -> message(context.getString(R.string.done_compress))
                TransferType.EXTRACT -> message(context.getString(R.string.done_extract, job.sourceLabel))
            }
            state == JobState.PARTIAL -> send(
                UiEvent.Message(
                    context.resources.getQuantityString(R.plurals.done_partial, job.failedFiles, job.failedFiles), details.first, details.second,
                ),
            )
            state == JobState.FAILED -> send(
                UiEvent.Message(ErrorText.of(context, error ?: ErrorKind.IO, job.errorAmount), details.first, details.second),
            )
            state == JobState.INTERRUPTED -> send(UiEvent.Message(context.getString(R.string.done_interrupted), details.first, details.second))
            else -> Unit
        }
    }

    private fun undoTrash(job: TransferJobEntity) = attempt {
        val sources = SettingsRepository.json.decodeFromString<List<String>>(job.sources).toSet()
        val entries = trash.entries.first().filter { it.deletedAt >= job.createdAt && it.originalPath in sources }
        var restored = 0
        entries.forEach { if (trash.restore(it, null, null) != null) restored++ }
        message(context.resources.getQuantityString(R.plurals.restored, restored, restored))
    }

    // ---- deleting ----------------------------------------------------------------------------------

    /** Chooses the safest way the location allows and asks before anything irreversible. */
    fun delete(nodes: List<FileNode>) = attempt {
        if (nodes.isEmpty()) return@attempt
        if (nodes.any { it.ref is StorageRef.Media }) {
            requestMediaTrash(nodes.filter { it.ref is StorageRef.Media })
            return@attempt
        }
        val s = settings.current()
        when {
            !s.useRecycleBin -> _dialog.value = ActionDialog.ConfirmDelete(nodes, notRecoverable = false)
            nodes.any { !trash.canTrash(it.ref) } -> _dialog.value = ActionDialog.ConfirmDelete(nodes, notRecoverable = true)
            s.confirmDelete -> _dialog.value = ActionDialog.ConfirmTrash(nodes)
            else -> moveToTrash(nodes)
        }
    }

    fun moveToTrash(nodes: List<FileNode>) = attempt { transfers.enqueue(TransferType.TRASH, nodes, null) }
    fun askDeleteForever(nodes: List<FileNode>) = show(ActionDialog.ConfirmDelete(nodes, notRecoverable = false))
    fun deleteForever(nodes: List<FileNode>) = attempt { transfers.enqueue(TransferType.DELETE, nodes, null) }

    /** Without full access Android itself asks the user and moves media to the system trash. */
    private suspend fun requestMediaTrash(nodes: List<FileNode>) {
        val uris = nodes.map { Uri.parse(it.key) }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || uris.any { it.authority != MediaStore.AUTHORITY }) {
            message(context.getString(R.string.needs_full_access))
            return
        }
        pendingMediaDelete = nodes
        send(UiEvent.LaunchSender(MediaStore.createTrashRequest(context.contentResolver, uris, true).intentSender))
    }

    fun restoreFromSystemTrash(uris: List<Uri>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && uris.isNotEmpty()) {
            send(UiEvent.LaunchSender(MediaStore.createTrashRequest(context.contentResolver, uris, false).intentSender))
        }
    }

    fun onSenderResult(resultCode: Int) {
        if (resultCode == Activity.RESULT_OK && pendingMediaDelete.isNotEmpty()) {
            message(context.getString(R.string.done_system_trash))
        }
        pendingMediaDelete = emptyList()
    }

    // ---- names, look, metadata ------------------------------------------------------------------------

    fun rename(node: FileNode, newName: String) = attempt {
        dismiss()
        operations.rename(node, newName.trim())
    }

    fun create(parent: StorageRef, name: String, folder: Boolean) = attempt {
        dismiss()
        val clean = name.trim()
        val ref = if (folder) operations.createFolder(parent, clean).ref else operations.createFile(parent, clean)
        send(UiEvent.ShowInFolder(parent, ref.key))
    }

    fun batchRename(nodes: List<FileNode>) {
        handoff.selection = nodes
        navigate(Route.BatchRename)
    }

    fun toggleFavorite(nodes: List<FileNode>) = attempt {
        val add = nodes.any { it.key !in library.favoriteKeys.value }
        library.setFavorite(nodes, add)
        message(context.getString(if (add) R.string.favorite_added else R.string.favorite_removed))
    }

    fun setPinned(node: FileNode, pinned: Boolean) = attempt { library.setPinned(node, pinned) }

    suspend fun isPinned(node: FileNode) = library.favorites.first().any { it.key == node.key && it.pinned }

    fun setFolderLook(nodes: List<FileNode>, color: Int?, symbol: String?) = attempt {
        library.setFolderStyle(nodes.map { it.ref }, color, symbol)
        if (color != null) settings.update { s -> s.copy(recentColors = (listOf(color) + s.recentColors).distinct().take(8)) }
    }

    fun folderStats(nodes: List<FileNode>) = operations.folderStats(nodes.map { it.ref })
    fun displayPath(ref: StorageRef) = volumes.displayPath(ref)
    suspend fun creationTime(node: FileNode) = withContext(dispatchers.io) { metadata.creationTime(node) }

    fun copyText(text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))
        // Android 13 shows its own confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) message(context.getString(R.string.copied_to_clipboard))
    }

    // ---- archives ------------------------------------------------------------------------------------------

    fun compress(nodes: List<FileNode>, options: ArchiveOptions, password: String?) = attempt {
        dismiss()
        val parent = operations.parent(nodes.first().ref) ?: return@attempt
        transfers.enqueue(TransferType.COMPRESS, nodes, parent, archive = options, password = password?.takeIf { it.isNotEmpty() }?.toCharArray())
    }

    fun extract(nodes: List<FileNode>) = attempt {
        val parent = operations.parent(nodes.first().ref)
        when (settings.current().extractDefault) {
            ExtractDefault.HERE -> if (parent != null) startExtract(nodes, parent, ArchiveOptions())
            ExtractDefault.NEW_FOLDER -> if (parent != null) startExtract(nodes, parent, ArchiveOptions(intoNewFolder = true))
            ExtractDefault.ASK -> _dialog.value = ActionDialog.ExtractTarget(nodes)
        }
    }

    fun extractHere(nodes: List<FileNode>, newFolder: Boolean) = attempt {
        dismiss()
        operations.parent(nodes.first().ref)?.let { startExtract(nodes, it, ArchiveOptions(intoNewFolder = newFolder)) }
    }

    fun startExtract(nodes: List<FileNode>, target: StorageRef, options: ArchiveOptions, password: String? = null) = attempt {
        transfers.enqueue(TransferType.EXTRACT, nodes, target, archive = options, password = password?.takeIf { it.isNotEmpty() }?.toCharArray())
    }

    fun retryWithPassword(job: TransferJobEntity, password: String) {
        dismiss()
        transfers.setPassword(job.id, password.toCharArray())
        transfers.retry(job.id)
    }

    fun moveToVault(nodes: List<FileNode>) {
        handoff.selection = nodes.filter { !it.isDirectory }
        if (handoff.selection.isEmpty()) message(context.getString(R.string.vault_files_only)) else navigate(Route.Vault)
    }

    fun addShortcut(node: FileNode) = attempt {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context) || node.ref !is StorageRef.Local) {
            message(ErrorText.of(context, ErrorKind.UNSUPPORTED))
            return@attempt
        }
        val color = library.folderStyles.value[node.key]?.color ?: settings.current().folderColor
        val shortcut = ShortcutInfoCompat.Builder(context, "open:${node.key.hashCode()}")
            .setShortLabel(node.name)
            .setIcon(if (node.isDirectory) ShortcutIcons.folder(color) else IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_PATH).putExtra(MainActivity.EXTRA_PATH, node.key))
            .build()
        ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
    }

    fun openPath(key: String) = attempt {
        val node = operations.stat(StorageRef.parse(key))
        if (node == null) message(ErrorText.of(context, ErrorKind.NOT_FOUND)) else open(node)
    }

    fun report(error: Throwable) = message(ErrorText.of(context, error.toErrorKind()))
}
