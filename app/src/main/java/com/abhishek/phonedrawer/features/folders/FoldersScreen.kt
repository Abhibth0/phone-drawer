package com.abhishek.phonedrawer.features.folders

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.datastore.ViewMode
import com.abhishek.phonedrawer.features.common.SheetTitle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.designsystem.Banner
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.InputDialog
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.LocalMotion
import com.abhishek.phonedrawer.core.designsystem.Meter
import com.abhishek.phonedrawer.core.designsystem.Motion
import com.abhishek.phonedrawer.core.designsystem.PdCard
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdTopBar
import com.abhishek.phonedrawer.core.designsystem.SectionHeader
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.ThinDivider
import com.abhishek.phonedrawer.core.designsystem.TintedIcon
import com.abhishek.phonedrawer.core.designsystem.rememberHaptic
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.StorageVolumeInfo
import com.abhishek.phonedrawer.core.filesystem.VolumeType
import com.abhishek.phonedrawer.core.permissions.AccessLevel
import com.abhishek.phonedrawer.features.common.ActionDialog
import com.abhishek.phonedrawer.features.common.CollectionLayout
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.FileCollection
import com.abhishek.phonedrawer.features.common.FileItemCallbacks
import com.abhishek.phonedrawer.features.common.PasteBar
import com.abhishek.phonedrawer.features.common.SelectionBottomBar
import com.abhishek.phonedrawer.features.common.SelectionTopBar
import com.abhishek.phonedrawer.features.common.StyledFolderIcon
import com.abhishek.phonedrawer.features.common.TypeColors
import com.abhishek.phonedrawer.features.common.ViewOptionsSheet
import com.abhishek.phonedrawer.features.common.icon
import com.abhishek.phonedrawer.navigation.Route
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun FoldersScreen(
    model: FoldersViewModel,
    actions: FileActionsViewModel,
    access: AccessLevel,
    visible: Boolean,
    onMenu: (() -> Unit)?,
    onRequestAccess: () -> Unit,
    onNavigate: (Route) -> Unit,
) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val focused = ui.focused ?: return LoadingState()
    val state by focused.state.collectAsStateWithLifecycle()
    val clip by actions.clip.collectAsStateWithLifecycle()
    var viewSheet by remember { mutableStateOf(false) }
    var tabsOpen by remember { mutableStateOf(false) }
    val selection = focused.selection

    BackHandler(enabled = visible && state.stack.isNotEmpty() && !selection.active) {
        if (state.query != null) focused.setQuery(null) else focused.up()
    }

    Column(Modifier.fillMaxSize()) {
        if (selection.active) {
            SelectionTopBar(selection, state.visible, actions)
        } else {
            ExplorerTopBar(model, ui, focused, state, actions, onMenu, onNavigate, onView = { viewSheet = true }, onTabs = { tabsOpen = true })
        }
        if (ui.tabs.size > 1) TabStrip(ui, model)
        if (state.query != null) FolderFilterField(state.query.orEmpty(), focused::setQuery)

        BoxWithConstraints(Modifier.weight(1f)) {
            val width = maxWidth
            val height = maxHeight
            val second = ui.second
            val main = ui.main ?: focused
            val pane: @Composable (FolderController, Modifier) -> Unit = { controller, modifier ->
                val isSecond = controller === second
                Pane(
                    controller, model, actions, access, dual = second != null, active = controller === focused,
                    onFocus = { model.focusPane(isSecond) }, onRequestAccess = onRequestAccess, modifier = modifier,
                )
            }
            when {
                second == null -> pane(main, Modifier.fillMaxSize())
                width >= 560.dp || width > height -> Row(Modifier.fillMaxSize()) {
                    pane(main, Modifier.weight(ui.split).fillMaxHeight())
                    PaneDivider(horizontal = false, total = width.value) { model.setSplit(ui.split + it) }
                    pane(second, Modifier.weight(1 - ui.split).fillMaxHeight())
                }
                else -> Column(Modifier.fillMaxSize()) {
                    pane(main, Modifier.weight(ui.split).fillMaxWidth())
                    PaneDivider(horizontal = true, total = height.value) { model.setSplit(ui.split + it) }
                    pane(second, Modifier.weight(1 - ui.split).fillMaxWidth())
                }
            }
            if (!selection.active && state.current != null && state.error == null) {
                CreateButton(Modifier.align(Alignment.BottomEnd).padding(Space.lg)) { folder ->
                    state.current?.let { actions.show(ActionDialog.NewItem(it.ref, folder)) }
                }
            }
        }
        val target = state.current
        PasteBar(actions, clip, onPaste = if (target != null && state.error == null) ({ actions.paste(target.ref) }) else null)
        if (selection.active) {
            ui.other?.let { other -> PaneTransferBar(focused, other, actions) }
            SelectionBottomBar(selection, actions)
        }
    }

    if (viewSheet) {
        ViewOptionsSheet(
            state.view, focused::setView, { viewSheet = false },
            ownView = state.ownView.takeIf { state.current != null }, onOwnView = focused::setOwnView,
        )
    }
    if (tabsOpen) TabManager(ui, model) { tabsOpen = false }
}

