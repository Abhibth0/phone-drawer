package com.abhishek.phonedrawer.features.collections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.datastore.ViewMode
import com.abhishek.phonedrawer.core.designsystem.Banner
import com.abhishek.phonedrawer.core.designsystem.ConfirmDialog
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdTopBar
import com.abhishek.phonedrawer.core.designsystem.rememberHaptic
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.SortKey
import com.abhishek.phonedrawer.core.filesystem.SortOrder
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.permissions.AccessLevel
import com.abhishek.phonedrawer.core.permissions.StorageAccess
import com.abhishek.phonedrawer.data.files.FileEvents
import com.abhishek.phonedrawer.data.files.FileOperations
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
import com.abhishek.phonedrawer.features.common.ViewOptions
import com.abhishek.phonedrawer.features.common.ViewOptionsSheet
import com.abhishek.phonedrawer.features.home.icon
import com.abhishek.phonedrawer.features.home.label
import com.abhishek.phonedrawer.features.home.needsFullAccess
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CategoryState(
    val nodes: List<FileNode>? = null,
    val total: Int? = null,
    val complete: Boolean = false,
    val error: ErrorKind? = null,
    val view: ViewOptions,
)

@HiltViewModel
class CategoryViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val media: MediaRepository,
    private val access: StorageAccess,
    settings: SettingsRepository,
) : ViewModel() {
    val category = handle.toRoute<Route.Category>().category
    private val visual = category in setOf(QuickCategory.IMAGES, QuickCategory.VIDEOS, QuickCategory.SCREENSHOTS, QuickCategory.CAMERA)
    private val _state = MutableStateFlow(
        CategoryState(
            view = ViewOptions(
                if (visual) ViewMode.GRID else ViewMode.LIST, settings.settings.value.gridColumns,
                if (category == QuickCategory.LARGE_FILES) SortOrder(SortKey.SIZE, true) else SortOrder(SortKey.DATE, true),
            ),
        ),
    )
    val state = _state.asStateFlow()
    val level = access.level
    val selection = SelectionState()
    private var loading: Job? = null

    init {
        viewModelScope.launch {
            combine(access.level, media.changes().debounce(700).onStart { emit(Unit) }) { _, _ -> }.collect { reload() }
        }
    }

    private fun reload() {
        loading?.cancel()
        loading = viewModelScope.launch {
            val wanted = (_state.value.nodes?.size ?: 0).coerceAtLeast(PAGE)
            runCatching { media.page(category, 0, wanted, _state.value.view.sort) to media.count(category) }
                .onSuccess { (page, total) ->
                    selection.retain(page)
                    _state.update { it.copy(nodes = page, total = total, complete = page.size < wanted, error = null) }
                }
                .onFailure { e -> if (e !is CancellationException) _state.update { it.copy(nodes = emptyList(), error = e.toErrorKind()) } }
        }
    }

    fun loadMore() {
        val current = _state.value
        val loaded = current.nodes ?: return
        if (current.complete || loading?.isActive == true) return
        loading = viewModelScope.launch {
            val page = runCatching { media.page(category, loaded.size, PAGE, current.view.sort) }.getOrDefault(emptyList())
            _state.update { s -> s.copy(nodes = (loaded + page).distinctBy { it.key }, complete = page.size < PAGE) }
        }
    }

    fun setView(options: ViewOptions) {
        val resort = options.sort != _state.value.view.sort
        _state.update { it.copy(view = options) }
        if (resort) reload()
    }

    private companion object {
        const val PAGE = 200
    }
}

@Composable
fun CategoryScreen(actions: FileActionsViewModel, onBack: () -> Unit, onRequestAccess: () -> Unit, model: CategoryViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val level by model.level.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf(false) }
    val category = model.category
    val context = LocalContext.current
    val blocked = level == AccessLevel.NONE || (level != AccessLevel.FULL && category.needsFullAccess)
    FileListScreen(
        title = stringResource(category.label), subtitle = state.total?.let { pluralStringResource(R.plurals.files, it, it) },
        nodes = if (blocked) emptyList() else state.nodes, selection = model.selection, actions = actions, onBack = onBack,
        layout = CollectionLayout(state.view.mode, state.view.columns, groupByDate = state.view.sort.key == SortKey.DATE && state.view.sort.descending, showLocation = true, useAdded = true),
        onEndReached = model::loadMore, onColumnsChange = { model.setView(state.view.copy(columns = it)) },
        toolbar = { PdIconButton(if (state.view.mode == ViewMode.GRID) PdIcons.Grid else PdIcons.ListView, stringResource(R.string.view_title), { sheet = true }) },
        empty = {
            val error = state.error
            when {
                blocked -> EmptyState(PdIcons.Lock, stringResource(R.string.access_needed_title), message = stringResource(R.string.access_category_hint), actionLabel = stringResource(R.string.access_allow), onAction = onRequestAccess)
                error != null -> EmptyState(PdIcons.Warning, ErrorText.of(context, error))
                else -> EmptyState(category.icon, stringResource(R.string.category_empty, stringResource(category.label)), message = stringResource(R.string.category_empty_hint))
            }
        },
    )
    if (sheet) ViewOptionsSheet(state.view, model::setView, { sheet = false }, folders = false)
}

