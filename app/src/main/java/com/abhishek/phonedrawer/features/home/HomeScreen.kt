package com.abhishek.phonedrawer.features.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.datastore.ViewMode
import com.abhishek.phonedrawer.core.designsystem.Banner
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdTopBar
import com.abhishek.phonedrawer.core.designsystem.SectionHeader
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.TintedIcon
import com.abhishek.phonedrawer.core.designsystem.pressScale
import com.abhishek.phonedrawer.core.designsystem.rememberHaptic
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.permissions.AccessLevel
import com.abhishek.phonedrawer.core.permissions.StorageAccess
import com.abhishek.phonedrawer.data.files.LibraryRepository
import com.abhishek.phonedrawer.data.media.MediaRepository
import com.abhishek.phonedrawer.features.common.ActionDialog
import com.abhishek.phonedrawer.features.common.CollectionLayout
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.FileCollection
import com.abhishek.phonedrawer.features.common.FileItemCallbacks
import com.abhishek.phonedrawer.features.common.PasteBar
import com.abhishek.phonedrawer.features.common.SelectionBottomBar
import com.abhishek.phonedrawer.features.common.SelectionState
import com.abhishek.phonedrawer.features.common.SelectionTopBar
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val media: MediaRepository,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    access: StorageAccess,
) : ViewModel() {
    private val _counts = MutableStateFlow<Map<QuickCategory, Int>>(emptyMap())
    val counts = _counts.asStateFlow()

    /** Null while the first page is loading. */
    private val _recent = MutableStateFlow<List<FileNode>?>(null)
    val recent = _recent.asStateFlow()

    val selection = SelectionState()
    val listState = LazyListState()
    val gridState = LazyGridState()

    init {
        // Refreshed only when Android reports a change, never just because Home becomes visible.
        val changed = combine(access.level, media.changes().debounce(800).onStart { emit(Unit) }) { level, _ -> level }
        viewModelScope.launch {
            changed.collectLatest { level ->
                if (level == AccessLevel.NONE) {
                    _recent.value = emptyList()
                    _counts.value = emptyMap()
                    return@collectLatest
                }
                val files = runCatching { media.page(QuickCategory.RECENT, 0, RECENT_LIMIT) }.getOrDefault(emptyList())
                selection.retain(files)
                _recent.value = files
            }
        }
        viewModelScope.launch {
            val wanted = settings.settings.map { if (it.quickAccessCounts) it.quickAccess else emptyList() }.distinctUntilChanged()
            combine(changed, wanted) { level, categories -> level to categories }.collectLatest { (level, categories) ->
                if (level == AccessLevel.NONE) return@collectLatest
                for (category in categories) {
                    if (category in local) continue
                    if (level != AccessLevel.FULL && category.needsFullAccess) continue
                    runCatching { media.count(category) }.onSuccess { count -> _counts.update { it + (category to count) } }
                }
            }
        }
        viewModelScope.launch { library.favorites.collect { list -> _counts.update { it + (QuickCategory.FAVORITES to list.size) } } }
    }

    fun setGrid(grid: Boolean) {
        viewModelScope.launch { settings.update { it.copy(recentGrid = grid) } }
    }

    private companion object {
        const val RECENT_LIMIT = 80
        val local = setOf(QuickCategory.FAVORITES, QuickCategory.VAULT, QuickCategory.RECYCLE_BIN)
    }
}