@Composable
private fun ExplorerTopBar(
    model: FoldersViewModel,
    ui: ExplorerUi,
    focused: FolderController,
    state: FolderState,
    actions: FileActionsViewModel,
    onMenu: (() -> Unit)?,
    onNavigate: (Route) -> Unit,
    onView: () -> Unit,
    onTabs: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val settings = LocalAppSettings.current
    val current = state.current
    val count = state.entries?.size
    PdTopBar(
        title = current?.name ?: stringResource(R.string.tab_folders),
        subtitle = if (current != null && count != null) pluralStringResource(R.plurals.items, count, count) else null,
        navigation = {
            if (current != null) PdIconButton(PdIcons.Back, stringResource(R.string.action_up), { focused.up() })
            else if (onMenu != null) PdIconButton(PdIcons.Menu, stringResource(R.string.action_menu), onMenu)
        },
        actions = {
            PdIconButton(PdIcons.Search, stringResource(R.string.action_search), { onNavigate(Route.Search((current?.ref as? StorageRef.Local)?.path)) })
            if (current != null) PdIconButton(if (state.view.mode == ViewMode.GRID) PdIcons.Grid else PdIcons.ListView, stringResource(R.string.view_title), onView)
            Box {
                PdIconButton(PdIcons.More, stringResource(R.string.action_more), { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    @Composable
                    fun item(label: Int, icon: ImageVector, action: () -> Unit) = DropdownMenuItem(
                        { Text(stringResource(label)) }, { menu = false; action() }, leadingIcon = { Icon(icon, null, Modifier.size(20.dp)) },
                    )
                    if (current != null) {
                        item(R.string.action_select_all, PdIcons.SelectAll) { focused.selection.selectAll(state.visible) }
                        item(R.string.action_filter_here, PdIcons.Filter) { focused.setQuery("") }
                        item(R.string.action_refresh, PdIcons.Refresh) { focused.refresh() }
                    }
                    item(R.string.action_new_tab_here, PdIcons.Plus) { model.addTab(state.stack) }
                    item(R.string.action_tabs, PdIcons.Tabs, onTabs)
                    item(if (ui.second == null) R.string.action_dual_pane else R.string.action_single_pane, PdIcons.Panes) { model.toggleDualPane() }
                    if (ui.second != null) item(R.string.action_swap_panes, PdIcons.Swap) { model.swapPanes() }
                    DropdownMenuItem(
                        { Text(stringResource(R.string.setting_show_hidden)) }, { model.setShowHidden(!settings.showHidden) },
                        leadingIcon = { Checkbox(settings.showHidden, null, Modifier.size(20.dp)) },
                    )
                    if (current != null) {
                        val scope = rememberCoroutineScope()
                        val withNode: (suspend (FileNode) -> Unit) -> Unit = { block -> scope.launch { model.bookmarkNode(current.key)?.let { block(it) } } }
                        item(R.string.action_favorite_toggle, PdIcons.Star) { withNode { actions.toggleFavorite(listOf(it)) } }
                        item(R.string.action_folder_look, PdIcons.Palette) { withNode { actions.show(ActionDialog.FolderLook(listOf(it))) } }
                        item(R.string.action_properties, PdIcons.Info) { withNode { actions.show(ActionDialog.Properties(listOf(it))) } }
                    }
                }
            }
        },
    )
}

@Composable
private fun FolderFilterField(query: String, onChange: (String?) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    OutlinedTextField(
        query, onChange, Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.xs).focusRequester(focus), singleLine = true,
        placeholder = { Text(stringResource(R.string.filter_hint)) }, leadingIcon = { Icon(PdIcons.Filter, null) },
        trailingIcon = { PdIconButton(PdIcons.Close, stringResource(R.string.action_close), { onChange(null) }) }, shape = MaterialTheme.shapes.small,
    )
}

