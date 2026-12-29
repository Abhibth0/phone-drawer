package com.abhishek.phonedrawer.features.storage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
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
import com.abhishek.phonedrawer.core.database.LibraryDao
import com.abhishek.phonedrawer.core.database.StorageSnapshotEntity
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.Meter
import com.abhishek.phonedrawer.core.designsystem.PdCard
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.SectionHeader
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.core.permissions.StorageAccess
import com.abhishek.phonedrawer.data.media.MediaRepository
import com.abhishek.phonedrawer.data.search.IndexRepository
import com.abhishek.phonedrawer.data.search.IndexWorker
import com.abhishek.phonedrawer.features.common.ActionDialog
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.FileItemCallbacks
import com.abhishek.phonedrawer.features.common.FileRow
import com.abhishek.phonedrawer.features.common.icon
import com.abhishek.phonedrawer.features.home.label
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Kinds shown in the chart. Every file belongs to exactly one, so nothing is counted twice. */
enum class UsageKind(val slot: Int, val types: Set<FileType>, val category: QuickCategory?) {
    IMAGES(0, setOf(FileType.IMAGE), QuickCategory.IMAGES),
    VIDEOS(1, setOf(FileType.VIDEO), QuickCategory.VIDEOS),
    AUDIO(2, setOf(FileType.AUDIO), QuickCategory.AUDIO),
    DOCUMENTS(3, setOf(FileType.PDF, FileType.DOCUMENT, FileType.SPREADSHEET, FileType.PRESENTATION, FileType.EBOOK, FileType.TEXT, FileType.CODE), QuickCategory.DOCUMENTS),
    APKS(4, setOf(FileType.APK), QuickCategory.APKS),
    ARCHIVES(5, setOf(FileType.ARCHIVE), QuickCategory.ARCHIVES),
    OTHER(6, setOf(FileType.OTHER), null),
}

data class AnalyzerState(
    /** Null until counted. */
    val usage: Map<UsageKind, Long>? = null,
    val limited: Boolean = false,
    val largest: List<FileNode> = emptyList(),
)

@HiltViewModel
class AnalyzerViewModel @Inject constructor(
    private val index: IndexRepository,
    private val media: MediaRepository,
    private val volumeRepository: VolumeRepository,
    private val access: StorageAccess,
    private val library: LibraryDao,
) : ViewModel() {
    val volumes = volumeRepository.volumes
    val indexStatus = index.status
    val snapshots = library.snapshots(60)
    private val _state = MutableStateFlow(AnalyzerState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { IndexWorker.saveSnapshot(volumeRepository, library) }
            load()
            if (access.hasFullAccess) refresh()
        }
    }

    fun refresh() {
        viewModelScope.launch {
            index.rebuild()
            load()
        }
    }

    private suspend fun load() {
        if (access.hasFullAccess && !index.isEmpty()) {
            val totals = index.totalsByType().associate { it.type to it.bytes }
            val usage = UsageKind.entries.associateWith { kind -> kind.types.sumOf { totals[it.name] ?: 0 } }
            _state.value = AnalyzerState(usage, limited = false, largest = index.largest(1_000_000, 15))
        } else if (!access.hasFullAccess) {
            val totals = media.totals()
            _state.value = AnalyzerState(
                UsageKind.entries.filter { it.category in totals }.associateWith { totals[it.category] ?: 0 }, limited = true,
                largest = media.page(QuickCategory.LARGE_FILES, 0, 15),
            )
        }
    }
}

@Composable
private fun kindLabel(kind: UsageKind) = stringResource(kind.category?.label ?: R.string.usage_other)

