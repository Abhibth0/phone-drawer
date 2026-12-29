package com.abhishek.phonedrawer.features.common

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdTopBar
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.data.files.FolderStats
import kotlinx.coroutines.delay

/** Which files are ticked on one screen. Selection mode is active while anything is ticked. */
@Stable
class SelectionState {
    private val items = mutableStateMapOf<String, FileNode>()
    private var anchor: String? = null

    val active get() = items.isNotEmpty()
    val count get() = items.size
    val nodes: List<FileNode> get() = items.values.toList()

    operator fun contains(key: String) = key in items

    fun toggle(node: FileNode) {
        if (items.remove(node.key) == null) {
            items[node.key] = node
            anchor = node.key
        }
    }

    /** A second long press extends the selection from the last ticked item to this one. */
    fun longPress(node: FileNode, visible: List<FileNode>) {
        val from = visible.indexOfFirst { it.key == anchor }
        val to = visible.indexOfFirst { it.key == node.key }
        if (active && from >= 0 && to >= 0 && node.key !in items) {
            visible.subList(minOf(from, to), maxOf(from, to) + 1).forEach { items[it.key] = it }
            anchor = node.key
        } else {
            toggle(node)
        }
    }

    fun selectAll(visible: List<FileNode>) = visible.forEach { items[it.key] = it }

    fun invert(visible: List<FileNode>) {
        val next = visible.filter { it.key !in items }
        items.clear()
        next.forEach { items[it.key] = it }
    }

    fun clear() {
        items.clear()
        anchor = null
    }

    /** Forgets files that no longer exist after a refresh. */
    fun retain(visible: List<FileNode>) {
        if (!active) return
        val keys = visible.mapTo(HashSet()) { it.key }
        items.keys.filter { it !in keys }.forEach(items::remove)
    }
}

@Composable
fun rememberSelection() = remember { SelectionState() }

@Composable
fun SelectionTopBar(selection: SelectionState, visible: List<FileNode>, actions: FileActionsViewModel) {
    BackHandler { selection.clear() }
    val context = LocalContext.current
    var stats by remember { mutableStateOf<FolderStats?>(null) }
    val nodes = selection.nodes
    // Folder contents are counted in the background; files are summed instantly.
    LaunchedEffect(nodes) {
        stats = FolderStats(bytes = nodes.sumOf { it.size }, finished = nodes.none { it.isDirectory })
        if (nodes.any { it.isDirectory }) {
            delay(300)
            actions.folderStats(nodes).collect { stats = it }
        }
    }
    val size = stats?.takeIf { it.bytes > 0 }?.let { Formats.size(context, it.bytes) + if (it.finished) "" else "…" }
    PdTopBar(
        title = stringResource(R.string.selected_count, Formats.number(context, selection.count)),
        subtitle = size,
        navigation = { PdIconButton(PdIcons.Close, stringResource(R.string.action_cancel), selection::clear) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        actions = {
            PdIconButton(PdIcons.SelectAll, stringResource(R.string.action_select_all), { selection.selectAll(visible) })
            PdIconButton(PdIcons.Invert, stringResource(R.string.action_invert), { selection.invert(visible) })
        },
    )
}

@Composable
private fun BarAction(icon: ImageVector, label: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val color = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
        danger -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        Modifier.clip(MaterialTheme.shapes.small).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = color)
        Text(label, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SelectionBottomBar(selection: SelectionState, actions: FileActionsViewModel) {
    var more by remember { mutableStateOf(false) }
    val nodes = selection.nodes
    val writable = nodes.all { it.canWrite }
    fun act(block: () -> Unit) {
        block()
        selection.clear()
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), Arrangement.SpaceEvenly) {
            BarAction(PdIcons.Copy, stringResource(R.string.action_copy)) { act { actions.pickUp(nodes, cut = false) } }
            BarAction(PdIcons.Cut, stringResource(R.string.action_cut), writable) { act { actions.pickUp(nodes, cut = true) } }
            BarAction(PdIcons.Share, stringResource(R.string.action_share), nodes.any { !it.isDirectory }) { act { actions.share(nodes) } }
            BarAction(PdIcons.Trash, stringResource(R.string.action_delete), danger = true) { act { actions.delete(nodes) } }
            Column {
                BarAction(PdIcons.More, stringResource(R.string.action_more_short)) { more = true }
                DropdownMenu(more, { more = false }) {
                    @Composable
                    fun item(label: Int, icon: ImageVector, enabled: Boolean = true, action: () -> Unit) = DropdownMenuItem(
                        { Text(stringResource(label)) }, { more = false; act(action) },
                        leadingIcon = { Icon(icon, null, Modifier.size(20.dp)) }, enabled = enabled,
                    )
                    item(R.string.action_move, PdIcons.Move, writable) { actions.show(ActionDialog.PickFolder(nodes, Purpose.MOVE)) }
                    if (nodes.size == 1) {
                        item(R.string.action_rename, PdIcons.Rename, writable) { actions.show(ActionDialog.Rename(nodes.first())) }
                    } else {
                        item(R.string.action_batch_rename, PdIcons.Rename, writable) { actions.batchRename(nodes) }
                    }
                    item(R.string.action_duplicate, PdIcons.Duplicate, writable) { actions.duplicate(nodes) }
                    item(R.string.action_compress, PdIcons.Archive, writable) { actions.show(ActionDialog.Compress(nodes)) }
                    if (nodes.all { it.type == FileType.ARCHIVE }) item(R.string.action_extract, PdIcons.OpenWith, writable) { actions.extract(nodes) }
                    if (nodes.all { it.isDirectory }) item(R.string.action_folder_look, PdIcons.Palette) { actions.show(ActionDialog.FolderLook(nodes)) }
                    item(R.string.action_favorite_toggle, PdIcons.Star) { actions.toggleFavorite(nodes) }
                    item(R.string.action_tags, PdIcons.Tag) { actions.show(ActionDialog.Tags(nodes)) }
                    item(R.string.action_to_vault, PdIcons.Shield, nodes.any { !it.isDirectory }) { actions.moveToVault(nodes) }
                    item(R.string.action_properties, PdIcons.Info) { actions.show(ActionDialog.Properties(nodes)) }
                    item(R.string.action_delete_forever, PdIcons.TrashForever, writable) { actions.askDeleteForever(nodes) }
                }
            }
        }
    }
}

/** Shown on every main screen while copied or cut files wait to be pasted. */
@Composable
fun PasteBar(actions: FileActionsViewModel, clip: ClipContent?, onPaste: (() -> Unit)?, modifier: Modifier = Modifier) {
    AnimatedVisibility(clip != null, modifier, enter = expandVertically(), exit = shrinkVertically()) {
        val content = clip ?: return@AnimatedVisibility
        val context = LocalContext.current
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (content.cut) PdIcons.Cut else PdIcons.Copy, null, Modifier.size(20.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp).clickable { actions.show(ActionDialog.ClipContents(content.nodes)) }) {
                    Text(
                        stringResource(if (content.cut) R.string.clip_cut else R.string.clip_copied, Formats.number(context, content.nodes.size)),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(stringResource(R.string.clip_from, content.sourceLabel), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                }
                if (onPaste != null) {
                    Button(onPaste, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_paste_here)) }
                }
                PdIconButton(PdIcons.Close, stringResource(R.string.action_cancel), actions::clearClip)
            }
        }
    }
}
