package com.abhishek.phonedrawer.features.folders

import android.os.Build
import android.os.FileObserver
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.Diagnostics
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.database.LibraryDao
import com.abhishek.phonedrawer.core.database.ViewPreferenceEntity
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.datastore.ViewMode
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileSorting
import com.abhishek.phonedrawer.core.filesystem.SortKey
import com.abhishek.phonedrawer.core.filesystem.SortOrder
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.data.files.FileEvents
import com.abhishek.phonedrawer.data.files.FileOperations
import com.abhishek.phonedrawer.data.files.LibraryRepository
import com.abhishek.phonedrawer.features.common.SelectionState
import com.abhishek.phonedrawer.features.common.ViewOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class Crumb(val key: String, val name: String) {
    val ref: StorageRef get() = StorageRef.parse(key)
}

data class FolderState(
    /** Empty = list of storage locations. */
    val stack: List<Crumb> = emptyList(),
    val entries: List<FileNode>? = null,
    val refreshing: Boolean = false,
    val error: ErrorKind? = null,
    val view: ViewOptions = ViewOptions(ViewMode.LIST, 3, SortOrder()),
    val ownView: Boolean = false,
    val query: String? = null,
    val highlight: String? = null,
) {
    val current get() = stack.lastOrNull()
    val visible: List<FileNode>
        get() = entries.orEmpty().let { all -> if (query.isNullOrBlank()) all else all.filter { it.name.contains(query, ignoreCase = true) } }
}