@Composable
private fun CreateButton(modifier: Modifier, onCreate: (folder: Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        FloatingActionButton({ open = true }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
            Icon(PdIcons.Plus, stringResource(R.string.action_create))
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.action_new_folder)) }, { open = false; onCreate(true) }, leadingIcon = { Icon(PdIcons.FolderPlus, null, Modifier.size(20.dp)) })
            DropdownMenuItem({ Text(stringResource(R.string.action_new_file)) }, { open = false; onCreate(false) }, leadingIcon = { Icon(PdIcons.FilePlus, null, Modifier.size(20.dp)) })
        }
    }
}

@Composable
private fun tabTitle(tab: FolderController): String {
    val state by tab.state.collectAsStateWithLifecycle()
    val custom by tab.title.collectAsStateWithLifecycle()
    return custom ?: state.current?.name ?: stringResource(R.string.tab_folders)
}

@Composable
private fun TabStrip(ui: ExplorerUi, model: FoldersViewModel) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.sm, vertical = Space.xs)) {
        ui.tabs.forEach { tab ->
            val active = tab.id == ui.activeId
            Row(
                Modifier.padding(end = Space.xs).clip(MaterialTheme.shapes.extraSmall)
                    .background(if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(role = Role.Tab) { model.selectTab(tab.id) }.heightIn(min = 40.dp).padding(start = Space.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tabTitle(tab), style = MaterialTheme.typography.labelLarge, maxLines = 1, color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                PdIconButton(PdIcons.Close, stringResource(R.string.action_close_tab), { model.closeTab(tab.id) }, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        PdIconButton(PdIcons.Plus, stringResource(R.string.action_new_tab_plain), { model.addTab() }, Modifier.size(40.dp))
    }
}

@Composable
private fun TabManager(ui: ExplorerUi, model: FoldersViewModel, onDismiss: () -> Unit) {
    var renaming by remember { mutableStateOf<FolderController?>(null) }
    PdSheet(onDismiss) {
        SheetTitle(stringResource(R.string.action_tabs), pluralStringResource(R.plurals.tabs_open, ui.tabs.size, ui.tabs.size))
        ui.tabs.forEach { tab ->
            val state by tab.state.collectAsStateWithLifecycle()
            ActionRow(
                tabTitle(tab), { model.selectTab(tab.id); onDismiss() }, icon = if (tab.id == ui.activeId) PdIcons.Check else PdIcons.Folder,
                summary = state.stack.joinToString(" › ") { it.name },
            ) {
                Row {
                    PdIconButton(PdIcons.Rename, stringResource(R.string.action_rename), { renaming = tab })
                    PdIconButton(PdIcons.Close, stringResource(R.string.action_close_tab), { model.closeTab(tab.id) }, enabled = ui.tabs.size > 1)
                }
            }
        }
        ThinDivider()
        ActionRow(stringResource(R.string.action_new_tab_plain), { model.addTab(); onDismiss() }, icon = PdIcons.Plus)
        ActionRow(stringResource(R.string.action_reopen_tab), { model.reopenTab(); onDismiss() }, icon = PdIcons.Restore, enabled = ui.canReopen)
    }
    renaming?.let { tab ->
        val currentTitle by tab.title.collectAsStateWithLifecycle()
        InputDialog(stringResource(R.string.rename_tab), currentTitle.orEmpty(), stringResource(R.string.action_save), { model.renameTab(tab.id, it); renaming = null }, { renaming = null }, message = stringResource(R.string.rename_tab_hint))
    }
}

@Composable
private fun PaneDivider(horizontal: Boolean, total: Float, onDrag: (Float) -> Unit) {
    val density = LocalDensity.current
    val callback by rememberUpdatedState(onDrag)
    val state = rememberDraggableState { delta -> callback(delta / density.density / total) }
    val label = stringResource(R.string.resize_panes)
    Box(
        (if (horizontal) Modifier.fillMaxWidth().height(20.dp) else Modifier.fillMaxHeight().width(20.dp))
            .draggable(state, if (horizontal) Orientation.Vertical else Orientation.Horizontal).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box((if (horizontal) Modifier.width(44.dp).height(4.dp) else Modifier.width(4.dp).height(44.dp)).background(MaterialTheme.colorScheme.outline, CircleShape))
    }
}

/** Copy and move straight into the folder shown in the other pane. */
@Composable
private fun PaneTransferBar(from: FolderController, to: FolderController, actions: FileActionsViewModel) {
    val target by to.state.collectAsStateWithLifecycle()
    val folder = target.current ?: return
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = Space.lg), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.pane_target, folder.name), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton({ actions.transferTo(from.selection.nodes, folder.ref, move = false); from.selection.clear() }) { Text(stringResource(R.string.action_copy)) }
        TextButton({ actions.transferTo(from.selection.nodes, folder.ref, move = true); from.selection.clear() }) { Text(stringResource(R.string.action_move_short)) }
    }
}

@Composable
private fun Pane(
    controller: FolderController,
    model: FoldersViewModel,
    actions: FileActionsViewModel,
    access: AccessLevel,
    dual: Boolean,
    active: Boolean,
    onFocus: () -> Unit,
    onRequestAccess: () -> Unit,
    modifier: Modifier,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val haptic = rememberHaptic()
    val motion = LocalMotion.current
    val focus by rememberUpdatedState(onFocus)
    var dropping by remember { mutableStateOf(false) }
    val currentFolder by rememberUpdatedState(state.current)
    val dropTarget = remember(controller) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val nodes = (event.toAndroidDragEvent().localState as? DraggedFiles)?.takeIf { it.source != controller.id }?.nodes ?: return false
                val target = currentFolder?.ref ?: return false
                actions.transferTo(nodes, target, move = false)
                return true
            }
            override fun onEntered(event: DragAndDropEvent) { dropping = true }
            override fun onExited(event: DragAndDropEvent) { dropping = false }
            override fun onEnded(event: DragAndDropEvent) { dropping = false }
        }
    }
    Column(
        modifier
            .then(
                if (!dual) Modifier else Modifier
                    // Any touch inside a pane makes it the active one, without swallowing the touch.
                    .pointerInput(controller) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); focus() } } }
                    .dragAndDropTarget({ it.toAndroidDragEvent().localState is DraggedFiles }, dropTarget)
                    .border(if (dropping) 2.dp else 1.dp, if (dropping || active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            ),
    ) {
        if (state.stack.isNotEmpty()) Breadcrumbs(state.stack, controller)
        AnimatedContent(
            state.current?.key, Modifier.weight(1f),
            transitionSpec = {
                if (!motion) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else (fadeIn(tween(Motion.STANDARD)) + slideInHorizontally(tween(Motion.STANDARD)) { it / 14 }) togetherWith fadeOut(tween(Motion.MICRO))
            },
            label = "folder",
        ) { key ->
            if (key == null) {
                StorageRoot(model, controller, actions, access, onRequestAccess)
            } else if (key == state.current?.key) {
                FolderContent(controller, state, key, actions, dual, haptic, access, onRequestAccess)
            } else {
                Spacer(Modifier.fillMaxSize())
            }
        }
    }
}

