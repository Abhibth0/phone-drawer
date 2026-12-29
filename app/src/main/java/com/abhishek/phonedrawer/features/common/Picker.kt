package com.abhishek.phonedrawer.features.common

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.datastore.ViewMode
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdTopBar
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileSorting
import com.abhishek.phonedrawer.core.filesystem.SortOrder
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.StorageVolumeInfo
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.data.files.FileOperations
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PickerState(
    val stack: List<Pair<StorageRef, String>> = emptyList(),
    val entries: List<FileNode>? = null,
    val error: ErrorKind? = null,
)

@HiltViewModel
class PickerViewModel @Inject constructor(
    private val operations: FileOperations,
    private val settings: SettingsRepository,
    volumes: VolumeRepository,
) : ViewModel() {
    val volumes = volumes.volumes
    private val _state = MutableStateFlow(PickerState())
    val state = _state.asStateFlow()
    private var loading: Job? = null

    fun enter(ref: StorageRef, name: String) {
        _state.update { it.copy(stack = it.stack + (ref to name)) }
        load()
    }

    fun up() {
        _state.update { it.copy(stack = it.stack.dropLast(1)) }
        load()
    }

    fun reset() {
        loading?.cancel()
        _state.value = PickerState()
    }

    fun load() {
        loading?.cancel()
        val folder = _state.value.stack.lastOrNull()?.first
        _state.update { it.copy(entries = null, error = null) }
        if (folder == null) return
        loading = viewModelScope.launch {
            val hidden = settings.current().showHidden
            operations.list(folder)
                .catch { e -> _state.update { it.copy(error = e.toErrorKind()) } }
                .collect { list -> _state.update { it.copy(entries = FileSorting.sort(list.filter { n -> hidden || !n.isHidden }, SortOrder())) } }
        }
    }

    fun createFolder(name: String, onError: (Throwable) -> Unit) {
        val parent = _state.value.stack.lastOrNull()?.first ?: return
        viewModelScope.launch {
            runCatching { operations.createFolder(parent, name.trim()) }
                .onSuccess { enter(it.ref, it.name) }.onFailure(onError)
        }
    }
}

/** In-app browser for choosing one folder or one file. */
@Composable
fun PickerDialog(
    title: String,
    pickFolder: Boolean,
    onPick: (StorageRef, String) -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = stringResource(R.string.picker_use_folder),
    accepts: (FileNode) -> Boolean = { true },
    localOnly: Boolean = false,
    model: PickerViewModel = hiltViewModel(key = "picker"),
) {
    val state by model.state.collectAsStateWithLifecycle()
    val volumes by model.volumes.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var creating by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { model.reset() }

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, decorFitsSystemWindows = false)) {
        BackHandler { if (state.stack.isEmpty()) onDismiss() else model.up() }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                PdTopBar(
                    title = title,
                    subtitle = state.stack.joinToString(" / ") { it.second }.ifEmpty { stringResource(R.string.picker_choose_storage) },
                    onBack = { if (state.stack.isEmpty()) onDismiss() else model.up() },
                    actions = {
                        if (pickFolder && state.stack.isNotEmpty()) PdIconButton(PdIcons.FolderPlus, stringResource(R.string.action_new_folder), { creating = true })
                        PdIconButton(PdIcons.Close, stringResource(R.string.action_cancel), onDismiss)
                    },
                )
                Column(Modifier.weight(1f)) {
                    val entries = state.entries
                    when {
                        state.stack.isEmpty() -> LazyColumn {
                            items(volumes.filter { it.connected && (!localOnly || it.root is StorageRef.Local) }, key = { it.id }) { VolumeChoice(it) { model.enter(it.root, it.name) } }
                        }
                        state.error != null -> EmptyState(PdIcons.Warning, ErrorText.of(context, state.error!!))
                        entries == null -> LoadingState()
                        entries.none { it.isDirectory || !pickFolder } -> EmptyState(PdIcons.Folder, stringResource(if (pickFolder) R.string.picker_no_folders else R.string.empty_folder))
                        else -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                            items(entries.filter { it.isDirectory || !pickFolder }, key = { it.key }) { node ->
                                val usable = node.isDirectory || accepts(node)
                                FileRow(
                                    node,
                                    FileItemCallbacks({ if (it.isDirectory) model.enter(it.ref, it.name) else if (usable) onPick(it.ref, it.name) }, {}, null),
                                    if (usable) Modifier else Modifier.alpha(0.4f), ViewMode.LIST,
                                )
                            }
                        }
                    }
                }
                if (pickFolder) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(problem.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            Button({ state.stack.lastOrNull()?.let { onPick(it.first, it.second) } }, enabled = state.stack.isNotEmpty() && state.error == null, shape = MaterialTheme.shapes.small) {
                                Text(confirmLabel)
                            }
                        }
                    }
                }
            }
        }
        if (creating) {
            NewItemDialog(folder = true, onDismiss = { creating = false }) { name ->
                creating = false
                problem = null
                model.createFolder(name) { problem = ErrorText.of(context, it) }
            }
        }
    }
}

@Composable
private fun VolumeChoice(volume: StorageVolumeInfo, onClick: () -> Unit) =
    ActionRow(volume.name, onClick, icon = volume.type.icon)

/** A form field that opens the picker; used by tools and automation. */
@Composable
fun PickerField(label: String, value: String?, onClick: () -> Unit, modifier: Modifier = Modifier, folder: Boolean = true) {
    Surface(
        modifier.fillMaxWidth().clickable(onClick = onClick), shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        ActionRow(
            value ?: stringResource(if (folder) R.string.picker_choose_folder else R.string.picker_choose_file), null,
            icon = if (folder) PdIcons.Folder else PdIcons.File, summary = label,
        )
    }
}
