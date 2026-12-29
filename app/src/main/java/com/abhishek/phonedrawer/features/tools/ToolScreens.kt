package com.abhishek.phonedrawer.features.tools

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.designsystem.MonoFont
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.InfoLine
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.PdTheme
import com.abhishek.phonedrawer.core.designsystem.SectionHeader
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.SwitchRow
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.core.transfer.ConflictPolicy
import com.abhishek.phonedrawer.core.transfer.FileChange
import com.abhishek.phonedrawer.core.transfer.TransferType
import com.abhishek.phonedrawer.data.files.FileEvents
import com.abhishek.phonedrawer.data.files.FileOperations
import com.abhishek.phonedrawer.data.transfer.TransferManager
import com.abhishek.phonedrawer.domain.cleanup.toHex
import com.abhishek.phonedrawer.domain.tools.FileComparison
import com.abhishek.phonedrawer.domain.tools.FileTools
import com.abhishek.phonedrawer.domain.tools.FolderDifference
import com.abhishek.phonedrawer.domain.tools.FolderEntry
import com.abhishek.phonedrawer.domain.tools.HashAlgorithm
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.PickerDialog
import com.abhishek.phonedrawer.features.common.PickerField
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.inject.Inject

@Composable
fun FileToolsScreen(onBack: () -> Unit, onOpen: (Route) -> Unit) = PdScaffold(stringResource(R.string.tools_title), onBack) { padding ->
    var hex by remember { mutableStateOf(false) }
    var apk by remember { mutableStateOf(false) }
    Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
        ActionRow(stringResource(R.string.tool_checksum), { onOpen(Route.Checksum()) }, icon = PdIcons.Hash, summary = stringResource(R.string.tool_checksum_hint))
        ActionRow(stringResource(R.string.tool_compare_files), { onOpen(Route.CompareFiles) }, icon = PdIcons.Compare, summary = stringResource(R.string.tool_compare_files_hint))
        ActionRow(stringResource(R.string.tool_compare_folders), { onOpen(Route.CompareFolders) }, icon = PdIcons.Panes, summary = stringResource(R.string.tool_compare_folders_hint))
        ActionRow(stringResource(R.string.tool_split), { onOpen(Route.SplitMerge()) }, icon = PdIcons.Split, summary = stringResource(R.string.tool_split_hint))
        ActionRow(stringResource(R.string.tool_sync), { onOpen(Route.SyncFolders) }, icon = PdIcons.Sync, summary = stringResource(R.string.tool_sync_hint))
        ActionRow(stringResource(R.string.tool_hex), { hex = true }, icon = PdIcons.Hex, summary = stringResource(R.string.tool_hex_hint))
        ActionRow(stringResource(R.string.tool_apk), { apk = true }, icon = PdIcons.Apk, summary = stringResource(R.string.tool_apk_hint))
        ActionRow(stringResource(R.string.archives_title), { onOpen(Route.Category(QuickCategory.ARCHIVES)) }, icon = PdIcons.Archive, summary = stringResource(R.string.tool_archive_hint))
    }
    if (hex) PickerDialog(stringResource(R.string.picker_choose_file), false, { ref, _ -> hex = false; onOpen(Route.HexViewer(ref.key)) }, { hex = false })
    if (apk) PickerDialog(stringResource(R.string.picker_choose_file), false, { ref, _ -> apk = false; onOpen(Route.ApkViewer(ref.key)) }, { apk = false }, accepts = { it.extension == "apk" }, localOnly = true)
}

/** Progress and outcome of a single long-running tool. */
data class ToolState<T>(val running: Boolean = false, val progress: Float = 0f, val result: T? = null, val error: ErrorKind? = null, val amount: Long = 0)

abstract class ToolViewModel<T>(private val dispatchers: AppDispatchers) : ViewModel() {
    private val _state = MutableStateFlow(ToolState<T>())
    val state = _state.asStateFlow()
    private var job: Job? = null