@Composable
fun HomeScreen(
    model: HomeViewModel,
    actions: FileActionsViewModel,
    access: AccessLevel,
    onMenu: (() -> Unit)?,
    onNavigate: (Route) -> Unit,
    onRequestAccess: () -> Unit,
) {
    val settings = LocalAppSettings.current
    val counts by model.counts.collectAsStateWithLifecycle()
    val recent by model.recent.collectAsStateWithLifecycle()
    val clip by actions.clip.collectAsStateWithLifecycle()
    val selection = model.selection
    val haptic = rememberHaptic()
    var menu by remember { mutableStateOf(false) }
    val files = if (settings.showRecentFiles) recent.orEmpty() else emptyList()

    Column(Modifier.fillMaxSize()) {
        if (selection.active) {
            SelectionTopBar(selection, files, actions)
        } else {
            PdTopBar(
                title = stringResource(R.string.app_name),
                navigation = { if (onMenu != null) PdIconButton(PdIcons.Menu, stringResource(R.string.action_menu), onMenu) },
                actions = {
                    PdIconButton(PdIcons.Search, stringResource(R.string.action_search), { onNavigate(Route.Search()) })
                    PdIconButton(PdIcons.More, stringResource(R.string.action_more), { menu = true })
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.quick_edit)) }, { menu = false; onNavigate(Route.QuickAccessEditor) })
                        DropdownMenuItem({ Text(stringResource(if (settings.recentGrid) R.string.recent_as_list else R.string.recent_as_grid)) }, { menu = false; model.setGrid(!settings.recentGrid) })
                        DropdownMenuItem({ Text(stringResource(R.string.settings_title)) }, { menu = false; onNavigate(Route.Settings()) })
                    }
                },
            )
        }
        FileCollection(
            nodes = files,
            layout = CollectionLayout(if (settings.recentGrid) ViewMode.GRID else ViewMode.LIST, settings.gridColumns, groupByDate = true, showLocation = true, useAdded = true),
            selection = selection,
            callbacks = FileItemCallbacks(
                onClick = { if (selection.active) selection.toggle(it) else actions.open(it, files) },
                onLongClick = { haptic(); selection.longPress(it, files) },
                onMenu = { actions.show(ActionDialog.Menu(it, inExplorer = false)) },
            ),
            modifier = Modifier.weight(1f), listState = model.listState, gridState = model.gridState,
            header = {
                Column {
                    if (access != AccessLevel.FULL) {
                        Banner(
                            stringResource(if (access == AccessLevel.NONE) R.string.access_none_hint else R.string.access_limited_hint),
                            Modifier.padding(horizontal = Space.lg, vertical = Space.sm), PdIcons.Lock, stringResource(R.string.access_allow), onRequestAccess,
                        )
                    }
                    SectionHeader(stringResource(R.string.quick_title)) {
                        PdIconButton(PdIcons.Sliders, stringResource(R.string.quick_edit), { onNavigate(Route.QuickAccessEditor) }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    QuickAccessGrid(settings.quickAccess, if (settings.quickAccessCounts) counts else emptyMap(), settings.quickAccessCompact) { onNavigate(it.route) }
                    if (settings.showRecentFiles) {
                        SectionHeader(stringResource(R.string.recent_title), Modifier.padding(top = Space.sm)) {
                            TextButton({ onNavigate(Route.Category(QuickCategory.RECENT)) }) { Text(stringResource(R.string.action_view_all)) }
                        }
                        when {
                            recent == null -> LoadingState(Modifier.height(180.dp))
                            files.isEmpty() -> EmptyState(
                                PdIcons.Clock, stringResource(R.string.recent_empty), Modifier.height(300.dp),
                                message = stringResource(if (access == AccessLevel.NONE) R.string.recent_empty_no_access else R.string.recent_empty_hint),
                            )
                        }
                    }
                }
            },
        )
        if (selection.active) SelectionBottomBar(selection, actions) else PasteBar(actions, clip, onPaste = null)
    }
}

/** Four columns on phones; more where there is room for them. */
@Composable
fun QuickAccessGrid(categories: List<QuickCategory>, counts: Map<QuickCategory, Int>, compact: Boolean, onOpen: (QuickCategory) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Space.sm)) {
        val columns = (maxWidth / 88.dp).toInt().coerceIn(4, 8)
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else Space.xs)) {
            categories.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { category -> QuickAccessCell(category, counts[category], compact, Modifier.weight(1f)) { onOpen(category) } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun QuickAccessCell(category: QuickCategory, count: Int?, compact: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Column(
        modifier.scale(pressScale(source)).clip(MaterialTheme.shapes.medium).clickable(source, ripple(), role = Role.Button, onClick = onClick)
            .padding(vertical = if (compact) 6.dp else 10.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TintedIcon(category.icon, category.color, container = if (compact) 44.dp else 54.dp, glyph = if (compact) 24.dp else 28.dp)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(category.label), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (count != null && !compact) {
            Text(Formats.number(LocalContext.current, count), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
