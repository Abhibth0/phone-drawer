package com.abhishek.phonedrawer.features.cleanup

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
import com.abhishek.phonedrawer.core.database.HashCacheEntity
import com.abhishek.phonedrawer.core.database.ToolsDao
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.datastore.ViewMode
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.PdCard
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.ThinDivider
import com.abhishek.phonedrawer.core.designsystem.TintedIcon
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.core.media.ThumbnailCache
import com.abhishek.phonedrawer.core.permissions.StorageAccess
import com.abhishek.phonedrawer.core.transfer.FileChange
import com.abhishek.phonedrawer.data.files.FileEvents
import com.abhishek.phonedrawer.data.media.MediaRepository
import com.abhishek.phonedrawer.data.search.IndexRepository
import com.abhishek.phonedrawer.domain.cleanup.DuplicateFinder
import com.abhishek.phonedrawer.domain.cleanup.DuplicateGroup
import com.abhishek.phonedrawer.domain.cleanup.DuplicateStage
import com.abhishek.phonedrawer.domain.cleanup.ImageSimilarity
import com.abhishek.phonedrawer.features.collections.FileListScreen
import com.abhishek.phonedrawer.features.common.CollectionLayout
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.FileItemCallbacks
import com.abhishek.phonedrawer.features.common.FileRow
import com.abhishek.phonedrawer.features.common.SelectionState
import com.abhishek.phonedrawer.features.common.TypeColors
import com.abhishek.phonedrawer.features.common.fileSummary
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Candidates to review. None of them is called junk: the user decides about every file. */
enum class CleanupKind(val title: Int, val hint: Int, val icon: ImageVector, val color: Color) {
    LARGE_VIDEOS(R.string.clean_large_videos, R.string.clean_large_videos_hint, PdIcons.Video, TypeColors.coral),
    LARGE_FILES(R.string.cat_large, R.string.clean_large_hint, PdIcons.Weight, TypeColors.purple),
    OLD_DOWNLOADS(R.string.clean_old_downloads, R.string.clean_old_downloads_hint, PdIcons.Download, TypeColors.blue),
    OLD_APKS(R.string.clean_apks, R.string.clean_apks_hint, PdIcons.Apk, TypeColors.green),
    OLD_ARCHIVES(R.string.clean_archives, R.string.clean_archives_hint, PdIcons.Archive, TypeColors.amber),
    SCREENSHOTS(R.string.cat_screenshots, R.string.clean_screenshots_hint, PdIcons.Screenshot, TypeColors.teal),
    MESSAGING(R.string.clean_messaging, R.string.clean_messaging_hint, PdIcons.Share, TypeColors.cyan),
    TEMPORARY(R.string.clean_temp, R.string.clean_temp_hint, PdIcons.Clock, TypeColors.slate),
    ZERO_BYTE(R.string.clean_zero, R.string.clean_zero_hint, PdIcons.File, TypeColors.slate),
    EMPTY_FOLDERS(R.string.clean_empty_folders, R.string.clean_empty_folders_hint, PdIcons.Folder, TypeColors.slate),
}

@Singleton
class CleanupSource @Inject constructor(private val index: IndexRepository, private val gateway: StorageGateway, private val dispatchers: AppDispatchers) {
    private val day = 86_400_000L