    protected fun progress(fraction: Float) = _state.update { it.copy(progress = fraction.coerceIn(0f, 1f)) }

    protected fun work(block: suspend () -> T) {
        job?.cancel()
        _state.value = ToolState(running = true)
        job = viewModelScope.launch {
            try {
                val result = withContext(dispatchers.io) { block() }
                _state.value = ToolState(result = result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = ToolState(error = e.toErrorKind(), amount = (e as? StorageException)?.amount ?: 0)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.value = ToolState()
    }
}

@Composable
private fun <T> ToolProgress(state: ToolState<T>, onCancel: () -> Unit) {
    if (state.running) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator({ state.progress }, Modifier.weight(1f))
        TextButton(onCancel) { Text(stringResource(R.string.action_cancel)) }
    }
    state.error?.let { Text(ErrorText.of(LocalContext.current, it, state.amount), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun ToolPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) = PdScaffold(title, onBack) { padding ->
    Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.lg, vertical = Space.sm), Arrangement.spacedBy(Space.md)) { content() }
}

// ---- checksum ---------------------------------------------------------------------------------------------

@HiltViewModel
class ChecksumViewModel @Inject constructor(handle: SavedStateHandle, private val tools: FileTools, private val gateway: StorageGateway, dispatchers: AppDispatchers) : ToolViewModel<Pair<HashAlgorithm, String>>(dispatchers) {
    private val _file = MutableStateFlow(handle.toRoute<Route.Checksum>().key)
    val file = _file.asStateFlow()

    fun choose(ref: StorageRef) {
        _file.value = ref.key
        cancel()
    }

    fun calculate(algorithm: HashAlgorithm) = work {
        val node = gateway.requireNode(StorageRef.parse(_file.value ?: throw StorageException(ErrorKind.NOT_FOUND)))
        algorithm to tools.hash(node, algorithm) { progress(if (node.size > 0) it.toFloat() / node.size else 0f) }
    }
}

@Composable
fun ChecksumScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: ChecksumViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val file by model.file.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    var algorithm by remember { mutableStateOf(HashAlgorithm.SHA_256) }
    var expected by remember { mutableStateOf("") }
    ToolPage(stringResource(R.string.tool_checksum), onBack) {
        PickerField(stringResource(R.string.type_other), file?.substringAfterLast('/'), { picking = true }, folder = false)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) { listOf(HashAlgorithm.SHA_256, HashAlgorithm.SHA_512).forEach { FilterChip(algorithm == it, { algorithm = it }, { Text(it.label) }) } }
        OutlinedTextField(expected, { text -> expected = text; HashAlgorithm.ofChecksum(text)?.let { algorithm = it } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.checksum_expected)) }, maxLines = 3)
        Button({ model.calculate(algorithm) }, Modifier.fillMaxWidth(), enabled = file != null && !state.running, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.checksum_calculate)) }
        ToolProgress(state, model::cancel)
        state.result?.let { (used, hash) ->
            Text(used.label, style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                SelectionContainer(Modifier.weight(1f)) { Text(hash, fontFamily = MonoFont.family, style = MaterialTheme.typography.bodyMedium) }
                PdIconButton(PdIcons.Copy, stringResource(R.string.action_copy), { actions.copyText(hash) })
            }
            val wanted = expected.trim()
            if (wanted.isNotEmpty()) {
                val match = wanted.equals(hash, ignoreCase = true)
                Text(stringResource(if (match) R.string.checksum_match else R.string.checksum_mismatch), color = if (match) PdTheme.extra.success else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
    if (picking) PickerDialog(stringResource(R.string.picker_choose_file), false, { ref, _ -> picking = false; model.choose(ref) }, { picking = false })
}

// ---- comparing -----------------------------------------------------------------------------------------------

@HiltViewModel
class CompareFilesViewModel @Inject constructor(private val tools: FileTools, private val gateway: StorageGateway, dispatchers: AppDispatchers) : ToolViewModel<FileComparison>(dispatchers) {
    fun compare(a: StorageRef, b: StorageRef) = work {
        val left = gateway.requireNode(a)
        val right = gateway.requireNode(b)
        val total = minOf(left.size, right.size).coerceAtLeast(1)
        tools.compareFiles(left, right) { progress(it.toFloat() / total) }
    }
}

@Composable
fun CompareFilesScreen(onBack: () -> Unit, model: CompareFilesViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var a by remember { mutableStateOf<Pair<StorageRef, String>?>(null) }
    var b by remember { mutableStateOf<Pair<StorageRef, String>?>(null) }
    var picking by remember { mutableStateOf(0) }
    ToolPage(stringResource(R.string.tool_compare_files), onBack) {
        PickerField(stringResource(R.string.compare_first), a?.second, { picking = 1 }, folder = false)
        PickerField(stringResource(R.string.compare_second), b?.second, { picking = 2 }, folder = false)
        Button({ model.compare(a!!.first, b!!.first) }, Modifier.fillMaxWidth(), enabled = a != null && b != null && !state.running, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.compare_action)) }
        ToolProgress(state, model::cancel)
        state.result?.let { r ->
            Text(stringResource(if (r.identical) R.string.compare_identical else R.string.compare_different), style = MaterialTheme.typography.titleMedium, color = if (r.identical) PdTheme.extra.success else PdTheme.extra.warning)
            r.firstDifference?.let { Text(stringResource(R.string.compare_offset, Formats.number(context, it)), style = MaterialTheme.typography.bodyMedium) }
            if (r.sizeA != r.sizeB) Text(stringResource(R.string.compare_sizes, Formats.exactBytes(context, r.sizeA), Formats.exactBytes(context, r.sizeB)), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (picking != 0) PickerDialog(stringResource(R.string.picker_choose_file), false, { ref, name -> if (picking == 1) a = ref to name else b = ref to name; picking = 0 }, { picking = 0 })
}

@HiltViewModel
class CompareFoldersViewModel @Inject constructor(private val tools: FileTools, dispatchers: AppDispatchers) : ToolViewModel<List<FolderEntry>>(dispatchers) {
    fun compare(a: StorageRef, b: StorageRef, content: Boolean) = work { tools.compareFolders(a, b, content) }
}

@Composable
fun CompareFoldersScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: CompareFoldersViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    var a by remember { mutableStateOf<Pair<StorageRef, String>?>(null) }
    var b by remember { mutableStateOf<Pair<StorageRef, String>?>(null) }
    var content by remember { mutableStateOf(false) }
    var showSame by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(0) }
    PdScaffold(stringResource(R.string.tool_compare_folders), onBack) { padding ->
        val entries = state.result.orEmpty()
        val shown = entries.filter { showSame || it.difference != FolderDifference.SAME }
        LazyColumn(contentPadding = padding) {
            item {
                Column(Modifier.padding(horizontal = Space.lg), Arrangement.spacedBy(Space.md)) {
                    PickerField(stringResource(R.string.compare_first), a?.second, { picking = 1 })
                    PickerField(stringResource(R.string.compare_second), b?.second, { picking = 2 })
                    SwitchRow(stringResource(R.string.compare_content), content, { content = it }, summary = stringResource(R.string.compare_content_hint))
                    Button({ model.compare(a!!.first, b!!.first, content) }, Modifier.fillMaxWidth(), enabled = a != null && b != null && !state.running, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.compare_action)) }
                    if (state.running) LoadingState(Modifier.padding(Space.lg), onCancel = model::cancel) else ToolProgress(state, model::cancel)
                    if (state.result != null) {
                        val different = entries.count { it.difference != FolderDifference.SAME }
                        Text(if (different == 0) stringResource(R.string.compare_folders_same) else pluralStringResource(R.plurals.compare_differences, different, different), style = MaterialTheme.typography.titleSmall)
                        SwitchRow(stringResource(R.string.compare_show_same), showSame, { showSame = it })
                    }
                }
            }
            items(shown, key = { it.path }) { e ->
                val (label, color) = when (e.difference) {
                    FolderDifference.ONLY_LEFT -> stringResource(R.string.compare_only, a?.second.orEmpty()) to MaterialTheme.colorScheme.primary
                    FolderDifference.ONLY_RIGHT -> stringResource(R.string.compare_only, b?.second.orEmpty()) to MaterialTheme.colorScheme.primary
                    FolderDifference.CHANGED -> stringResource(R.string.compare_changed) to PdTheme.extra.warning
                    FolderDifference.SAME -> stringResource(R.string.compare_same) to PdTheme.extra.success
                }
                ActionRow(e.path, { (e.left ?: e.right)?.let(actions::showInFolder) }, icon = if ((e.left ?: e.right)?.isDirectory == true) PdIcons.Folder else PdIcons.File) { Text(label, color = color, style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
    if (picking != 0) PickerDialog(stringResource(R.string.picker_choose_folder), true, { ref, name -> if (picking == 1) a = ref to name else b = ref to name; picking = 0 }, { picking = 0 })
}

// ---- split and merge --------------------------------------------------------------------------------------------

data class SplitMergeResult(val folder: StorageRef, val name: String, val parts: Int, val verified: Boolean?)

@HiltViewModel
class SplitMergeViewModel @Inject constructor(handle: SavedStateHandle, private val tools: FileTools, private val gateway: StorageGateway, private val events: FileEvents, dispatchers: AppDispatchers) : ToolViewModel<SplitMergeResult>(dispatchers) {
    private val _file = MutableStateFlow(handle.toRoute<Route.SplitMerge>().key)
    val file = _file.asStateFlow()

    fun choose(ref: StorageRef) {
        _file.value = ref.key
        cancel()
    }

    private fun node() = gateway.requireNode(StorageRef.parse(_file.value ?: throw StorageException(ErrorKind.NOT_FOUND)))

    fun split(partSize: Long) = work {
        val node = node()
        val folder = gateway.parent(node.ref) ?: throw StorageException(ErrorKind.INVALID_DESTINATION)
        val parts = tools.split(node, partSize, folder) { progress(it.toFloat() / node.size) }
        parts.forEach { events.publish(FileChange.Created(it)) }
        SplitMergeResult(folder, node.name + ".001", parts.size - 1, null)
    }

    fun merge() = work {
        val node = node()
        val total = tools.partsOf(node).sumOf { it.size }.coerceAtLeast(1)
        val result = tools.merge(node) { progress(it.toFloat() / total) }
        events.publish(FileChange.Created(result.file))
        SplitMergeResult(gateway.parent(node.ref)!!, gateway.requireNode(result.file).name, 0, result.verified)
    }
}

@Composable
fun SplitMergeScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: SplitMergeViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val file by model.file.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf("100") }
    val isPart = file?.takeLast(4)?.matches(Regex("\\.\\d{3}")) == true
    ToolPage(stringResource(R.string.tool_split), onBack) {
        PickerField(stringResource(R.string.split_file), file?.substringAfterLast('/'), { picking = true }, folder = false)
        if (isPart) {
            Text(stringResource(R.string.merge_hint), style = MaterialTheme.typography.bodyMedium)
            Button(model::merge, Modifier.fillMaxWidth(), enabled = !state.running, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.merge_action)) }
        } else {
            OutlinedTextField(size, { size = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.split_size)) }, singleLine = true)
            Text(stringResource(R.string.split_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button({ model.split((size.toLongOrNull() ?: 0) * 1_000_000) }, Modifier.fillMaxWidth(), enabled = file != null && (size.toLongOrNull() ?: 0) > 0 && !state.running, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.split_action)) }
        }
        ToolProgress(state, model::cancel)
        state.result?.let { r ->
            val text = if (r.parts > 0) pluralStringResource(R.plurals.split_done, r.parts, r.parts) else stringResource(if (r.verified == true) R.string.merge_verified else R.string.merge_done, r.name)
            Text(text, style = MaterialTheme.typography.titleSmall)
            TextButton({ actions.openFolder(r.folder) }) { Text(stringResource(R.string.action_show_in_folder)) }
        }
    }
    if (picking) PickerDialog(stringResource(R.string.picker_choose_file), false, { ref, _ -> picking = false; model.choose(ref) }, { picking = false })
}

