package com.abhishek.phonedrawer.features.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.datastore.ViewMode
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.SwitchRow
import com.abhishek.phonedrawer.core.filesystem.SortKey
import com.abhishek.phonedrawer.core.filesystem.SortOrder

data class ViewOptions(val mode: ViewMode, val columns: Int, val sort: SortOrder)

val SortKey.label
    get() = when (this) {
        SortKey.NAME -> R.string.sort_name
        SortKey.DATE -> R.string.sort_date
        SortKey.SIZE -> R.string.sort_size
        SortKey.TYPE -> R.string.sort_type
    }

val ViewMode.label
    get() = when (this) {
        ViewMode.GRID -> R.string.view_grid
        ViewMode.LIST -> R.string.view_list
        ViewMode.COMPACT -> R.string.view_compact
        ViewMode.DETAILED -> R.string.view_detailed
    }

/** View mode, grid size and sorting in one sheet. [ownView] is null where per-folder views do not apply. */
@Composable
fun ViewOptionsSheet(
    options: ViewOptions,
    onChange: (ViewOptions) -> Unit,
    onDismiss: () -> Unit,
    modes: List<ViewMode> = ViewMode.entries,
    ownView: Boolean? = null,
    onOwnView: (Boolean) -> Unit = {},
    folders: Boolean = true,
) = PdSheet(onDismiss) {
    SheetTitle(stringResource(R.string.view_title))
    FlowRow(Modifier.padding(horizontal = Space.xl), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        modes.forEach { mode ->
            FilterChip(
                options.mode == mode, { onChange(options.copy(mode = mode)) }, { Text(stringResource(mode.label)) },
                leadingIcon = { Icon(if (mode == ViewMode.GRID) PdIcons.Grid else PdIcons.ListView, null, Modifier.size(18.dp)) },
            )
        }
    }
    if (options.mode == ViewMode.GRID) {
        Text(stringResource(R.string.view_columns, options.columns), Modifier.padding(horizontal = Space.xl).padding(top = Space.md), style = MaterialTheme.typography.bodyMedium)
        Slider(options.columns.toFloat(), { onChange(options.copy(columns = it.toInt())) }, Modifier.padding(horizontal = Space.xl), valueRange = 2f..8f, steps = 5)
    }
    Text(stringResource(R.string.sort_title), Modifier.padding(horizontal = Space.xl, vertical = Space.sm), style = MaterialTheme.typography.titleSmall)
    FlowRow(Modifier.padding(horizontal = Space.xl), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        SortKey.entries.forEach { key ->
            FilterChip(options.sort.key == key, { onChange(options.copy(sort = options.sort.copy(key = key))) }, { Text(stringResource(key.label)) })
        }
    }
    SwitchRow(stringResource(R.string.sort_descending), options.sort.descending, { onChange(options.copy(sort = options.sort.copy(descending = it))) })
    if (folders) SwitchRow(stringResource(R.string.sort_folders_first), options.sort.foldersFirst, { onChange(options.copy(sort = options.sort.copy(foldersFirst = it))) })
    if (ownView != null) SwitchRow(stringResource(R.string.view_only_here), ownView, onOwnView, summary = stringResource(R.string.view_only_here_hint))
}