@Composable
fun AnalyzerScreen(actions: FileActionsViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit, model: AnalyzerViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val volumes by model.volumes.collectAsStateWithLifecycle()
    val status by model.indexStatus.collectAsStateWithLifecycle()
    val snapshots by model.snapshots.collectAsStateWithLifecycle(emptyList())
    val context = LocalContext.current
    var selected by remember { mutableStateOf<String?>(null) }

    PdScaffold(
        stringResource(R.string.analyzer_title), onBack,
        actions = { PdIconButton(PdIcons.Refresh, stringResource(R.string.action_refresh), model::refresh, enabled = !status.running) },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            if (status.running) item {
                Column(Modifier.padding(horizontal = Space.lg)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.search_scanned, Formats.number(context, status.scanned)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val usage = state.usage
            // All shared volumes are indexed together, so they are also totalled together.
            val shared = volumes.filter { it.totalBytes != null && it.connected && it.root is StorageRef.Local }
            val total = shared.sumOf { it.totalBytes ?: 0 }
            val used = shared.sumOf { it.usedBytes ?: 0 }
            if (usage == null || shared.isEmpty()) {
                item { LoadingState(Modifier.height(260.dp), stringResource(R.string.analyzer_counting)) }
            } else {
                item {
                    val known = usage.values.sum()
                    val slices = usage.entries.filter { it.value > 0 }.map { (kind, bytes) -> Slice(kind.name, kindLabel(kind), bytes, ChartColors.series(kind.slot)) } +
                        Slice("system", stringResource(R.string.usage_system), (used - known).coerceAtLeast(0), ChartColors.neutral)
                    val focus = slices.firstOrNull { it.id == selected }
                    PdCard(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.sm)) {
                        Column(Modifier.fillMaxWidth().padding(Space.lg), horizontalAlignment = Alignment.CenterHorizontally) {
                            Donut(slices, selected, { selected = it }, slices.joinToString { "${it.label} ${Formats.size(context, it.value)}" }) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(Formats.size(context, focus?.value ?: used), style = MaterialTheme.typography.headlineMedium)
                                    Text(
                                        focus?.label ?: stringResource(R.string.analyzer_used_of, Formats.size(context, total)), Modifier.padding(horizontal = 36.dp),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth().padding(top = Space.md), Arrangement.SpaceEvenly) {
                                Figure(R.string.analyzer_used, Formats.percent(context, if (total > 0) used.toFloat() / total else 0f))
                                Figure(R.string.analyzer_free, Formats.size(context, total - used))
                                Figure(R.string.analyzer_total, Formats.size(context, total))
                            }
                        }
                    }
                }
                item { SectionHeader(stringResource(R.string.analyzer_by_type)) }
                val ranked = usage.entries.sortedByDescending { it.value }
                val largest = ranked.firstOrNull()?.value?.coerceAtLeast(1) ?: 1
                items(ranked, key = { it.key.name }) { (kind, bytes) ->
                    UsageRow(kindLabel(kind), bytes, bytes.toFloat() / largest, ChartColors.series(kind.slot), kind.category?.let { { onOpen(Route.Category(it)) } })
                }
                item {
                    UsageRow(stringResource(R.string.usage_system), (used - usage.values.sum()).coerceAtLeast(0), 0f, ChartColors.neutral, null)
                    Text(
                        stringResource(if (state.limited) R.string.analyzer_limited_note else R.string.analyzer_system_note),
                        Modifier.padding(horizontal = Space.lg, vertical = Space.xs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!state.limited) {
                    item { SectionHeader(stringResource(R.string.analyzer_by_folder)) }
                    items(shared, key = { it.id }) { volume ->
                        ActionRow(volume.name, { onOpen(Route.FolderUsage(volume.root.key)) }, icon = volume.type.icon, summary = stringResource(R.string.analyzer_by_folder_hint)) {
                            Icon(PdIcons.ChevronRight, null, Modifier.size(18.dp))
                        }
                    }
                }
                if (snapshots.size >= 2) item { TrendCard(snapshots.sortedBy { it.day }) }
                if (state.largest.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.analyzer_largest)) }
                    items(state.largest, key = { "l" + it.key }) { node ->
                        FileRow(node, FileItemCallbacks({ actions.open(it) }, { actions.show(ActionDialog.Menu(it, false)) }, { actions.show(ActionDialog.Menu(it, false)) }), location = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun Figure(label: Int, value: String) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, style = MaterialTheme.typography.titleSmall)
    Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun UsageRow(label: String, bytes: Long, fraction: Float, color: Color, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 52.dp).padding(horizontal = Space.lg, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).background(color, RoundedCornerShape(3.dp)))
        Column(Modifier.weight(1f).padding(horizontal = Space.md)) {
            Row {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(Formats.size(LocalContext.current, bytes), style = MaterialTheme.typography.bodyMedium)
            }
            if (fraction > 0) Meter(fraction, Modifier.padding(top = 5.dp), color, 6.dp)
        }
        if (onClick != null) Icon(PdIcons.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TrendCard(snapshots: List<StorageSnapshotEntity>) {
    val context = LocalContext.current
    val change = snapshots.last().usedBytes - snapshots.first().usedBytes
    val days = (snapshots.last().day - snapshots.first().day).toInt()
    val text = stringResource(if (change >= 0) R.string.trend_up else R.string.trend_down, Formats.size(context, kotlin.math.abs(change)), days)
    Column {
        SectionHeader(stringResource(R.string.trend_title))
        PdCard(Modifier.fillMaxWidth().padding(horizontal = Space.lg)) {
            Column(Modifier.padding(Space.lg)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                TrendLine(snapshots.map { it.day to it.usedBytes }, text, Modifier.fillMaxWidth().height(110.dp).padding(vertical = Space.sm))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    listOf(snapshots.first(), snapshots.last()).forEach {
                        Text(
                            Formats.shortDate(context, it.day * 86_400_000L) + " · " + Formats.size(context, it.usedBytes),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

data class FolderUsageState(val stack: List<Pair<String, String>>, val children: List<FileNode> = emptyList(), val running: Boolean = true, val stopped: Boolean = false)

@HiltViewModel
class FolderUsageViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val gateway: StorageGateway,
    private val dispatchers: AppDispatchers,
    volumes: VolumeRepository,
) : ViewModel() {
    private val start = handle.toRoute<Route.FolderUsage>().path
    private val _state = MutableStateFlow(FolderUsageState(listOf(start to volumes.displayPath(StorageRef.Local(start)).substringAfterLast('/'))))
    val state = _state.asStateFlow()

    /** Finished measurements, so going back up does not scan again. */
    private val measured = HashMap<String, List<FileNode>>()
    private var job: Job? = null

    init {
        load()
    }

    fun open(node: FileNode) {
        _state.update { it.copy(stack = it.stack + (node.key to node.name)) }
        load()
    }

    fun up(): Boolean {
        if (_state.value.stack.size <= 1) return false
        _state.update { it.copy(stack = it.stack.dropLast(1)) }
        load()
        return true
    }

    fun stop() {
        job?.cancel()
        _state.update { it.copy(running = false, stopped = true) }
    }

    private fun load() {
        job?.cancel()
        val path = _state.value.stack.last().first
        measured[path]?.let { known ->
            _state.update { it.copy(children = known, running = false, stopped = false) }
            return
        }
        _state.update { it.copy(children = emptyList(), running = true, stopped = false) }
        job = viewModelScope.launch {
            val result = withContext(dispatchers.io) {
                val children = runCatching { gateway.listAll(StorageRef.Local(path)) }.getOrDefault(emptyList()).toMutableList()
                val context = currentCoroutineContext()
                for (i in children.indices) {
                    if (!children[i].isDirectory) continue
                    var bytes = 0L
                    gateway.walk(children[i]) {
                        context.ensureActive()
                        if (!it.isDirectory) bytes += it.size
                        true
                    }
                    children[i] = children[i].copy(size = bytes)
                    _state.update { s -> s.copy(children = children.filter { it.size > 0 }.sortedByDescending { it.size }) }
                }
                children.filter { it.size > 0 }.sortedByDescending { it.size }
            }
            measured[path] = result
            _state.update { it.copy(children = result, running = false) }
        }
    }
}

@Composable
fun FolderUsageScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: FolderUsageViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var bars by remember { mutableStateOf(false) }
    val total = state.children.sumOf { it.size }
    BackHandler(state.stack.size > 1) { model.up() }
    PdScaffold(
        state.stack.last().second, { if (!model.up()) onBack() }, subtitle = if (total > 0) Formats.size(context, total) else null,
        actions = {
            if (state.running) PdIconButton(PdIcons.Close, stringResource(R.string.action_cancel), model::stop)
            PdIconButton(PdIcons.Folder, stringResource(R.string.action_show_in_folder), { actions.openFolder(StorageRef.Local(state.stack.last().first)) })
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = Space.lg))
            if (state.stopped) Text(stringResource(R.string.usage_stopped), Modifier.padding(horizontal = Space.lg), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(horizontal = Space.lg), Arrangement.spacedBy(Space.sm)) {
                FilterChip(!bars, { bars = false }, { Text(stringResource(R.string.usage_map)) })
                FilterChip(bars, { bars = true }, { Text(stringResource(R.string.usage_bars)) })
            }
            when {
                state.children.isEmpty() && !state.running -> EmptyState(PdIcons.Folder, stringResource(R.string.empty_folder))
                state.children.isEmpty() -> LoadingState(message = stringResource(R.string.usage_measuring))
                bars -> LazyColumn {
                    items(state.children, key = { it.key }) { node ->
                        UsageRow(node.name, node.size, node.size.toFloat() / state.children.first().size, ChartColors.series(0)) { if (node.isDirectory) model.open(node) else actions.show(ActionDialog.Menu(node, false)) }
                    }
                }
                else -> TreemapView(
                    treemapItems(state.children, total), { item -> state.children.firstOrNull { it.key == item.key }?.let { if (it.isDirectory) model.open(it) else actions.show(ActionDialog.Menu(it, false)) } },
                    Modifier.weight(1f).fillMaxWidth().padding(Space.lg),
                )
            }
        }
    }
}

/** Blocks below half a percent would be unreadable, so the tail is folded into one "Other" block. */
@Composable
private fun treemapItems(children: List<FileNode>, total: Long): List<TreemapItem> {
    val context = LocalContext.current
    val large = children.filterIndexed { i, node -> i < 40 && node.size * 200 >= total }
    val rest = total - large.sumOf { it.size }
    return large.map { TreemapItem(it.ref.localPath ?: it.key, it.name, Formats.size(context, it.size), it.size, true) } +
        if (rest > 0) listOf(TreemapItem("", stringResource(R.string.usage_rest), Formats.size(context, rest), rest, false)) else emptyList()
}