// ---- one-way synchronisation ---------------------------------------------------------------------------------------

@HiltViewModel
class SyncFoldersViewModel @Inject constructor(private val tools: FileTools, private val gateway: StorageGateway, private val transfers: TransferManager, dispatchers: AppDispatchers) : ToolViewModel<List<FolderEntry>>(dispatchers) {
    /** Lists what a sync would copy: missing files and files whose source is newer or differs in size. */
    fun preview(from: StorageRef, to: StorageRef) = work {
        tools.compareFolders(from, to, byContent = false).filter { e ->
            e.left?.isDirectory == false && (e.difference == FolderDifference.ONLY_LEFT || (e.difference == FolderDifference.CHANGED && e.left.lastModified >= (e.right?.lastModified ?: 0)))
        }
    }

    fun apply(to: StorageRef, entries: List<FolderEntry>, onQueued: () -> Unit) {
        viewModelScope.launch {
            runCatching {
                entries.groupBy { it.path.substringBeforeLast('/', "") }.forEach { (folder, group) ->
                    var target = to
                    if (folder.isNotEmpty()) for (part in folder.split('/')) target = withContext(Dispatchers.IO) { gateway.child(target, part)?.ref ?: gateway.createDirectory(target, part).ref }
                    transfers.enqueue(TransferType.COPY, group.mapNotNull { it.left }, target, ConflictPolicy.REPLACE)
                }
            }
            cancel()
            onQueued()
        }
    }
}

