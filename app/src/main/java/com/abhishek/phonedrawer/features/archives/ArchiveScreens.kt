package com.abhishek.phonedrawer.features.archives

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.archive.ArchiveEngine
import com.abhishek.phonedrawer.core.archive.ArchiveListing
import com.abhishek.phonedrawer.core.archive.ArchiveMonitor
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.designsystem.Banner
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.InfoLine
import com.abhishek.phonedrawer.core.designsystem.InputDialog
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.TintedIcon
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.transfer.ArchiveOptions
import com.abhishek.phonedrawer.data.transfer.TransferManager
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.PickerDialog
import com.abhishek.phonedrawer.features.common.SheetTitle
import com.abhishek.phonedrawer.features.common.color
import com.abhishek.phonedrawer.features.common.icon
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** One row at the current level inside the archive. */
data class ArchiveRow(val path: String, val name: String, val isDirectory: Boolean, val size: Long, val files: Int)

object ArchiveTree {
    /** Direct children of [folder]; folders that exist only as part of file paths are included. */
    fun children(listing: ArchiveListing, folder: String): List<ArchiveRow> {
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        val folders = LinkedHashMap<String, Pair<Long, Int>>()
        val files = ArrayList<ArchiveRow>()
        for (e in listing.entries) {
            if (!e.path.startsWith(prefix) || e.path == folder) continue
            val rest = e.path.substring(prefix.length)
            val slash = rest.indexOf('/')
            if (slash < 0 && !e.isDirectory) {
                files += ArchiveRow(e.path, rest, false, e.size, 1)
            } else {
                val name = if (slash < 0) rest else rest.substring(0, slash)
                val (bytes, count) = folders[name] ?: (0L to 0)
                folders[name] = (bytes + if (e.isDirectory) 0 else e.size.coerceAtLeast(0)) to (count + if (e.isDirectory) 0 else 1)
            }
        }
        return folders.map { (name, v) -> ArchiveRow(prefix + name, name, true, v.first, v.second) }.sortedBy { it.name.lowercase() } + files.sortedBy { it.name.lowercase() }
    }
}

data class ArchiveState(
    val node: FileNode? = null,
    val listing: ArchiveListing? = null,
    val folder: String = "",
    val error: ErrorKind? = null,
    val selected: Set<String> = emptySet(),
    val testing: Boolean = false,
    val testResult: ErrorKind? = null,
    val testPassed: Boolean = false,
)

@HiltViewModel
class ArchiveBrowserViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val archives: ArchiveEngine,
    private val gateway: StorageGateway,
    private val transfers: TransferManager,
    private val dispatchers: AppDispatchers,
) : ViewModel() {
    private val key = handle.toRoute<Route.ArchiveBrowser>().key
    private val _state = MutableStateFlow(ArchiveState())
    val state = _state.asStateFlow()

    /** Kept only in memory while the archive is open. */
    var password: String? = null
        private set
    private var test: Job? = null

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            try {
                withContext(dispatchers.io) {
                    val node = gateway.requireNode(StorageRef.parse(key))
                    _state.update { it.copy(node = node, error = null) }
                    val listing = transfers.withLocalFile(node) { archives.list(it, password?.toCharArray()) }
                    _state.update { it.copy(listing = listing) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.toErrorKind()) }
            }
        }
    }

    fun unlock(value: String) {
        password = value
        if (_state.value.listing == null) load()
    }

    fun enter(path: String) = _state.update { it.copy(folder = path) }
    fun up(): Boolean {
        val folder = _state.value.folder
        if (folder.isEmpty()) return false
        _state.update { it.copy(folder = folder.substringBeforeLast('/', "")) }
        return true
    }

    fun toggle(path: String) = _state.update { it.copy(selected = if (path in it.selected) it.selected - path else it.selected + path) }
    fun clearSelection() = _state.update { it.copy(selected = emptySet()) }

    fun test() {
        test?.cancel()
        val node = _state.value.node ?: return
        _state.update { it.copy(testing = true, testResult = null, testPassed = false) }
        test = viewModelScope.launch {
            val result = runCatching {
                withContext(dispatchers.io) {
                    val job = coroutineContext.job
                    val monitor = object : ArchiveMonitor by ArchiveMonitor.None {
                        override fun check() = job.ensureActive()
                    }
                    transfers.withLocalFile(node) { archives.test(it, password?.toCharArray(), monitor) }
                }
            }
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            _state.update { it.copy(testing = false, testPassed = result.isSuccess, testResult = result.exceptionOrNull()?.toErrorKind()) }
        }
    }
}