/** One explorer tab or pane: its location, contents, view settings, selection and scroll positions. */
class FolderController(
    val id: String,
    private val scope: CoroutineScope,
    private val operations: FileOperations,
    private val events: FileEvents,
    private val library: LibraryRepository,
    private val dao: LibraryDao,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
    initial: List<Crumb>,
    customTitle: String? = null,
) {
    private val _state = MutableStateFlow(FolderState(stack = initial))
    val state = _state.asStateFlow()
    val title = MutableStateFlow(customTitle)
    val selection = SelectionState()

    private val listStates = HashMap<String, LazyListState>()
    private val gridStates = HashMap<String, LazyGridState>()
    private var raw: List<FileNode> = emptyList()
    private var loading: Job? = null

    /** True once the current folder has been read completely. */
    private var listed = false
    private val watcher: Job
    private val viewWatcher: Job

    init {
        val location = _state.map { it.current }.distinctUntilChanged()
        watcher = scope.launch {
            location.collectLatest { crumb ->
                load(initial = true)
                if (crumb != null) {
                    merge(events.changes.filter { FileEvents.touches(it, crumb.ref) }.map { }, observe(crumb.ref))
                        .debounce(250).collect { load(initial = false) }
                }
            }
        }
        viewWatcher = scope.launch {
            combine(
                location.flatMapLatest { if (it == null) flowOf(null) else dao.viewPreference(it.key) }, settings.settings,
            ) { own, s -> own to s }.collectLatest { (own, s) ->
                val options = own?.let {
                    ViewOptions(ViewMode.valueOf(it.mode), it.columns, SortOrder(SortKey.valueOf(it.sortKey), it.descending, it.foldersFirst))
                } ?: ViewOptions(s.defaultView, s.gridColumns, s.defaultSort)
                _state.update { it.copy(view = options, ownView = own != null) }
                present()
            }
        }
    }

    fun close() {
        watcher.cancel()
        viewWatcher.cancel()
        loading?.cancel()
    }

    fun listState(key: String) = listStates.getOrPut(key) { LazyListState() }
    fun gridState(key: String) = gridStates.getOrPut(key) { LazyGridState() }

    fun open(ref: StorageRef, name: String) = navigate(_state.value.stack + Crumb(ref.key, name))
    fun goTo(index: Int) = navigate(_state.value.stack.take(index + 1))

    fun navigate(stack: List<Crumb>, highlight: String? = null) {
        selection.clear()
        val same = stack.lastOrNull() == _state.value.current
        _state.update { it.copy(stack = stack, entries = if (same) it.entries else null, error = null, query = null, highlight = highlight) }
        if (same) refresh()
    }

    /** Returns false at the storage root, so the caller can handle Back differently. */
    fun up(): Boolean {
        val stack = _state.value.stack
        if (stack.isEmpty()) return false
        navigate(stack.dropLast(1), highlight = null)
        return true
    }

    fun setQuery(query: String?) = _state.update { it.copy(query = query) }
    fun clearHighlight() = _state.update { it.copy(highlight = null) }
    fun refresh() = load(initial = false, showSpinner = true)

    private fun load(initial: Boolean, showSpinner: Boolean = false) {
        loading?.cancel()
        val crumb = _state.value.current
        if (initial) {
            raw = emptyList()
            listed = false
        }
        if (crumb == null) {
            raw = emptyList()
            _state.update { it.copy(entries = emptyList(), error = null, refreshing = false) }
            return
        }
        loading = scope.launch {
            if (showSpinner) _state.update { it.copy(refreshing = true) }
            try {
                operations.list(crumb.ref).collect {
                    raw = it
                    // While refreshing, intermediate batches would make existing rows disappear.
                    if (initial) present()
                }
                listed = true
                present()
                _state.update { it.copy(error = null, refreshing = false) }
                library.reconcileStyles(raw)
                addFolderDetails(crumb)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diagnostics.record("list folder", e)
                raw = emptyList()
                _state.update { it.copy(entries = emptyList(), error = e.toErrorKind(), refreshing = false) }
            }
        }
    }

    private suspend fun present() {
        val s = settings.settings.value
        val order = _state.value.view.sort
        if (_state.value.current == null) return
        val source = raw
        val sorted = withContext(dispatchers.default) {
            FileSorting.sort(source.filter { s.showHidden || !it.isHidden }, order)
        }
        // Until the first listing is complete, "nothing yet" must not be shown as "empty folder".
        if (!listed && sorted.isEmpty()) return
        selection.retain(source)
        _state.update { it.copy(entries = sorted) }
    }

    /** Item counts, and sizes when enabled, are filled in after the listing is already visible. */
    private suspend fun addFolderDetails(crumb: Crumb) {
        val s = settings.settings.value
        if (crumb.ref !is StorageRef.Local || (!s.showItemCount && !s.showFolderSizes)) return
        val folders = raw.filter { it.isDirectory }
        for (chunk in folders.chunked(40)) {
            val details = withContext(dispatchers.io) {
                chunk.associate { folder ->
                    folder.key to File(folder.key).list()?.count { s.showHidden || !it.startsWith(".") }
                }
            }
            raw = raw.map { node -> if (node.key in details) node.copy(childCount = details[node.key]) else node }
            present()
        }
        if (s.showFolderSizes) {
            for (folder in folders) {
                var bytes = 0L
                operations.folderStats(listOf(folder.ref)).collect { bytes = it.bytes }
                raw = raw.map { if (it.key == folder.key) it.copy(size = bytes) else it }
                present()
            }
        }
    }

    fun setView(options: ViewOptions) {
        val state = _state.value
        val crumb = state.current
        scope.launch {
            if (state.ownView && crumb != null) {
                saveOwn(crumb, options)
            } else {
                settings.update { it.copy(defaultView = options.mode, gridColumns = options.columns, defaultSort = options.sort) }
            }
        }
    }

    fun setOwnView(own: Boolean) {
        val crumb = _state.value.current ?: return
        scope.launch { if (own) saveOwn(crumb, _state.value.view) else dao.removeViewPreference(crumb.key) }
    }

    private suspend fun saveOwn(crumb: Crumb, o: ViewOptions) = dao.saveViewPreference(
        ViewPreferenceEntity(crumb.key, o.mode.name, o.sort.key.name, o.sort.descending, o.sort.foldersFirst, o.columns),
    )

    /** Changes made by other apps while the folder is open. */
    private fun observe(ref: StorageRef): Flow<Unit> {
        val path = ref.localPath ?: return flowOf()
        return callbackFlow {
            val mask = FileObserver.CREATE or FileObserver.DELETE or FileObserver.MOVED_FROM or FileObserver.MOVED_TO or
                FileObserver.CLOSE_WRITE or FileObserver.DELETE_SELF or FileObserver.MOVE_SELF
            val observer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                object : FileObserver(File(path), mask) {
                    override fun onEvent(event: Int, path: String?) { trySend(Unit) }
                }
            } else {
                @Suppress("DEPRECATION")
                object : FileObserver(path, mask) {
                    override fun onEvent(event: Int, path: String?) { trySend(Unit) }
                }
            }
            observer.startWatching()
            awaitClose { observer.stopWatching() }
        }.conflate()
    }
}
