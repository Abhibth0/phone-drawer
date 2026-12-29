package com.abhishek.phonedrawer.features.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.database.SavedSearchEntity
import com.abhishek.phonedrawer.core.database.SearchDao
import com.abhishek.phonedrawer.core.database.SearchHistoryEntity
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.InputDialog
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.PdTopBar
import com.abhishek.phonedrawer.core.designsystem.SectionHeader
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.SwitchRow
import com.abhishek.phonedrawer.core.designsystem.rememberHaptic
import com.abhishek.phonedrawer.core.filesystem.FileFilter
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.core.permissions.StorageAccess
import com.abhishek.phonedrawer.data.files.FileOperations
import com.abhishek.phonedrawer.data.media.MediaRepository
import com.abhishek.phonedrawer.data.search.IndexRepository
import com.abhishek.phonedrawer.domain.search.NameMatcher
import com.abhishek.phonedrawer.domain.search.SearchSpec
import com.abhishek.phonedrawer.features.common.ActionDialog
import com.abhishek.phonedrawer.features.common.CollectionLayout
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.FileCollection
import com.abhishek.phonedrawer.features.common.FileItemCallbacks
import com.abhishek.phonedrawer.features.common.SelectionBottomBar
import com.abhishek.phonedrawer.features.common.SelectionState
import com.abhishek.phonedrawer.features.common.SelectionTopBar
import com.abhishek.phonedrawer.features.common.SheetTitle
import com.abhishek.phonedrawer.features.common.label
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SearchState(
    val spec: SearchSpec = SearchSpec(),
    val results: List<FileNode>? = null,
    val running: Boolean = false,
    /** Files looked at so far during a live scan; 0 when the index answered. */
    val scanned: Int = 0,
    val badPattern: Boolean = false,
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val index: IndexRepository,
    private val dao: SearchDao,
    private val gateway: StorageGateway,
    private val operations: FileOperations,
    private val media: MediaRepository,
    private val volumes: VolumeRepository,
    private val access: StorageAccess,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
) : ViewModel() {
    val startFolder = handle.toRoute<Route.Search>().folder
    private val _state = MutableStateFlow(SearchState(SearchSpec(folder = startFolder)))
    val state = _state.asStateFlow()
    val history = dao.history()
    val saved = dao.savedSearches()
    val selection = SelectionState()
    private var job: Job? = null

    init {
        viewModelScope.launch { if (access.hasFullAccess && index.isEmpty()) index.rebuild() }
    }

    fun update(spec: SearchSpec, immediate: Boolean = false) {
        _state.update { it.copy(spec = spec, badPattern = false) }
        job?.cancel()
        selection.clear()
        if (spec.isEmpty) {
            _state.update { it.copy(results = null, running = false, scanned = 0) }
            return
        }
        job = viewModelScope.launch {
            if (!immediate) delay(220)
            search(spec)
        }
    }

    fun cancel() {
        job?.cancel()
        _state.update { it.copy(running = false) }
    }

    private suspend fun search(spec: SearchSpec) {
        val matcher = NameMatcher.of(spec)
        if (matcher == null) {
            _state.update { it.copy(badPattern = true, results = emptyList(), running = false) }
            return
        }
        _state.update { it.copy(running = true, scanned = 0) }
        try {
            val indexed = access.hasFullAccess && settings.current().searchIndexing && !index.status.value.running && !index.isEmpty()
            when {
                indexed -> {
                    val byName = index.search(spec, if (spec.regex || spec.caseSensitive) 50_000 else LIMIT)
                    val hits = withContext(dispatchers.default) { byName.filter { matcher.matches(it, spec) }.take(LIMIT) }
                    _state.update { it.copy(results = hits) }
                    if (spec.inContent && spec.query.isNotBlank()) {
                        val known = hits.mapTo(HashSet()) { it.key }
                        val paths = index.searchContent(spec.query).filter { it !in known && (spec.folder == null || it.startsWith(spec.folder + "/")) }
                        val more = operations.stats(paths.map { StorageRef.Local(it) }).filter { spec.filter.matches(it) }
                        _state.update { it.copy(results = hits + more) }
                    }
                }
                access.hasFullAccess -> scan(spec, matcher)
                else -> {
                    val hits = media.search(spec.query.takeIf { !spec.regex }.orEmpty(), 5_000).filter { matcher.matches(it, spec.copy(folder = null)) }
                    _state.update { it.copy(results = hits.take(LIMIT)) }
                }
            }
            _state.update { it.copy(running = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(running = false, results = it.results ?: emptyList()) }
        }
    }

    /** Walks the storage directly while the index is missing, being built or switched off. */
    private suspend fun scan(spec: SearchSpec, matcher: NameMatcher) = withContext(dispatchers.io) {
        val hits = ArrayList<FileNode>()
        var scanned = 0
        var last = 0L
        val context = currentCoroutineContext()
        _state.update { it.copy(results = emptyList()) }
        for (root in spec.folder?.let(::listOf) ?: volumes.volumeRoots()) {
            gateway.walk(gateway.stat(StorageRef.Local(root)) ?: continue) { node ->
                context.ensureActive()
                scanned++
                if (node.key != root && matcher.matches(node, spec)) hits += node
                val now = System.nanoTime()
                if (now - last > 200_000_000) {
                    last = now
                    _state.update { it.copy(results = hits.toList(), scanned = scanned) }
                }
                hits.size < LIMIT && (!node.isHidden || spec.filter.includeHidden) && (spec.recursive || node.key == root)
            }
        }
        _state.update { it.copy(results = hits, scanned = scanned) }
    }

    /** Only deliberate searches enter the history, not every intermediate keystroke. */
    fun remember() {
        val query = _state.value.spec.query.trim()
        if (query.isEmpty()) return
        viewModelScope.launch { if (settings.current().searchHistory) dao.addHistory(SearchHistoryEntity(query, System.currentTimeMillis())) }
    }

    fun removeHistory(query: String) {
        viewModelScope.launch { dao.removeHistory(query) }
    }

    fun save(name: String) {
        viewModelScope.launch { dao.saveSearch(SavedSearchEntity(name = name.trim(), spec = SettingsRepository.json.encodeToString(_state.value.spec))) }
    }

    fun deleteSaved(id: Long) {
        viewModelScope.launch { dao.deleteSavedSearch(id) }
    }

    fun open(search: SavedSearchEntity) {
        runCatching { SettingsRepository.json.decodeFromString<SearchSpec>(search.spec) }.onSuccess { update(it, immediate = true) }
    }

    private companion object {
        const val LIMIT = 2_000
    }
}

@Composable
fun SearchScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: SearchViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val history by model.history.collectAsStateWithLifecycle(emptyList())
    val saved by model.saved.collectAsStateWithLifecycle(emptyList())
    val context = LocalContext.current
    val selection = model.selection
    val haptic = rememberHaptic()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var filters by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val spec = state.spec
    LaunchedEffect(Unit) { if (spec.query.isEmpty()) runCatching { focus.requestFocus() } }

    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            if (selection.active) SelectionTopBar(selection, state.results.orEmpty(), actions) else PdTopBar(
                stringResource(R.string.action_search), onBack = onBack,
                actions = { if (!spec.isEmpty) PdIconButton(PdIcons.Bookmark, stringResource(R.string.search_save), { saving = true }) },
            )
            OutlinedTextField(
                spec.query, { model.update(spec.copy(query = it)) },
                Modifier.fillMaxWidth().padding(horizontal = Space.lg).focusRequester(focus),
                placeholder = { Text(stringResource(R.string.search_hint)) }, singleLine = true, shape = MaterialTheme.shapes.medium,
                leadingIcon = { Icon(PdIcons.Search, null) }, isError = state.badPattern,
                supportingText = if (state.badPattern) ({ Text(stringResource(R.string.search_bad_pattern)) }) else null,
                trailingIcon = { if (spec.query.isNotEmpty()) PdIconButton(PdIcons.Close, stringResource(R.string.action_clear), { model.update(spec.copy(query = "")) }) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { model.remember(); focusManager.clearFocus() }),
            )
            FlowRow(Modifier.padding(horizontal = Space.lg), Arrangement.spacedBy(Space.sm)) {
                FilterChip(spec.filter.isActive, { filters = true }, { Text(stringResource(R.string.search_filters)) }, leadingIcon = { Icon(PdIcons.Filter, null, Modifier.size(18.dp)) })
                model.startFolder?.let { folder ->
                    FilterChip(spec.folder != null, { model.update(spec.copy(folder = if (spec.folder == null) folder else null), true) }, { Text(stringResource(R.string.search_in, folder.substringAfterLast('/'))) })
                    if (spec.folder != null) FilterChip(spec.recursive, { model.update(spec.copy(recursive = !spec.recursive), true) }, { Text(stringResource(R.string.search_subfolders)) })
                }
                FilterChip(spec.inContent, { model.update(spec.copy(inContent = !spec.inContent), true) }, { Text(stringResource(R.string.search_content)) })
            }
            if (state.running) {
                Row(Modifier.fillMaxWidth().padding(start = Space.lg), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (state.scanned > 0) Text(stringResource(R.string.search_scanned, Formats.number(context, state.scanned)), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(model::cancel) { Text(stringResource(R.string.action_cancel)) }
                }
            }
            val results = state.results
            Column(Modifier.weight(1f)) {
                when {
                    results == null -> LazyColumn {
                        if (saved.isNotEmpty()) item { SectionHeader(stringResource(R.string.search_saved)) }
                        items(saved, key = { it.id }) { s ->
                            ActionRow(s.name, { model.open(s) }, icon = PdIcons.Bookmark) { PdIconButton(PdIcons.Close, stringResource(R.string.action_remove), { model.deleteSaved(s.id) }) }
                        }
                        if (history.isNotEmpty()) item { SectionHeader(stringResource(R.string.search_recent)) }
                        items(history, key = { it.query }) { h ->
                            ActionRow(h.query, { model.update(spec.copy(query = h.query), true) }, icon = PdIcons.History) { PdIconButton(PdIcons.Close, stringResource(R.string.action_remove), { model.removeHistory(h.query) }) }
                        }
                    }
                    results.isEmpty() && !state.running -> EmptyState(PdIcons.Search, stringResource(R.string.search_no_results), message = stringResource(R.string.search_no_results_hint))
                    else -> {
                        if (results.isNotEmpty()) Text(pluralStringResource(R.plurals.search_results, results.size, results.size), Modifier.padding(horizontal = Space.lg, vertical = Space.xs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FileCollection(
                            results, CollectionLayout(showLocation = true), selection,
                            FileItemCallbacks(
                                onClick = { if (selection.active) selection.toggle(it) else { model.remember(); actions.open(it, results) } },
                                onLongClick = { haptic(); selection.longPress(it, results) },
                                onMenu = { actions.show(ActionDialog.Menu(it, inExplorer = false)) },
                            ),
                        )
                    }
                }
            }
            if (selection.active) SelectionBottomBar(selection, actions)
        }
    }
    if (filters) SearchFilterSheet(spec, { model.update(it, true) }) { filters = false }
    if (saving) InputDialog(stringResource(R.string.search_save), spec.query, stringResource(R.string.action_save), { model.save(it); saving = false }, { saving = false }, validate = { if (it.isBlank()) stringResource(R.string.name_empty) else null })
}

private val sizeSteps = listOf(null, 1_000_000L, 10_000_000L, 100_000_000L, 1_000_000_000L)
private val dayMillis = 86_400_000L

@Composable
private fun SearchFilterSheet(spec: SearchSpec, onChange: (SearchSpec) -> Unit, onDismiss: () -> Unit) {
    val f = spec.filter
    val context = LocalContext.current
    fun set(filter: FileFilter) = onChange(spec.copy(filter = filter))
    var extensions by remember { mutableStateOf(f.extensions.joinToString(", ")) }
    PdSheet(onDismiss) {
        SheetTitle(stringResource(R.string.search_filters))
        val row = Modifier.padding(horizontal = Space.xl)
        Text(stringResource(R.string.filter_type), row, style = MaterialTheme.typography.titleSmall)
        FlowRow(row, Arrangement.spacedBy(Space.sm)) {
            FileType.entries.filter { it != FileType.FOLDER && it != FileType.OTHER }.forEach { type ->
                FilterChip(type in f.types, { set(f.copy(types = if (type in f.types) f.types - type else f.types + type)) }, { Text(stringResource(type.label)) })
            }
        }
        Text(stringResource(R.string.filter_min_size), row, style = MaterialTheme.typography.titleSmall)
        FlowRow(row, Arrangement.spacedBy(Space.sm)) {
            sizeSteps.forEach { step -> FilterChip(f.minSize == step, { set(f.copy(minSize = step)) }, { Text(step?.let { "> " + Formats.size(context, it) } ?: stringResource(R.string.filter_any)) }) }
        }
        Text(stringResource(R.string.filter_max_size), row, style = MaterialTheme.typography.titleSmall)
        FlowRow(row, Arrangement.spacedBy(Space.sm)) {
            sizeSteps.forEach { step -> FilterChip(f.maxSize == step, { set(f.copy(maxSize = step)) }, { Text(step?.let { "< " + Formats.size(context, it) } ?: stringResource(R.string.filter_any)) }) }
        }
        Text(stringResource(R.string.filter_date), row, style = MaterialTheme.typography.titleSmall)
        val now = remember { System.currentTimeMillis() }
        FlowRow(row, Arrangement.spacedBy(Space.sm)) {
            listOf(R.string.filter_any to null, R.string.filter_day to 1, R.string.filter_week to 7, R.string.filter_month to 30, R.string.filter_year to 365).forEach { (label, days) ->
                val after = days?.let { now - it * dayMillis }
                val chosen = if (after == null) f.modifiedAfter == null else f.modifiedAfter?.let { kotlin.math.abs(it - after) < dayMillis / 2 } == true
                FilterChip(chosen, { set(f.copy(modifiedAfter = after, modifiedBefore = null)) }, { Text(stringResource(label)) })
            }
            val older = now - 365 * dayMillis
            FilterChip(f.modifiedBefore != null, { set(f.copy(modifiedAfter = null, modifiedBefore = older)) }, { Text(stringResource(R.string.filter_older_year)) })
        }
        OutlinedTextField(
            extensions,
            { text ->
                extensions = text
                set(f.copy(extensions = text.split(',', ' ').map { it.trim().trimStart('.').lowercase() }.filter { it.isNotEmpty() }.toSet()))
            },
            Modifier.fillMaxWidth().padding(horizontal = Space.xl), label = { Text(stringResource(R.string.filter_extensions)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        )
        SwitchRow(stringResource(R.string.filter_folders_only), f.foldersOnly, { set(f.copy(foldersOnly = it)) })
        SwitchRow(stringResource(R.string.setting_show_hidden), f.includeHidden, { set(f.copy(includeHidden = it)) })
        SwitchRow(stringResource(R.string.search_match_case), spec.caseSensitive, { onChange(spec.copy(caseSensitive = it)) })
        SwitchRow(stringResource(R.string.search_regex), spec.regex, { onChange(spec.copy(regex = it)) })
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.xl), Arrangement.SpaceBetween) {
            TextButton({ extensions = ""; onChange(spec.copy(filter = FileFilter(), caseSensitive = false, regex = false)) }) { Text(stringResource(R.string.action_reset)) }
            Button(onDismiss, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_done)) }
        }
    }
}