    suspend fun load(kind: CleanupKind): List<FileNode> {
        val now = System.currentTimeMillis()
        val visible = "isDirectory = 0 AND hidden = 0"
        return when (kind) {
            CleanupKind.LARGE_VIDEOS -> index.select("$visible AND type = 'VIDEO' AND size >= 100000000")
            CleanupKind.LARGE_FILES -> index.select("$visible AND size >= 100000000")
            CleanupKind.OLD_DOWNLOADS -> index.select("$visible AND path LIKE '%/Download/%' AND modified < ?", listOf(now - 90 * day))
            CleanupKind.OLD_APKS -> index.select("$visible AND type = 'APK'")
            CleanupKind.OLD_ARCHIVES -> index.select("$visible AND type = 'ARCHIVE' AND modified < ?", listOf(now - 90 * day))
            CleanupKind.SCREENSHOTS -> index.select("$visible AND type = 'IMAGE' AND (path LIKE '%/Screenshots/%' OR name LIKE 'Screenshot%')")
            CleanupKind.MESSAGING -> index.select(
                "isDirectory = 0 AND type IN ('IMAGE','VIDEO','AUDIO','DOCUMENT','PDF') AND (path LIKE '%/WhatsApp%/Media/%' OR path LIKE '%/Telegram/%' OR path LIKE '%/org.telegram.messenger/%')",
            )
            CleanupKind.TEMPORARY -> index.select("isDirectory = 0 AND extension IN ('tmp','temp','crdownload','part','partial','download') AND modified < ?", listOf(now - day))
            CleanupKind.ZERO_BYTE -> index.select("$visible AND size = 0 AND name != '.nomedia'")
            CleanupKind.EMPTY_FOLDERS -> withContext(dispatchers.io) {
                index.select(
                    "isDirectory = 1 AND hidden = 0 AND path LIKE '%/%/%/%/%/%' AND path NOT LIKE '%/Android/%' AND NOT EXISTS (SELECT 1 FROM indexed_files c WHERE c.parent = indexed_files.path)",
                    order = "path",
                    // The index leaves some items out, so the folder itself has the last word.
                ).filter { runCatching { gateway.listAll(it.ref).isEmpty() }.getOrDefault(false) }
            }
        }
    }
}

data class CleanupState(val sizes: Map<CleanupKind, Pair<Int, Long>> = emptyMap(), val cacheBytes: Long = 0, val ready: Boolean = false)

@HiltViewModel
class CleanupViewModel @Inject constructor(
    private val source: CleanupSource,
    private val index: IndexRepository,
    private val thumbnails: ThumbnailCache,
    private val dispatchers: AppDispatchers,
    access: StorageAccess,
    events: FileEvents,
) : ViewModel() {
    val hasAccess = access.hasFullAccess
    val status = index.status
    private val _state = MutableStateFlow(CleanupState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            if (index.isEmpty()) index.rebuild()
            refresh()
            events.changes.debounce(1_000).collect { refresh() }
        }
    }

    private suspend fun refresh() {
        for (kind in CleanupKind.entries) {
            val files = source.load(kind)
            _state.update { it.copy(sizes = it.sizes + (kind to (files.size to files.sumOf { f -> f.size }))) }
        }
        val cache = withContext(dispatchers.io) { thumbnails.size() }
        _state.update { it.copy(cacheBytes = cache, ready = true) }
    }

    fun rescan() {
        viewModelScope.launch { index.rebuild(); refresh() }
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(dispatchers.io) { thumbnails.clear() }
            _state.update { it.copy(cacheBytes = 0) }
        }
    }
}