@Composable
fun ArchiveBrowserScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: ArchiveBrowserViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var extracting by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<StorageRef?>(null) }
    var asking by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val node = state.node
    val listing = state.listing
    BackHandler(state.folder.isNotEmpty() || state.selected.isNotEmpty()) { if (state.selected.isNotEmpty()) model.clearSelection() else model.up() }

    fun start(ref: StorageRef, newFolder: Boolean) {
        val file = node ?: return
        val options = ArchiveOptions(entries = state.selected.toList(), intoNewFolder = newFolder)
        if (listing?.encrypted == true && model.password == null) {
            target = ref
            asking = true
        } else {
            actions.startExtract(listOf(file), ref, options, model.password)
            model.clearSelection()
        }
    }

    PdScaffold(
        state.folder.substringAfterLast('/').ifEmpty { node?.name.orEmpty() }, { if (!model.up()) onBack() },
        subtitle = listing?.let { pluralStringResource(R.plurals.files, it.fileCount, it.fileCount) + " · " + Formats.size(context, it.totalSize) },
        actions = { if (listing != null) PdIconButton(PdIcons.Info, stringResource(R.string.action_properties), { info = true }) },
        bottomBar = {
            if (listing != null) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.lg, vertical = Space.sm), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (state.selected.isEmpty()) "" else stringResource(R.string.selected_count, Formats.number(context, state.selected.size)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton({ extracting = true }) { Text(stringResource(R.string.archive_extract_to)) }
                    Button({ node?.let { n -> n.parentPath?.let { StorageRef.Local(it) } }?.let { start(it, true) } ?: run { extracting = true } }, shape = MaterialTheme.shapes.small) {
                        Text(stringResource(if (state.selected.isEmpty()) R.string.archive_extract_all else R.string.action_extract))
                    }
                }
            }
        },
    ) { padding ->
        when {
            state.error == ErrorKind.PASSWORD_REQUIRED || state.error == ErrorKind.WRONG_PASSWORD -> InputDialog(
                stringResource(R.string.archive_password_title), "", stringResource(R.string.action_open), model::unlock, onBack,
                label = stringResource(R.string.password_label), password = true, message = if (state.error == ErrorKind.WRONG_PASSWORD) stringResource(R.string.error_wrong_password) else null,
            )
            state.error != null -> EmptyState(PdIcons.Archive, ErrorText.of(context, state.error!!), Modifier.padding(padding), actionLabel = stringResource(R.string.action_open_with), onAction = { node?.let(actions::openWith) })
            listing == null -> LoadingState(Modifier.padding(padding))
            else -> {
                val rows = remember(listing, state.folder) { ArchiveTree.children(listing, state.folder) }
                LazyColumn(contentPadding = padding) {
                    if (listing.unsafeEntries > 0) item { Banner(pluralStringResource(R.plurals.archive_unsafe, listing.unsafeEntries, listing.unsafeEntries), Modifier.padding(horizontal = Space.lg, vertical = Space.sm), PdIcons.Warning) }
                    if (rows.isEmpty()) item { EmptyState(PdIcons.Archive, stringResource(R.string.empty_folder), Modifier.fillParentMaxSize()) }
                    items(rows, key = { it.path }) { row ->
                        Row(Modifier.fillMaxWidth().clickable { if (row.isDirectory) model.enter(row.path) else model.toggle(row.path) }.heightIn(min = 60.dp).padding(horizontal = Space.lg), verticalAlignment = Alignment.CenterVertically) {
                            val type = if (row.isDirectory) FileType.FOLDER else FileType.of(row.name)
                            TintedIcon(type.icon, type.color)
                            Column(Modifier.weight(1f).padding(horizontal = Space.lg)) {
                                Text(row.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val size = if (row.size >= 0) Formats.size(context, row.size) else stringResource(R.string.unknown)
                                Text(if (row.isDirectory) pluralStringResource(R.plurals.files, row.files, row.files) + " · $size" else size, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Checkbox(row.path in state.selected, { model.toggle(row.path) })
                        }
                    }
                }
            }
        }
    }
    if (extracting) PickerDialog(stringResource(R.string.extract_title), true, { ref, _ -> extracting = false; start(ref, false) }, { extracting = false }, stringResource(R.string.action_extract))
    if (asking) InputDialog(
        stringResource(R.string.archive_password_title), "", stringResource(R.string.action_extract),
        { model.unlock(it); asking = false; target?.let { ref -> start(ref, ref.key == node?.parentPath) } }, { asking = false },
        label = stringResource(R.string.password_label), password = true, validate = { if (it.isEmpty()) "" else null },
    )
    if (info && listing != null) PdSheet({ info = false }) {
        SheetTitle(node?.name.orEmpty())
        InfoLine(stringResource(R.string.archive_format), listing.format.extension.uppercase())
        InfoLine(stringResource(R.string.prop_contains), pluralStringResource(R.plurals.files, listing.fileCount, listing.fileCount))
        InfoLine(stringResource(R.string.archive_packed), Formats.size(context, listing.archiveSize))
        InfoLine(stringResource(R.string.archive_unpacked), Formats.size(context, listing.totalSize))
        if (listing.totalSize > 0) InfoLine(stringResource(R.string.archive_ratio), Formats.percent(context, listing.archiveSize.toFloat() / listing.totalSize))
        InfoLine(stringResource(R.string.archive_encrypted), stringResource(if (listing.encrypted) R.string.yes else R.string.no))
        val text = when {
            state.testing -> stringResource(R.string.archive_testing)
            state.testPassed -> stringResource(R.string.archive_test_ok)
            state.testResult != null -> ErrorText.of(context, state.testResult!!)
            else -> null
        }
        if (text != null) Text(text, Modifier.padding(horizontal = Space.xl, vertical = Space.sm), style = MaterialTheme.typography.bodyMedium)
        TextButton(model::test, Modifier.padding(horizontal = Space.md), enabled = !state.testing) { Icon(PdIcons.Shield, null, Modifier.size(18.dp)); Text(stringResource(R.string.archive_test), Modifier.padding(start = Space.sm)) }
    }
}