@Composable
fun SyncFoldersScreen(onBack: () -> Unit, onOpen: (Route) -> Unit, model: SyncFoldersViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var from by remember { mutableStateOf<Pair<StorageRef, String>?>(null) }
    var to by remember { mutableStateOf<Pair<StorageRef, String>?>(null) }
    var picking by remember { mutableStateOf(0) }
    PdScaffold(stringResource(R.string.tool_sync), onBack) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                Column(Modifier.padding(horizontal = Space.lg), Arrangement.spacedBy(Space.md)) {
                    Text(stringResource(R.string.sync_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PickerField(stringResource(R.string.sync_from), from?.second, { picking = 1 })
                    PickerField(stringResource(R.string.sync_to), to?.second, { picking = 2 })
                    Button({ model.preview(from!!.first, to!!.first) }, Modifier.fillMaxWidth(), enabled = from != null && to != null && from?.first != to?.first && !state.running, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.sync_preview)) }
                    if (state.running) LoadingState(Modifier.padding(Space.lg), onCancel = model::cancel) else ToolProgress(state, model::cancel)
                    state.result?.let { changes ->
                        if (changes.isEmpty()) Text(stringResource(R.string.sync_nothing), style = MaterialTheme.typography.titleSmall) else Button({ model.apply(to!!.first, changes) { onOpen(Route.Transfers) } }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
                            Text(pluralStringResource(R.plurals.sync_copy, changes.size, changes.size) + " · " + Formats.size(context, changes.sumOf { it.left?.size ?: 0 }))
                        }
                    }
                }
            }
            items(state.result.orEmpty(), key = { it.path }) { e -> ActionRow(e.path, null, icon = PdIcons.File, summary = stringResource(if (e.right == null) R.string.sync_new else R.string.sync_newer)) }
        }
    }
    if (picking != 0) PickerDialog(stringResource(R.string.picker_choose_folder), true, { ref, name -> if (picking == 1) from = ref to name else to = ref to name; model.cancel(); picking = 0 }, { picking = 0 })
}