@Composable
fun CleanupScreen(onBack: () -> Unit, onOpen: (Route) -> Unit, onRequestAccess: () -> Unit, model: CleanupViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val status by model.status.collectAsStateWithLifecycle()
    val context = LocalContext.current
    PdScaffold(
        stringResource(R.string.cleanup_title), onBack,
        actions = { PdIconButton(PdIcons.Refresh, stringResource(R.string.action_refresh), model::rescan, enabled = !status.running) },
    ) { padding ->
        if (!model.hasAccess) {
            EmptyState(PdIcons.Lock, stringResource(R.string.access_needed_title), Modifier.padding(padding), stringResource(R.string.access_folders_hint), stringResource(R.string.access_allow), onRequestAccess)
            return@PdScaffold
        }
        LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            item {
                Text(stringResource(R.string.cleanup_intro), Modifier.padding(horizontal = Space.lg, vertical = Space.sm), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (status.running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = Space.lg))
            }
            item {
                PdCard(Modifier.padding(horizontal = Space.lg, vertical = Space.sm)) {
                    ActionRow(stringResource(R.string.duplicates_title), { onOpen(Route.Duplicates) }, icon = PdIcons.Duplicate, summary = stringResource(R.string.duplicates_hint))
                    ThinDivider()
                    ActionRow(stringResource(R.string.similar_title), { onOpen(Route.SimilarImages) }, icon = PdIcons.Image, summary = stringResource(R.string.similar_hint))
                }
            }
            items(CleanupKind.entries, key = { it.name }) { kind ->
                val (count, bytes) = state.sizes[kind] ?: (null to 0L)
                Surface({ onOpen(Route.CleanupList(kind.name)) }, enabled = (count ?: 0) > 0, color = MaterialTheme.colorScheme.background) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.md), verticalAlignment = Alignment.CenterVertically) {
                        TintedIcon(kind.icon, kind.color)
                        Column(Modifier.weight(1f).padding(horizontal = Space.lg)) {
                            Text(stringResource(kind.title), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(kind.hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            if (count != null) {
                                Text(if (bytes > 0) Formats.size(context, bytes) else Formats.number(context, count), style = MaterialTheme.typography.titleSmall)
                                if (bytes > 0) Text(pluralStringResource(R.plurals.files, count, count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if (state.cacheBytes > 0) item {
                ActionRow(stringResource(R.string.clean_cache), null, icon = PdIcons.Broom, summary = stringResource(R.string.clean_cache_hint, Formats.size(context, state.cacheBytes))) {
                    TextButton(model::clearCache) { Text(stringResource(R.string.action_clear)) }
                }
            }
        }
    }
}

@HiltViewModel
class CleanupListViewModel @Inject constructor(handle: SavedStateHandle, private val source: CleanupSource, events: FileEvents) : ViewModel() {
    val kind = CleanupKind.valueOf(handle.toRoute<Route.CleanupList>().kind)
    private val _nodes = MutableStateFlow<List<FileNode>?>(null)
    val nodes = _nodes.asStateFlow()
    val selection = SelectionState()

    init {
        viewModelScope.launch {
            load()
            events.changes.debounce(500).collect { load() }
        }
    }

    private suspend fun load() {
        val files = source.load(kind)
        selection.retain(files)
        _nodes.value = files
    }
}

@Composable
fun CleanupListScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: CleanupListViewModel = hiltViewModel()) {
    val nodes by model.nodes.collectAsStateWithLifecycle()
    val visual = model.kind == CleanupKind.SCREENSHOTS || model.kind == CleanupKind.MESSAGING
    FileListScreen(
        stringResource(model.kind.title), nodes, model.selection, actions, onBack,
        CollectionLayout(if (visual) ViewMode.GRID else ViewMode.LIST, 3, showLocation = true),
        subtitle = nodes?.let { Formats.size(LocalContext.current, it.sumOf { n -> n.size }) },
        toolbar = { if (!nodes.isNullOrEmpty()) PdIconButton(PdIcons.SelectAll, stringResource(R.string.action_select_all), { model.selection.selectAll(nodes.orEmpty()) }) },
        empty = { EmptyState(PdIcons.Check, stringResource(R.string.clean_nothing)) },
    )
}

data class GroupScanState(
    val running: Boolean = true,
    val stage: DuplicateStage? = null,
    val done: Int = 0,
    val total: Int = 0,
    val groups: List<DuplicateGroup> = emptyList(),
    val selected: Set<String> = emptySet(),
    val cancelled: Boolean = false,
) {
    val selectedNodes get() = groups.flatMap { it.files }.filter { it.key in selected }
}

/** Shared by exact duplicates and similar images: groups in which at least one item always stays. */
abstract class GroupScanViewModel : ViewModel() {
    protected val _state = MutableStateFlow(GroupScanState())
    val state = _state.asStateFlow()
    private var job: Job? = null

    protected abstract suspend fun scan(): List<DuplicateGroup>

    fun start() {
        job?.cancel()
        _state.value = GroupScanState()
        job = viewModelScope.launch {
            val groups = scan()
            _state.update { it.copy(running = false, groups = groups) }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.update { it.copy(running = false, cancelled = true) }
    }

    /** Refuses to tick the last remaining copy of a group and reports that with false. */
    fun toggle(group: DuplicateGroup, node: FileNode): Boolean {
        val selected = _state.value.selected
        if (node.key in selected) {
            _state.update { it.copy(selected = selected - node.key) }
            return true
        }
        if (group.files.count { it.key !in selected } <= 1) return false
        _state.update { it.copy(selected = selected + node.key) }
        return true
    }

    fun keep(newest: Boolean) = _state.update { s -> s.copy(selected = s.groups.flatMap { DuplicateFinder.surplus(it, newest) }.mapTo(HashSet()) { it.key }) }
    fun clearSelection() = _state.update { it.copy(selected = emptySet()) }

    protected fun forget(gone: Set<String>) = _state.update { s ->
        s.copy(
            groups = s.groups.mapNotNull { g -> g.files.filter { it.key !in gone }.takeIf { it.size > 1 }?.let { g.copy(files = it) } },
            selected = s.selected - gone,
        )
    }

    protected fun watch(events: FileEvents) {
        viewModelScope.launch {
            events.changes.collect { change ->
                val key = when (change) {
                    is FileChange.Removed -> change.ref.key
                    is FileChange.Relocated -> change.from.key
                    else -> null
                }
                if (key != null) forget(setOf(key))
            }
        }
    }
}

@HiltViewModel
class DuplicatesViewModel @Inject constructor(
    private val index: IndexRepository,
    private val gateway: StorageGateway,
    private val dao: ToolsDao,
    private val dispatchers: AppDispatchers,
    private val access: StorageAccess,
    private val media: MediaRepository,
    events: FileEvents,
) : GroupScanViewModel() {
    init {
        watch(events)
        start()
    }

    override suspend fun scan(): List<DuplicateGroup> = withContext(dispatchers.io) {
        val files = if (access.hasFullAccess) {
            index.rebuild()
            index.select("isDirectory = 0 AND hidden = 0 AND size >= 1024 AND size IN (SELECT size FROM indexed_files WHERE isDirectory = 0 AND hidden = 0 GROUP BY size HAVING COUNT(*) > 1)", limit = 200_000)
        } else {
            media.page(QuickCategory.RECENT, 0, 50_000)
        }
        DuplicateFinder(
            gateway,
            cachedHash = { f -> dao.cachedHash(f.key)?.takeIf { it.size == f.size && it.modified == f.lastModified }?.sha256 },
            storeHash = { f, hash -> dao.saveHash(HashCacheEntity(f.key, f.size, f.lastModified, hash)) },
        ).find(files, 1024) { stage, done, total -> if (done % 10 == 0 || done == total) _state.update { it.copy(stage = stage, done = done, total = total) } }
    }
}

@HiltViewModel
class SimilarImagesViewModel @Inject constructor(
    private val media: MediaRepository,
    private val gateway: StorageGateway,
    private val dispatchers: AppDispatchers,
    events: FileEvents,
) : GroupScanViewModel() {
    init {
        watch(events)
        start()
    }

    override suspend fun scan(): List<DuplicateGroup> = withContext(dispatchers.default) {
        val images = media.page(QuickCategory.IMAGES, 0, 20_000)
        val gate = Semaphore(4)
        val done = AtomicInteger()
        val hashes = coroutineScope {
            images.map { node ->
                async {
                    val hash = gate.withPermit { runCatching { hash(node) }.getOrNull() }
                    val count = done.incrementAndGet()
                    if (count % 20 == 0) _state.update { it.copy(done = count, total = images.size) }
                    hash?.let { node to it }
                }
            }.awaitAll().filterNotNull()
        }
        ImageSimilarity.group(hashes).map { group -> DuplicateGroup("", group.sortedByDescending { it.size }) }
    }

    private suspend fun hash(node: FileNode): Long? = withContext(dispatchers.io) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        gateway.openInput(node.ref).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return@withContext null
        val options = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit(maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / 32)) }
        val small = gateway.openInput(node.ref).use { BitmapFactory.decodeStream(it, null, options) } ?: return@withContext null
        val tiny = Bitmap.createScaledBitmap(small, 9, 8, true)
        val pixels = IntArray(72).also { tiny.getPixels(it, 0, 9, 0, 0, 9, 8) }
        val luma = IntArray(72) { i ->
            val p = pixels[i]
            (((p shr 16) and 0xff) * 299 + ((p shr 8) and 0xff) * 587 + (p and 0xff) * 114) / 1000
        }
        ImageSimilarity.differenceHash(luma)
    }
}

@Composable
fun DuplicatesScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: DuplicatesViewModel = hiltViewModel()) =
    GroupScanScreen(stringResource(R.string.duplicates_title), stringResource(R.string.duplicates_note), stringResource(R.string.duplicates_none), model, actions, exact = true, onBack = onBack)

@Composable
fun SimilarImagesScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: SimilarImagesViewModel = hiltViewModel()) =
    GroupScanScreen(stringResource(R.string.similar_title), stringResource(R.string.similar_note), stringResource(R.string.similar_none), model, actions, exact = false, onBack = onBack)

