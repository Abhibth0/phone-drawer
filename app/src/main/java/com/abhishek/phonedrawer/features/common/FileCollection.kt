package com.abhishek.phonedrawer.features.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.DateGroup
import com.abhishek.phonedrawer.core.common.dateGroupOf
import com.abhishek.phonedrawer.core.datastore.ViewMode
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.filesystem.FileNode

val DateGroup.label
    get() = when (this) {
        DateGroup.TODAY -> R.string.group_today
        DateGroup.YESTERDAY -> R.string.group_yesterday
        DateGroup.LAST_7_DAYS -> R.string.group_week
        DateGroup.EARLIER -> R.string.group_earlier
    }

/** How a file screen lays out its content. */
data class CollectionLayout(
    val mode: ViewMode = ViewMode.LIST,
    val columns: Int = 3,
    val groupByDate: Boolean = false,
    val showLocation: Boolean = false,
    val useAdded: Boolean = false,
)

/** List or grid of files with optional date headers, shared by every screen that shows files. */
@Composable
fun FileCollection(
    nodes: List<FileNode>,
    layout: CollectionLayout,
    selection: SelectionState,
    callbacks: FileItemCallbacks,
    modifier: Modifier = Modifier,
    highlight: String? = null,
    listState: LazyListState = rememberLazyListState(),
    gridState: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    onEndReached: (() -> Unit)? = null,
    onColumnsChange: ((Int) -> Unit)? = null,
    itemModifier: @Composable (FileNode) -> Modifier = { Modifier },
    header: (@Composable () -> Unit)? = null,
) {
    val groups = remember(nodes, layout.groupByDate) {
        if (!layout.groupByDate) listOf(null to nodes)
        else nodes.groupBy { dateGroupOf(it.addedAt ?: it.lastModified) }.toSortedMap().map { it.key to it.value }
    }
    if (onEndReached != null) {
        val callback by rememberUpdatedState(onEndReached)
        LaunchedEffect(layout.mode, nodes.size) {
            snapshotFlow {
                if (layout.mode == ViewMode.GRID) {
                    gridState.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 24 }
                } else {
                    listState.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 24 }
                }
            }.collect { if (it) callback() }
        }
    }
    if (layout.mode == ViewMode.GRID) {
        LazyVerticalGrid(
            GridCells.Fixed(layout.columns.coerceIn(2, 12)),
            modifier.fillMaxSize().then(if (onColumnsChange != null) Modifier.pinchColumns(layout.columns, onColumnsChange) else Modifier),
            gridState, contentPadding,
            horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            header?.let { item(key = "header", span = { GridItemSpan(maxLineSpan) }) { it() } }
            for ((group, items) in groups) {
                if (group != null) item(key = group.name, span = { GridItemSpan(maxLineSpan) }) { GroupTitle(stringResource(group.label)) }
                items(items.size, key = { items[it].key }, contentType = { "cell" }) { i ->
                    val node = items[i]
                    FileGridCell(
                        node, callbacks, itemModifier(node).animateItem(fadeInSpec = null, fadeOutSpec = null), node.key in selection,
                        selection.active, node.key == highlight, layout.useAdded,
                    )
                }
            }
        }
    } else {
        LazyColumn(modifier.fillMaxSize(), listState, contentPadding) {
            header?.let { item(key = "header") { it() } }
            for ((group, items) in groups) {
                if (group != null) item(key = group.name) { GroupTitle(stringResource(group.label)) }
                items(items.size, key = { items[it].key }, contentType = { "row" }) { i ->
                    val node = items[i]
                    FileRow(
                        node, callbacks, itemModifier(node).animateItem(fadeInSpec = null, fadeOutSpec = null), layout.mode, node.key in selection,
                        selection.active, node.key == highlight, layout.showLocation, layout.useAdded,
                    )
                }
            }
        }
    }
}

@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(start = Space.lg, top = Space.md, bottom = Space.xs).semantics { heading() },
    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Two-finger pinch changes the number of columns; single-finger scrolling is left untouched. */
private fun Modifier.pinchColumns(columns: Int, onChange: (Int) -> Unit) = pointerInput(columns) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var zoom = 1f
        do {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } >= 2) {
                zoom *= event.calculateZoom()
                event.changes.forEach { it.consume() }
                if (zoom > 1.3f && columns > 2) {
                    onChange(columns - 1)
                    break
                }
                if (zoom < 0.75f && columns < 8) {
                    onChange(columns + 1)
                    break
                }
            }
        } while (event.changes.any { it.pressed })
    }
}