// ---- hex viewer --------------------------------------------------------------------------------------------------------

@HiltViewModel
class HexViewModel @Inject constructor(handle: SavedStateHandle, private val gateway: StorageGateway, private val dispatchers: AppDispatchers) : ViewModel() {
    private val ref = StorageRef.parse(handle.toRoute<Route.HexViewer>().key)
    private val _node = MutableStateFlow<FileNode?>(null)
    val node = _node.asStateFlow()

    init {
        viewModelScope.launch { _node.value = withContext(dispatchers.io) { gateway.stat(ref) } }
    }

    /** Reads just the block that is on screen, so size does not matter. */
    suspend fun block(index: Int): List<String> = withContext(dispatchers.io) {
        runCatching {
            val offset = index.toLong() * BLOCK
            val bytes = ByteArray(BLOCK)
            var read = 0
            val path = ref.localPath
            if (path != null) {
                RandomAccessFile(File(path), "r").use { it.seek(offset); read = it.read(bytes) }
            } else {
                gateway.openInput(ref).use { input ->
                    var skip = offset
                    while (skip > 0) skip -= input.skip(skip).also { if (it <= 0) return@runCatching emptyList() }
                    read = input.read(bytes)
                }
            }
            (0 until read.coerceAtLeast(0) step ROW).map { row -> line(offset + row, bytes, row, minOf(ROW, read - row)) }
        }.getOrDefault(emptyList())
    }

