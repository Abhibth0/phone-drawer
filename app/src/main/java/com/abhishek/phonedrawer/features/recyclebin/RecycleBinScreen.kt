package com.abhishek.phonedrawer.features.recyclebin

import android.net.Uri
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.database.TrashEntity
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.ConfirmDialog
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.SectionHeader
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.core.transfer.Conflict
import com.abhishek.phonedrawer.core.transfer.ConflictAction
import com.abhishek.phonedrawer.core.transfer.ConflictDecision
import com.abhishek.phonedrawer.data.media.MediaRepository
import com.abhishek.phonedrawer.data.trash.TrashRepository
import com.abhishek.phonedrawer.data.trash.TrashStore
import com.abhishek.phonedrawer.features.common.ConflictDialog
import com.abhishek.phonedrawer.features.common.ConflictPromptState
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.FileItemCallbacks
import com.abhishek.phonedrawer.features.common.FileRow
import com.abhishek.phonedrawer.features.common.PickerDialog
import com.abhishek.phonedrawer.features.common.SelectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class RecycleBinViewModel @Inject constructor(private val trash: TrashRepository, private val media: MediaRepository) : ViewModel() {
    val entries = trash.entries
    val selection = SelectionState()
    private val _system = MutableStateFlow<List<MediaRepository.SystemTrashItem>>(emptyList())
    val system = _system.asStateFlow()
    private val _conflict = MutableStateFlow<ConflictPromptState?>(null)
    val conflict = _conflict.asStateFlow()

    init {
        viewModelScope.launch { trash.reconcile() }
        viewModelScope.launch {
            loadSystem()
            media.changes().collect { loadSystem() }
        }
    }

    private suspend fun loadSystem() {
        _system.value = media.systemTrash()
    }

    /** Restores one by one; a name that is taken again opens the same conflict dialog as a copy. */
    fun restore(entries: List<TrashEntity>, folder: String?, onDone: (Int, Throwable?) -> Unit) {
        viewModelScope.launch {
            var restored = 0
            var error: Throwable? = null
            var standing: ConflictDecision? = null
            for (entry in entries) {
                try {
                    val existing = trash.conflictFor(entry, folder)
                    var decision: ConflictDecision? = null
                    if (existing != null) {
                        decision = standing ?: ask(entry, existing).also { if (it.applyToAll) standing = it }
                        if (decision.action == ConflictAction.CANCEL) break
                    }
                    if (trash.restore(entry, folder, decision) != null) restored++
                } catch (e: Exception) {
                    error = e
                }
            }
            onDone(restored, error)
        }
    }

    private suspend fun ask(entry: TrashEntity, existing: FileNode): ConflictDecision {
        val answer = CompletableDeferred<ConflictDecision>()
        val incoming = entry.node().copy(ref = StorageRef.Local(entry.trashedPath))
        _conflict.value = ConflictPromptState(Conflict(incoming, existing, StorageRef.Local(existing.parentPath.orEmpty()))) { answer.complete(it) }
        return answer.await().also { _conflict.value = null }
    }

    fun deleteForever(entries: List<TrashEntity>, onError: (Throwable) -> Unit) {
        viewModelScope.launch { entries.forEach { e -> runCatching { trash.deleteForever(e) }.onFailure(onError) } }
    }
}

/** Shown under its original name; [FileNode.key] is the entry id so selection stays unique. */
private fun TrashEntity.node() = FileNode(StorageRef.Local(id), name, isDirectory, size, deletedAt, parentPath = File(originalPath).parent)