/** Page around a [FileCollection]: top bar, selection mode, paste bar and empty state. */
@Composable
fun FileListScreen(
    title: String,
    nodes: List<FileNode>?,
    selection: SelectionState,
    actions: FileActionsViewModel,
    onBack: () -> Unit,
    layout: CollectionLayout,
    empty: @Composable () -> Unit,
    subtitle: String? = null,
    onEndReached: (() -> Unit)? = null,
    onColumnsChange: ((Int) -> Unit)? = null,
    toolbar: @Composable () -> Unit = {},
    header: (@Composable () -> Unit)? = null,
) {
    val haptic = rememberHaptic()
    val clip by actions.clip.collectAsStateWithLifecycle()
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            if (selection.active) SelectionTopBar(selection, nodes.orEmpty(), actions) else PdTopBar(title, subtitle, onBack, actions = { toolbar() })
            Column(Modifier.weight(1f)) {
                when {
                    nodes == null -> LoadingState()
                    nodes.isEmpty() -> {
                        header?.invoke()
                        empty()
                    }
                    else -> FileCollection(
                        nodes, layout, selection,
                        FileItemCallbacks(
                            onClick = { if (selection.active) selection.toggle(it) else actions.open(it, nodes) },
                            onLongClick = { haptic(); selection.longPress(it, nodes) },
                            onMenu = { actions.show(ActionDialog.Menu(it, inExplorer = false)) },
                        ),
                        onEndReached = onEndReached, onColumnsChange = onColumnsChange, header = header,
                    )
                }
            }
            if (selection.active) SelectionBottomBar(selection, actions) else PasteBar(actions, clip, onPaste = null)
        }
    }
}

@HiltViewModel
class LibraryListViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val operations: FileOperations,
    private val events: FileEvents,
) : ViewModel() {
    private val _favorites = MutableStateFlow<List<FileNode>?>(null)
    val favorites = _favorites.asStateFlow()

    /** Bookmarked items that are currently unreachable, for example on a removed card. */
    private val _missing = MutableStateFlow<List<String>>(emptyList())
    val missing = _missing.asStateFlow()

    private val _opened = MutableStateFlow<List<FileNode>?>(null)
    val opened = _opened.asStateFlow()

    val selection = SelectionState()

    init {
        // One immediate tick, then one after every burst of file changes.
        val ticks = flow {
            emit(Unit)
            events.changes.debounce(300).collect { emit(Unit) }
        }
        viewModelScope.launch {
            combine(library.favorites, ticks) { list, _ -> list }.collect { list ->
                val nodes = operations.stats(list.map { StorageRef.parse(it.key) })
                val found = nodes.mapTo(HashSet()) { it.key }
                _missing.value = list.map { it.key }.filter { it !in found }
                val pinned = list.filter { it.pinned }.mapTo(HashSet()) { it.key }
                _favorites.value = nodes.sortedWith(compareByDescending<FileNode> { it.key in pinned }.thenByDescending { it.isDirectory }.thenBy { it.name.lowercase() })
                selection.retain(nodes)
            }
        }
        viewModelScope.launch {
            combine(library.recentlyOpened(), ticks) { list, _ -> list }.collect { list ->
                val times = list.associate { it.key to it.openedAt }
                // addedAt carries the opening time here, so grouping by date works on it.
                _opened.value = operations.stats(list.map { StorageRef.parse(it.key) }).map { it.copy(addedAt = times[it.key]) }
            }
        }
    }

    fun forgetMissing() {
        viewModelScope.launch { library.removeFavoriteKeys(_missing.value) }
    }

    fun clearOpened() {
        viewModelScope.launch { library.clearOpened() }
    }
}

@Composable
fun FavoritesScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: LibraryListViewModel = hiltViewModel()) {
    val nodes by model.favorites.collectAsStateWithLifecycle()
    val missing by model.missing.collectAsStateWithLifecycle()
    FileListScreen(
        stringResource(R.string.cat_favorites), nodes, model.selection, actions, onBack, CollectionLayout(showLocation = true),
        header = if (missing.isEmpty()) null else ({
            Banner(
                pluralStringResource(R.plurals.favorites_missing, missing.size, missing.size), icon = PdIcons.Warning,
                actionLabel = stringResource(R.string.action_remove), onAction = model::forgetMissing,
            )
        }),
        empty = { EmptyState(PdIcons.Star, stringResource(R.string.favorites_empty), message = stringResource(R.string.favorites_empty_hint)) },
    )
}

@Composable
fun RecentlyOpenedScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: LibraryListViewModel = hiltViewModel()) {
    val nodes by model.opened.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    FileListScreen(
        stringResource(R.string.opened_title), nodes, model.selection, actions, onBack, CollectionLayout(groupByDate = true, showLocation = true, useAdded = true),
        toolbar = { if (!nodes.isNullOrEmpty()) TextButton({ confirm = true }) { Text(stringResource(R.string.action_clear)) } },
        empty = { EmptyState(PdIcons.History, stringResource(R.string.opened_empty), message = stringResource(R.string.opened_empty_hint)) },
    )
    if (confirm) {
        ConfirmDialog(stringResource(R.string.opened_clear_title), stringResource(R.string.opened_clear_message), stringResource(R.string.action_clear), { confirm = false; model.clearOpened() }, { confirm = false })
    }
}