    companion object {
        const val BLOCK = 512
        const val ROW = 8

        fun line(offset: Long, bytes: ByteArray, from: Int, count: Int): String {
            val hex = (0 until ROW).joinToString(" ") { if (it < count) "%02X".format(bytes[from + it]) else "  " }
            val text = (0 until count).joinToString("") { val c = bytes[from + it].toInt() and 0xff; if (c in 32..126) c.toChar().toString() else "." }
            return "%08X  %s  %s".format(offset, hex, text)
        }
    }
}

@Composable
fun HexViewerScreen(onBack: () -> Unit, model: HexViewModel = hiltViewModel()) {
    val node by model.node.collectAsStateWithLifecycle()
    PdScaffold(node?.name.orEmpty(), onBack, subtitle = node?.let { Formats.exactBytes(LocalContext.current, it.size) }) { padding ->
        val size = node?.size ?: return@PdScaffold LoadingState(Modifier.padding(padding))
        if (size == 0L) return@PdScaffold EmptyState(PdIcons.File, stringResource(R.string.hex_empty), Modifier.padding(padding))
        SelectionContainer {
            LazyColumn(contentPadding = padding) {
                val blocks = ((size + HexViewModel.BLOCK - 1) / HexViewModel.BLOCK).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                items(blocks, key = { it }) { index ->
                    val lines by produceState<List<String>?>(null, index) { value = model.block(index) }
                    // Fixed height while loading keeps the scroll position stable.
                    Text(lines?.joinToString("\n") ?: "\n".repeat(HexViewModel.BLOCK / HexViewModel.ROW - 1), Modifier.padding(horizontal = Space.md), fontFamily = MonoFont.family, fontSize = 11.5.sp, lineHeight = 17.sp, softWrap = false)
                }
            }
        }
    }
}

// ---- APK details ---------------------------------------------------------------------------------------------------------

data class ApkInfo(
    val icon: ImageBitmap?, val label: String, val packageName: String, val versionName: String?, val versionCode: Long, val minSdk: Int, val targetSdk: Int,
    val permissions: List<String>, val certificate: String?, val signer: String?, val installed: String?,
)

@HiltViewModel
class ApkViewModel @Inject constructor(handle: SavedStateHandle, @ApplicationContext private val context: Context, private val operations: FileOperations, dispatchers: AppDispatchers) : ToolViewModel<ApkInfo>(dispatchers) {
    private val ref = StorageRef.parse(handle.toRoute<Route.ApkViewer>().key)
    private val _node = MutableStateFlow<FileNode?>(null)
    val node = _node.asStateFlow()

    init {
        viewModelScope.launch { _node.value = operations.stat(ref) }
        work { read() }
    }

