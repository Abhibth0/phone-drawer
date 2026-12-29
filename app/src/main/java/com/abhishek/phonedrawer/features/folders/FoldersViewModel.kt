package com.abhishek.phonedrawer.features.folders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.database.ExplorerTabEntity
import com.abhishek.phonedrawer.core.database.LibraryDao
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.data.files.FileEvents
import com.abhishek.phonedrawer.data.files.FileOperations
import com.abhishek.phonedrawer.data.files.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

data class ExplorerUi(
    val tabs: List<FolderController> = emptyList(),
    val activeId: String = "",
    /** Second pane; null in the normal single-pane mode. */
    val second: FolderController? = null,
    val secondActive: Boolean = false,
    val split: Float = 0.5f,
    val canReopen: Boolean = false,
) {
    val main get() = tabs.firstOrNull { it.id == activeId }

    /** The pane that toolbar actions and Back apply to. */
    val focused get() = if (secondActive && second != null) second else main
    val other get() = if (second == null) null else if (secondActive) main else second
}

@HiltViewModel
class FoldersViewModel @Inject constructor(
    private val operations: FileOperations,
    private val events: FileEvents,
    private val library: LibraryRepository,
    private val dao: LibraryDao,
    private val volumeRepository: VolumeRepository,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
) : ViewModel() {
    private val _ui = MutableStateFlow(ExplorerUi())
    val ui = _ui.asStateFlow()
    val volumes = volumeRepository.volumes
    val bookmarks = library.favorites.map { list -> list.filter { it.isDirectory } }

    private val closed = ArrayDeque<List<Crumb>>()

    /** Completed once the last session's tabs are back; a shortcut may arrive earlier than that. */
    private val restored = CompletableDeferred<Unit>()

    init {
        viewModelScope.launch {
            restore()
            restored.complete(Unit)
            _ui.flatMapLatest { ui -> combine(ui.tabs.map { t -> combine(t.state.map { it.stack }, t.title) { s, n -> s to n } }) { it.toList() } }
                .debounce(600).collect { persist() }
        }
    }

    private fun controller(stack: List<Crumb>, title: String? = null, id: String = UUID.randomUUID().toString()) =
        FolderController(id, viewModelScope, operations, events, library, dao, settings, dispatchers, stack, title)

    private suspend fun restore() {
        val s = settings.current()
        val saved = if (s.restoreTabs || s.rememberLastFolder) dao.explorerTabs() else emptyList()
        val tabs = saved.mapNotNull { entity ->
            val stack = runCatching { SettingsRepository.json.decodeFromString<List<Crumb>>(entity.stack) }.getOrNull() ?: return@mapNotNull null
            // A folder that disappeared since the last session falls back to its closest existing parent.
            val existing = stack.takeWhile { operations.stat(it.ref) != null }
            Triple(entity, existing, entity.active)
        }.filter { s.restoreTabs || it.third }
        if (tabs.isEmpty()) {
            val start = s.startFolder?.let { stackFor(StorageRef.parse(it)) }.orEmpty()
            val first = controller(start)
            _ui.value = ExplorerUi(listOf(first), first.id)
        } else {
            val list = tabs.map { controller(it.second, it.first.customTitle, it.first.id) }
            _ui.value = ExplorerUi(list, tabs.firstOrNull { it.third }?.first?.id ?: list.first().id)
        }
    }

    private suspend fun persist() {
        val ui = _ui.value
        dao.replaceExplorerTabs(
            ui.tabs.mapIndexed { i, tab ->
                ExplorerTabEntity(tab.id, i, tab.title.value, SettingsRepository.json.encodeToString(tab.state.value.stack), tab.id == ui.activeId)
            },
        )
    }

    /** Breadcrumbs from the storage root down to [ref]. */
    private suspend fun stackFor(ref: StorageRef): List<Crumb> = withContext(dispatchers.io) {
        val roots = volumeRepository.load()
        val rootKeys = roots.associate { it.root.key to it.name }
        val chain = ArrayDeque<Crumb>()
        var current: StorageRef? = ref
        while (current != null) {
            val key = current.key
            val rootName = rootKeys[key]
            chain.addFirst(Crumb(key, rootName ?: operations.stat(current)?.name ?: key.substringAfterLast('/')))
            if (rootName != null) return@withContext chain.toList()
            current = operations.parent(current)
        }
        listOf(Crumb(ref.key, operations.stat(ref)?.name ?: ref.key.substringAfterLast('/')))
    }

    fun openVolume(ref: StorageRef, name: String) = _ui.value.focused?.navigate(listOf(Crumb(ref.key, name)))

    fun openFolder(ref: StorageRef, newTab: Boolean, otherPane: Boolean, highlight: String? = null) {
        viewModelScope.launch {
            restored.await()
            val stack = stackFor(ref)
            when {
                newTab -> addTab(stack)
                otherPane -> {
                    if (_ui.value.second == null) toggleDualPane(stack) else _ui.value.other?.navigate(stack)
                }
                else -> _ui.value.focused?.navigate(stack, highlight)
            }
        }
    }

    fun addTab(stack: List<Crumb> = emptyList()) {
        val tab = controller(stack)
        _ui.update { it.copy(tabs = it.tabs + tab, activeId = tab.id, secondActive = false) }
    }

    fun selectTab(id: String) = _ui.update { it.copy(activeId = id, secondActive = false) }

    fun closeTab(id: String) {
        val ui = _ui.value
        if (ui.tabs.size <= 1) return
        val index = ui.tabs.indexOfFirst { it.id == id }
        val tab = ui.tabs.getOrNull(index) ?: return
        closed.addLast(tab.state.value.stack)
        if (closed.size > 10) closed.removeFirst()
        tab.close()
        val rest = ui.tabs - tab
        _ui.update {
            it.copy(tabs = rest, activeId = if (it.activeId == id) rest[index.coerceAtMost(rest.lastIndex)].id else it.activeId, canReopen = true)
        }
    }

    fun reopenTab() {
        closed.removeLastOrNull()?.let(::addTab)
        _ui.update { it.copy(canReopen = closed.isNotEmpty()) }
    }

    fun renameTab(id: String, title: String) {
        _ui.value.tabs.firstOrNull { it.id == id }?.title?.value = title.trim().ifEmpty { null }
    }

    fun toggleDualPane(stack: List<Crumb>? = null) {
        val second = _ui.value.second
        if (second != null) {
            second.close()
            _ui.update { it.copy(second = null, secondActive = false) }
        } else {
            val pane = controller(stack ?: _ui.value.main?.state?.value?.stack.orEmpty())
            _ui.update { it.copy(second = pane) }
        }
    }

    fun focusPane(second: Boolean) = _ui.update { if (it.second == null || it.secondActive == second) it else it.copy(secondActive = second) }
    fun setSplit(fraction: Float) = _ui.update { it.copy(split = fraction.coerceIn(0.25f, 0.75f)) }

    fun swapPanes() {
        val ui = _ui.value
        val main = ui.main ?: return
        val second = ui.second ?: return
        val a = main.state.value.stack
        val b = second.state.value.stack
        main.navigate(b)
        second.navigate(a)
    }

    fun addGrantedFolder(uri: android.net.Uri) = volumeRepository.addGrantedFolder(uri)
    fun removeGrantedFolder(id: String) = volumeRepository.removeGrantedFolder(id)
    fun refreshVolumes() = volumeRepository.refresh()

    suspend fun bookmarkNode(key: String): FileNode? = operations.stat(StorageRef.parse(key))

    fun setShowHidden(show: Boolean) {
        viewModelScope.launch { settings.update { it.copy(showHidden = show) } }
    }
}