@Composable
fun RecycleBinScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: RecycleBinViewModel = hiltViewModel()) {
    val entries by model.entries.collectAsStateWithLifecycle(null)
    val system by model.system.collectAsStateWithLifecycle()
    val conflict by model.conflict.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val days = LocalAppSettings.current.trashDays
    val selection = model.selection
    var deleting by remember { mutableStateOf<List<TrashEntity>?>(null) }
    var picking by remember { mutableStateOf(false) }
    val list = entries
    val chosen = list.orEmpty().filter { it.id in selection }
    val nodes = remember(list) { list.orEmpty().map { it.node() } }
    fun report(count: Int, error: Throwable?) {
        selection.clear()
        if (error != null) actions.report(error) else if (count > 0) actions.message(resources.getQuantityString(R.plurals.restored, count, count))
    }

    PdScaffold(
        if (selection.active) stringResource(R.string.selected_count, Formats.number(context, chosen.size)) else stringResource(R.string.cat_bin),
        { if (selection.active) selection.clear() else onBack() },
        subtitle = list?.takeIf { it.isNotEmpty() }?.let { Formats.size(context, it.sumOf { e -> e.size }) },
        actions = {
            if (!list.isNullOrEmpty()) {
                PdIconButton(PdIcons.SelectAll, stringResource(R.string.action_select_all), { selection.selectAll(nodes) })
                if (!selection.active) TextButton({ deleting = list }) { Text(stringResource(R.string.bin_empty_action)) }
            }
        },
        bottomBar = {
            if (selection.active) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.md, vertical = Space.sm), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ deleting = chosen }) { Text(stringResource(R.string.action_delete_forever), color = MaterialTheme.colorScheme.error) }
                    TextButton({ picking = true }, Modifier.weight(1f)) { Text(stringResource(R.string.bin_restore_to)) }
                    Button({ model.restore(chosen, null, ::report) }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_restore)) }
                }
            }
        },
    ) { padding ->
        when {
            list == null -> LoadingState(Modifier.padding(padding))
            list.isEmpty() && system.isEmpty() -> EmptyState(PdIcons.Trash, stringResource(R.string.bin_empty), Modifier.padding(padding), stringResource(R.string.bin_empty_hint))
            else -> LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
                item {
                    Text(
                        if (days > 0) pluralStringResource(R.plurals.bin_retention, days, days) else stringResource(R.string.bin_retention_never),
                        Modifier.padding(horizontal = Space.lg, vertical = Space.xs), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(list, key = { it.id }) { entry ->
                    val node = nodes.first { it.key == entry.id }
                    val left = TrashStore.daysLeft(entry.deletedAt, days, System.currentTimeMillis())
                    val summary = listOfNotNull(
                        Formats.size(context, entry.size), actions.displayPath(StorageRef.Local(File(entry.originalPath).parent.orEmpty())),
                        left?.let { pluralStringResource(R.plurals.bin_days_left, it, it) },
                    ).joinToString("  ·  ")
                    FileRow(node, FileItemCallbacks({ selection.toggle(it) }, { selection.longPress(it, nodes) }, null), selected = entry.id in selection, selecting = true, summary = summary)
                }
                if (system.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.bin_system)) }
                    item { Text(stringResource(R.string.bin_system_hint), Modifier.padding(horizontal = Space.lg), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(system, key = { it.uri.toString() }) { item ->
                        ActionRow(item.name, null, icon = PdIcons.Image, summary = Formats.size(context, item.size) + "  ·  " + stringResource(R.string.bin_until, Formats.shortDate(context, item.expiresAt))) {
                            TextButton({ actions.restoreFromSystemTrash(listOf<Uri>(item.uri)) }) { Text(stringResource(R.string.action_restore)) }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { targets ->
        ConfirmDialog(
            stringResource(R.string.delete_title, pluralStringResource(R.plurals.items, targets.size, targets.size)), stringResource(R.string.delete_message),
            stringResource(R.string.action_delete_forever), { model.deleteForever(targets, actions::report); selection.clear(); deleting = null }, { deleting = null }, danger = true,
        )
    }
    if (picking) PickerDialog(stringResource(R.string.bin_restore_to), true, { ref, _ -> picking = false; model.restore(chosen, ref.localPath, ::report) }, { picking = false }, localOnly = true)
    conflict?.let { ConflictDialog(it.conflict, actions::displayPath, it.onDecide) }
}