@Composable
private fun GroupScanScreen(title: String, note: String, nothing: String, model: GroupScanViewModel, actions: FileActionsViewModel, exact: Boolean, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val keepOne = stringResource(R.string.duplicates_keep_one)
    PdScaffold(
        title, onBack, subtitle = if (state.groups.isNotEmpty()) stringResource(R.string.duplicates_wasted, Formats.size(context, state.groups.sumOf { it.wasted })) else null,
        actions = { if (!state.running) PdIconButton(PdIcons.Refresh, stringResource(R.string.action_refresh), model::start) },
        bottomBar = {
            if (state.selected.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(Space.lg), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.selected_count, Formats.number(context, state.selected.size)), style = MaterialTheme.typography.titleSmall)
                        Text(Formats.size(context, state.selectedNodes.sumOf { it.size }), style = MaterialTheme.typography.bodySmall)
                    }
                    Button({ actions.delete(state.selectedNodes) }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_delete)) }
                }
            }
        },
    ) { padding ->
        when {
            state.running -> LoadingState(
                Modifier.padding(padding),
                stringResource(
                    when (state.stage) {
                        DuplicateStage.SAMPLING -> R.string.duplicates_sampling
                        DuplicateStage.HASHING -> R.string.duplicates_hashing
                        else -> if (exact) R.string.duplicates_grouping else R.string.similar_scanning
                    },
                ) + if (state.total > 0) "\n${Formats.number(context, state.done)} / ${Formats.number(context, state.total)}" else "",
                onCancel = model::cancel,
            )
            state.groups.isEmpty() -> EmptyState(PdIcons.Check, if (state.cancelled) stringResource(R.string.scan_cancelled) else nothing, Modifier.padding(padding))
            else -> LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 16.dp)) {
                item {
                    Text(note, Modifier.padding(horizontal = Space.lg), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // Similar photos are different files, so nothing is preselected for them.
                    if (exact) Row(Modifier.padding(horizontal = Space.sm), Arrangement.spacedBy(Space.xs)) {
                        TextButton({ model.keep(newest = true) }) { Text(stringResource(R.string.duplicates_keep_newest)) }
                        TextButton({ model.keep(newest = false) }) { Text(stringResource(R.string.duplicates_keep_oldest)) }
                        if (state.selected.isNotEmpty()) TextButton(model::clearSelection) { Text(stringResource(R.string.action_clear)) }
                    }
                }
                items(state.groups, key = { it.files.first().key }) { group ->
                    PdCard(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = 6.dp)) {
                        Text(
                            pluralStringResource(R.plurals.duplicates_copies, group.files.size, group.files.size) + " · " + Formats.size(context, group.size),
                            Modifier.padding(start = Space.lg, top = Space.md), style = MaterialTheme.typography.labelLarge,
                        )
                        group.files.forEach { node ->
                            FileRow(
                                node,
                                FileItemCallbacks({ if (!model.toggle(group, node)) actions.message(keepOne) }, { actions.open(node, group.files) }, null),
                                selected = node.key in state.selected, selecting = true, summary = node.parentPath.orEmpty().removePrefix("/storage/emulated/0/") + "  ·  " + fileSummary(node, detailed = true),
                            )
                        }
                    }
                }
            }
        }
    }
}
