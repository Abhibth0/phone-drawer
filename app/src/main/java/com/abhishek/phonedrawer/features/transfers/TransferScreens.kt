package com.abhishek.phonedrawer.features.transfers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.toRoute
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.database.TransferJobEntity
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.InfoLine
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.Meter
import com.abhishek.phonedrawer.core.designsystem.PdCard
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.PdTheme
import com.abhishek.phonedrawer.core.designsystem.SectionHeader
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.transfer.JobState
import com.abhishek.phonedrawer.core.transfer.TransferService
import com.abhishek.phonedrawer.core.transfer.TransferType
import com.abhishek.phonedrawer.data.transfer.ActiveTransfer
import com.abhishek.phonedrawer.data.transfer.TransferManager
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class TransfersViewModel @Inject constructor(val manager: TransferManager) : ViewModel() {
    val jobs = manager.jobs
    val active = manager.active
}

private val TransferType.icon
    get() = when (this) {
        TransferType.COPY -> PdIcons.Copy
        TransferType.MOVE -> PdIcons.Move
        TransferType.DELETE -> PdIcons.TrashForever
        TransferType.TRASH -> PdIcons.Trash
        TransferType.COMPRESS -> PdIcons.Archive
        TransferType.EXTRACT -> PdIcons.OpenWith
    }

private val TransferType.label
    get() = when (this) {
        TransferType.COPY -> R.string.action_copy
        TransferType.MOVE -> R.string.action_move_short
        TransferType.DELETE -> R.string.action_delete_forever
        TransferType.TRASH -> R.string.action_trash
        TransferType.COMPRESS -> R.string.action_compress
        TransferType.EXTRACT -> R.string.action_extract
    }

private val JobState.label
    get() = when (this) {
        JobState.QUEUED -> R.string.state_queued
        JobState.SCANNING -> R.string.transfer_preparing
        JobState.RUNNING -> R.string.state_running
        JobState.PAUSED -> R.string.transfer_paused
        JobState.WAITING -> R.string.state_waiting
        JobState.COMPLETED -> R.string.state_completed
        JobState.PARTIAL -> R.string.state_partial
        JobState.FAILED -> R.string.state_failed
        JobState.CANCELLED -> R.string.state_cancelled
        JobState.INTERRUPTED -> R.string.state_interrupted
    }

/** Slim progress strip above the bottom navigation while something is running. */
@Composable
fun TransferStrip(active: ActiveTransfer?, onOpen: () -> Unit) {
    if (active == null) return
    Surface(onOpen, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.sm)) {
            Row {
                Text(stringResource(TransferService.titleOf(active.type), active.sourceLabel), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(progressLine(active), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (active.state == JobState.SCANNING) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp)) else Meter(active.progress.fraction, Modifier.padding(top = 6.dp), height = 4.dp)
        }
    }
}

@Composable
private fun progressLine(active: ActiveTransfer): String {
    val context = LocalContext.current
    return when (active.state) {
        JobState.RUNNING -> Formats.percent(context, active.progress.fraction)
        else -> stringResource(active.state.label)
    }
}

@Composable
fun TransfersScreen(onBack: () -> Unit, onOpen: (Route) -> Unit, model: TransfersViewModel = hiltViewModel()) {
    val jobs by model.jobs.collectAsStateWithLifecycle(null)
    val active by model.active.collectAsStateWithLifecycle()
    val list = jobs
    PdScaffold(
        stringResource(R.string.transfers_title), onBack,
        actions = { if (list.orEmpty().any { JobState.valueOf(it.state).isFinished }) TextButton(model.manager::clearFinished) { Text(stringResource(R.string.transfers_clear)) } },
    ) { padding ->
        when {
            list == null -> LoadingState(Modifier.padding(padding))
            list.isEmpty() -> EmptyState(PdIcons.Transfer, stringResource(R.string.transfers_empty), Modifier.padding(padding), stringResource(R.string.transfers_empty_hint))
            else -> LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
                val current = active
                if (current != null) item(key = "active") { ActiveCard(current, model.manager) { onOpen(Route.TransferDetails(current.jobId)) } }
                val rest = list.filter { it.id != current?.jobId }
                val queued = rest.filter { it.state == JobState.QUEUED.name }.reversed()
                if (queued.isNotEmpty()) item { SectionHeader(stringResource(R.string.transfers_queue)) }
                items(queued, key = { it.id }) { JobRow(it, model.manager) { onOpen(Route.TransferDetails(it.id)) } }
                val history = rest.filter { it.state != JobState.QUEUED.name }
                if (history.isNotEmpty()) item { SectionHeader(stringResource(R.string.transfers_history)) }
                items(history, key = { it.id }) { JobRow(it, model.manager) { onOpen(Route.TransferDetails(it.id)) } }
            }
        }
    }
}