private data class DraggedFiles(val source: String, val nodes: List<FileNode>)

@Composable
private fun Breadcrumbs(stack: List<Crumb>, controller: FolderController) {
    val scroll = rememberScrollState()
    LaunchedEffect(stack.size, scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = Space.sm), verticalAlignment = Alignment.CenterVertically) {
        PdIconButton(PdIcons.Storage, stringResource(R.string.storage_locations), { controller.navigate(emptyList()) }, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        stack.forEachIndexed { i, crumb ->
            Icon(PdIcons.ChevronRight, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            val last = i == stack.lastIndex
            Text(
                crumb.name,
                Modifier.clip(MaterialTheme.shapes.extraSmall).clickable(enabled = !last, role = Role.Button) { controller.goTo(i) }.padding(horizontal = Space.sm, vertical = Space.md),
                style = MaterialTheme.typography.labelLarge, fontWeight = if (last) FontWeight.SemiBold else FontWeight.Normal,
                color = if (last) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary, maxLines = 1,
            )
        }
    }
}

@Composable
private fun FolderContent(
    controller: FolderController,
    state: FolderState,
    key: String,
    actions: FileActionsViewModel,
    dual: Boolean,
    haptic: () -> Unit,
    access: AccessLevel,
    onRequestAccess: () -> Unit,
) {
    val context = LocalContext.current
    val entries = state.entries
    val visible = remember(entries, state.query) { state.visible }
    val selection = controller.selection
    val listState = controller.listState(key)
    val gridState = controller.gridState(key)

    LaunchedEffect(state.highlight, entries != null) {
        val index = state.highlight?.let { h -> visible.indexOfFirst { it.key == h } } ?: -1
        if (index >= 0) {
            if (state.view.mode == ViewMode.GRID) gridState.scrollToItem(index) else listState.scrollToItem(index)
            delay(2_500)
            controller.clearHighlight()
        }
    }
    when {
        state.error != null -> {
            val needsAccess = state.error == ErrorKind.PERMISSION_DENIED && access != AccessLevel.FULL
            EmptyState(
                if (state.error == ErrorKind.STORAGE_DISCONNECTED) PdIcons.SdCard else PdIcons.Lock, ErrorText.of(context, state.error),
                actionLabel = stringResource(if (needsAccess) R.string.access_allow else R.string.action_retry), onAction = if (needsAccess) onRequestAccess else controller::refresh,
            )
        }
        entries == null -> LoadingState()
        else -> PullToRefreshBox(state.refreshing, controller::refresh, Modifier.fillMaxSize()) {
            if (visible.isEmpty()) {
                // Scrollable so that pull-to-refresh also works on an empty folder.
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        EmptyState(
                            if (state.query.isNullOrBlank()) PdIcons.Folder else PdIcons.Search,
                            stringResource(if (state.query.isNullOrBlank()) R.string.empty_folder else R.string.search_no_results), Modifier.fillParentMaxSize(),
                        )
                    }
                }
            } else {
                FileCollection(
                    visible, CollectionLayout(state.view.mode, state.view.columns), selection,
                    FileItemCallbacks(
                        onClick = { node ->
                            when {
                                selection.active -> selection.toggle(node)
                                node.isDirectory -> controller.open(node.ref, node.name)
                                else -> actions.open(node, visible)
                            }
                        },
                        onLongClick = { haptic(); selection.longPress(it, visible) },
                        onMenu = { actions.show(ActionDialog.Menu(it, inExplorer = true)) },
                    ),
                    highlight = state.highlight, listState = listState, gridState = gridState, contentPadding = PaddingValues(bottom = 88.dp),
                    onColumnsChange = { controller.setView(state.view.copy(columns = it)) },
                    itemModifier = { node ->
                        if (dual && node.key in selection) {
                            Modifier.dragAndDropSource { _ ->
                                DragAndDropTransferData(ClipData.newPlainText(null, node.name), localState = DraggedFiles(controller.id, selection.nodes))
                            }
                        } else {
                            Modifier
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun StorageRoot(model: FoldersViewModel, controller: FolderController, actions: FileActionsViewModel, access: AccessLevel, onRequestAccess: () -> Unit) {
    val volumes by model.volumes.collectAsStateWithLifecycle()
    val bookmarks by model.bookmarks.collectAsStateWithLifecycle(emptyList())
    val unsupported = stringResource(R.string.error_unsupported)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(model::addGrantedFolder) }
    DisposableEffect(Unit) { model.refreshVolumes(); onDispose { } }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        if (access != AccessLevel.FULL) {
            item { Banner(stringResource(R.string.access_folders_hint), Modifier.padding(horizontal = Space.lg, vertical = Space.sm), PdIcons.Lock, stringResource(R.string.access_allow), onRequestAccess) }
        }
        item { SectionHeader(stringResource(R.string.storage_locations)) }
        items(volumes.filter { it.root is StorageRef.Document || access == AccessLevel.FULL }, key = { it.id }) { volume ->
            VolumeCard(volume, onRemove = { model.removeGrantedFolder(volume.id) }) { controller.navigate(listOf(Crumb(volume.root.key, volume.name))) }
        }
        item {
            ActionRow(
                stringResource(R.string.storage_add_folder), { runCatching { picker.launch(null) }.onFailure { actions.message(unsupported) } },
                icon = PdIcons.FolderPlus, summary = stringResource(R.string.storage_add_folder_hint),
            )
        }
        if (bookmarks.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.storage_bookmarks)) }
            items(bookmarks, key = { "b" + it.key }) { bookmark ->
                Row(
                    Modifier.fillMaxWidth().clickable { model.openFolder(StorageRef.parse(bookmark.key), newTab = false, otherPane = false) }.heightIn(min = 56.dp).padding(horizontal = Space.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StyledFolderIcon(bookmark.key, Modifier.width(38.dp))
                    Column(Modifier.weight(1f).padding(start = Space.lg)) {
                        Text(bookmark.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(actions.displayPath(StorageRef.parse(bookmark.key)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                    }
                    if (bookmark.pinned) Icon(PdIcons.Pin, stringResource(R.string.action_pin), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun VolumeCard(volume: StorageVolumeInfo, onRemove: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    PdCard(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = 6.dp), onClick = if (volume.connected) onOpen else null) {
        Row(Modifier.padding(Space.lg), verticalAlignment = Alignment.CenterVertically) {
            TintedIcon(volume.type.icon, if (volume.type == VolumeType.INTERNAL) TypeColors.blue else TypeColors.teal, container = 44.dp, glyph = 24.dp)
            Column(Modifier.weight(1f).padding(start = Space.lg)) {
                Text(volume.name, style = MaterialTheme.typography.titleSmall)
                val type = stringResource(
                    when (volume.type) {
                        VolumeType.INTERNAL -> R.string.volume_type_internal
                        VolumeType.SD_CARD -> R.string.volume_type_sd
                        VolumeType.USB -> R.string.volume_type_usb
                        VolumeType.GRANTED_FOLDER -> R.string.volume_type_granted
                    },
                )
                val total = volume.totalBytes
                val free = volume.freeBytes
                val line = when {
                    !volume.connected -> stringResource(R.string.volume_disconnected)
                    total != null && free != null -> stringResource(R.string.volume_free_of, Formats.size(context, free), Formats.size(context, total))
                    free != null -> stringResource(R.string.volume_free, Formats.size(context, free))
                    else -> type
                }
                Text(if (line == type) line else "$type · $line", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (volume.readOnly) Text(stringResource(R.string.access_read_only), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (total != null) {
                    Spacer(Modifier.height(Space.sm))
                    Meter(volume.usedFraction, color = if (volume.usedFraction > 0.92f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
            }
            if (volume.type == VolumeType.GRANTED_FOLDER) PdIconButton(PdIcons.Close, stringResource(R.string.storage_forget), onRemove)
        }
    }
}