    private fun read(): ApkInfo {
        val path = ref.localPath ?: throw StorageException(ErrorKind.UNSUPPORTED)
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val signing = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = pm.getPackageArchiveInfo(path, PackageManager.GET_PERMISSIONS or signing) ?: pm.getPackageArchiveInfo(path, PackageManager.GET_PERMISSIONS) ?: throw StorageException(ErrorKind.CORRUPTED)
        val app = info.applicationInfo ?: throw StorageException(ErrorKind.CORRUPTED)
        app.sourceDir = path
        app.publicSourceDir = path
        val certificate = certificateOf(info)
        return ApkInfo(
            runCatching { app.loadIcon(pm).toBitmap(192, 192).asImageBitmap() }.getOrNull(), app.loadLabel(pm).toString(), info.packageName, info.versionName, PackageInfoCompat.getLongVersionCode(info),
            app.minSdkVersion, app.targetSdkVersion, info.requestedPermissions?.sorted().orEmpty(),
            certificate?.let { MessageDigest.getInstance("SHA-256").digest(it).toHex().uppercase().chunked(2).joinToString(":") },
            certificate?.let { bytes -> runCatching { (CertificateFactory.getInstance("X.509").generateCertificate(bytes.inputStream()) as X509Certificate).subjectX500Principal.name }.getOrNull() },
            runCatching { pm.getPackageInfo(info.packageName, 0).versionName }.getOrNull(),
        )
    }

    private fun certificateOf(info: PackageInfo): ByteArray? = if (Build.VERSION.SDK_INT >= 28) {
        info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }?.lastOrNull()?.toByteArray()
    } else {
        @Suppress("DEPRECATION")
        info.signatures?.firstOrNull()?.toByteArray()
    }
}

@Composable
fun ApkViewerScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: ApkViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val node by model.node.collectAsStateWithLifecycle()
    val context = LocalContext.current
    PdScaffold(node?.name.orEmpty(), onBack) { padding ->
        val info = state.result
        when {
            state.error != null -> EmptyState(PdIcons.Apk, ErrorText.of(context, state.error!!), Modifier.padding(padding))
            info == null -> LoadingState(Modifier.padding(padding))
            else -> LazyColumn(contentPadding = padding) {
                item {
                    Row(Modifier.padding(Space.lg), verticalAlignment = Alignment.CenterVertically) {
                        info.icon?.let { Image(it, null, Modifier.size(64.dp)) }
                        Column(Modifier.padding(start = Space.lg)) {
                            Text(info.label, style = MaterialTheme.typography.titleLarge)
                            Text(info.installed?.let { stringResource(R.string.apk_installed, it) } ?: stringResource(R.string.apk_not_installed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    // Starts Android's own installer, which shows what is installed and asks the user.
                    Button(
                        { node?.let { n -> context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(actions.shareableUri(n), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } },
                        Modifier.padding(horizontal = Space.lg).fillMaxWidth(), shape = MaterialTheme.shapes.small,
                    ) { Text(stringResource(R.string.apk_install)) }
                    Column(Modifier.padding(vertical = Space.md)) {
                        InfoLine(stringResource(R.string.apk_package), info.packageName)
                        InfoLine(stringResource(R.string.apk_version), listOfNotNull(info.versionName, "(${info.versionCode})").joinToString(" "))
                        InfoLine(stringResource(R.string.apk_min), "API ${info.minSdk}")
                        InfoLine(stringResource(R.string.apk_target), "API ${info.targetSdk}")
                        InfoLine(stringResource(R.string.prop_size), node?.let { Formats.size(context, it.size) })
                        InfoLine(stringResource(R.string.apk_signer), info.signer)
                        InfoLine(stringResource(R.string.apk_certificate), info.certificate)
                    }
                    SectionHeader(pluralStringResource(R.plurals.apk_permissions, info.permissions.size, info.permissions.size))
                }
                items(info.permissions) { Text(it.removePrefix("android.permission."), Modifier.padding(horizontal = Space.lg, vertical = Space.xs), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) }
            }
        }
    }
}