@Composable
private fun ActiveCard(active: ActiveTransfer, manager: TransferManager, onClick: (() -> Unit)? = null) {
    val context = LocalContext.current
    val p = active.progress
    PdCard(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.sm), onClick) {
        Column(Modifier.padding(Space.lg), Arrangement.spacedBy(Space.sm)) {
            Text(stringResource(TransferService.titleOf(active.type), active.sourceLabel), style = MaterialTheme.typography.titleSmall)
            if (active.targetLabel.isNotEmpty()) Text(stringResource(R.string.pane_target, active.targetLabel), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Meter(p.fraction)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(progressLine(active), style = MaterialTheme.typography.bodyMedium)
                if (p.totalBytes > 0) Text(stringResource(R.string.progress_of, Formats.size(context, p.doneBytes), Formats.size(context, p.totalBytes)), style = MaterialTheme.typography.bodyMedium)
            }
            if (p.currentName.isNotEmpty()) {
                Text(p.currentName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                if (p.currentTotal > 0) Meter(p.currentBytes.toFloat() / p.currentTotal, height = 3.dp, color = MaterialTheme.colorScheme.secondary)
            }
            val facts = listOfNotNull(
                stringResource(R.string.progress_files, Formats.number(context, p.doneFiles), Formats.number(context, p.totalFiles)),
                active.speed.takeIf { it > 0 }?.let { stringResource(R.string.speed_format, Formats.size(context, it)) },
                active.remainingSeconds?.let { stringResource(R.string.progress_left, Formats.duration(it * 1000)) },
                p.failedFiles.takeIf { it > 0 }?.let { stringResource(R.string.progress_failed, it) },
            )
            Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (active.state == JobState.PAUSED) Button(manager::resume, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_resume)) }
                else OutlinedButton(manager::pause, enabled = active.state != JobState.WAITING, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_pause)) }
                TextButton({ manager.cancel(active.jobId) }) { Text(stringResource(R.string.action_cancel)) }
            }
        }
    }
}

@Composable
private fun stateColor(state: JobState) = when (state) {
    JobState.COMPLETED -> PdTheme.extra.success
    JobState.PARTIAL, JobState.INTERRUPTED -> PdTheme.extra.warning
    JobState.FAILED -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun JobRow(job: TransferJobEntity, manager: TransferManager, onClick: () -> Unit) {
    val context = LocalContext.current
    val type = TransferType.valueOf(job.type)
    val state = JobState.valueOf(job.state)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = Space.lg, top = Space.sm, bottom = Space.sm), verticalAlignment = Alignment.CenterVertically) {
        Icon(type.icon, stringResource(type.label), Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = Space.lg)) {
            Text(job.sourceLabel, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            if (job.targetLabel.isNotEmpty()) Text(job.targetLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.StartEllipsis)
            Text(
                stringResource(state.label) + " · " + Formats.shortDate(context, job.finishedAt ?: job.createdAt),
                style = MaterialTheme.typography.bodySmall, color = stateColor(state),
            )
        }
        when {
            state.canRetry -> PdIconButton(PdIcons.Refresh, stringResource(R.string.action_retry), { manager.retry(job.id) })
            state == JobState.QUEUED -> PdIconButton(PdIcons.Close, stringResource(R.string.action_cancel), { manager.cancel(job.id) })
        }
        if (state != JobState.QUEUED) PdIconButton(PdIcons.Close, stringResource(R.string.action_remove), { manager.remove(job.id) })
    }
}

@HiltViewModel
class TransferDetailsViewModel @Inject constructor(handle: SavedStateHandle, val manager: TransferManager) : ViewModel() {
    private val id = handle.toRoute<Route.TransferDetails>().id
    val job = manager.job(id)
    val failed = manager.failedItems(id)
    val active = manager.active
}

@Composable
fun TransferDetailsScreen(onBack: () -> Unit, model: TransferDetailsViewModel = hiltViewModel()) {
    val job by model.job.collectAsStateWithLifecycle(null)
    val failed by model.failed.collectAsStateWithLifecycle(emptyList())
    val active by model.active.collectAsStateWithLifecycle()
    val context = LocalContext.current
    PdScaffold(stringResource(R.string.transfer_details), onBack) { padding ->
        val j = job ?: return@PdScaffold LoadingState(Modifier.padding(padding))
        val state = JobState.valueOf(j.state)
        LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            active?.takeIf { it.jobId == j.id }?.let { item { ActiveCard(it, model.manager) } }
            item {
                InfoLine(stringResource(R.string.detail_action), stringResource(TransferType.valueOf(j.type).label))
                InfoLine(stringResource(R.string.detail_items), j.sourceLabel)
                InfoLine(stringResource(R.string.detail_target), j.targetLabel)
                InfoLine(stringResource(R.string.detail_state), stringResource(state.label))
                j.error?.let { InfoLine(stringResource(R.string.detail_reason), ErrorText.of(context, ErrorKind.valueOf(it), j.errorAmount)) }
                InfoLine(stringResource(R.string.detail_files), stringResource(R.string.progress_files, Formats.number(context, j.doneFiles), Formats.number(context, j.totalFiles)))
                if (j.skippedFiles > 0) InfoLine(stringResource(R.string.detail_skipped), Formats.number(context, j.skippedFiles))
                if (j.totalBytes > 0) InfoLine(stringResource(R.string.detail_data), stringResource(R.string.progress_of, Formats.size(context, j.doneBytes), Formats.size(context, j.totalBytes)))
                InfoLine(stringResource(R.string.detail_started), Formats.dateTime(context, j.createdAt))
                j.finishedAt?.let { InfoLine(stringResource(R.string.detail_finished), Formats.dateTime(context, it)) }
                if (state.canRetry) {
                    Text(stringResource(R.string.retry_note), Modifier.padding(horizontal = Space.xl, vertical = Space.sm), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({ model.manager.retry(j.id) }, Modifier.padding(horizontal = Space.xl), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_retry)) }
                }
            }
            if (failed.isNotEmpty()) item { SectionHeader(pluralStringResource(R.plurals.failed_items, failed.size, failed.size)) }
            items(failed, key = { it.sourceKey }) { item ->
                Column(Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.sm)) {
                    Text(item.name, style = MaterialTheme.typography.bodyMedium)
                    Text(ErrorText.of(context, item.error?.let { ErrorKind.valueOf(it) } ?: ErrorKind.IO), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
