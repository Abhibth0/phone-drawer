package com.abhishek.phonedrawer.features.documentviewer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.designsystem.MonoFont
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.database.MediaDao
import com.abhishek.phonedrawer.core.database.ReadingPositionEntity
import com.abhishek.phonedrawer.core.designsystem.Banner
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.ThinDivider
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.data.transfer.TransferManager
import com.abhishek.phonedrawer.domain.documents.Csv
import com.abhishek.phonedrawer.domain.documents.DocBlock
import com.abhishek.phonedrawer.domain.documents.Markdown
import com.abhishek.phonedrawer.domain.documents.OfficeText
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class DocumentState(val node: FileNode? = null, val blocks: List<DocBlock>? = null, val error: ErrorKind? = null, val start: Int = 0, val limited: Boolean = false, val truncated: Boolean = false)

@HiltViewModel
class DocumentViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val gateway: StorageGateway,
    private val transfers: TransferManager,
    private val dao: MediaDao,
    private val dispatchers: AppDispatchers,
) : ViewModel() {
    private val key = handle.toRoute<Route.DocumentViewer>().key
    private val _state = MutableStateFlow(DocumentState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                withContext(dispatchers.io) {
                    val node = gateway.requireNode(StorageRef.parse(key))
                    val start = dao.readingPosition(key)?.page ?: 0
                    _state.update { it.copy(node = node, start = start) }
                    when (node.extension) {
                        "csv", "tsv", "md", "markdown" -> {
                            if (node.size > MAX_TEXT) throw StorageException(ErrorKind.TOO_LARGE)
                            val text = gateway.openInput(node.ref).use { it.readBytes() }.decodeToString()
                            if (node.extension.startsWith("m")) {
                                _state.update { it.copy(blocks = Markdown.parse(text)) }
                            } else {
                                val rows = Csv.parse(text, maxRows = MAX_ROWS + 1)
                                _state.update { it.copy(blocks = rows.take(MAX_ROWS).chunked(50).map { c -> DocBlock.Table(c) }, truncated = rows.size > MAX_ROWS) }
                            }
                        }
                        in OfficeText.supported -> transfers.withLocalFile(node) { file -> OfficeText.read(file) }.let { blocks -> _state.update { it.copy(blocks = split(blocks), limited = true) } }
                        else -> throw StorageException(ErrorKind.UNSUPPORTED)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val kind = e.toErrorKind()
                _state.update { it.copy(error = if (kind == ErrorKind.IO) ErrorKind.CORRUPTED else kind) }
            }
        }
    }

    /** Long tables become several list items, so that only visible rows are laid out. */
    private fun split(blocks: List<DocBlock>) = blocks.flatMap { b -> if (b is DocBlock.Table) b.rows.chunked(50).map { DocBlock.Table(it) } else listOf(b) }

    fun save(position: Int) {
        viewModelScope.launch { dao.saveReadingPosition(ReadingPositionEntity(key, position, 0, System.currentTimeMillis())) }
    }

    private companion object {
        const val MAX_TEXT = 20L * 1024 * 1024
        const val MAX_ROWS = 20_000
    }
}

@Composable
fun DocumentViewerScreen(actions: FileActionsViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit, model: DocumentViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val node = state.node
    PdScaffold(
        node?.name.orEmpty(), onBack,
        actions = {
            if (node != null) {
                if (node.extension in setOf("md", "markdown", "csv", "tsv")) PdIconButton(PdIcons.Rename, stringResource(R.string.action_edit), { onOpen(Route.TextEditor(node.key)) })
                PdIconButton(PdIcons.Share, stringResource(R.string.action_share), { actions.share(listOf(node)) })
                PdIconButton(PdIcons.OpenWith, stringResource(R.string.action_open_with), { actions.openWith(node) })
            }
        },
    ) { padding ->
        val blocks = state.blocks
        val error = state.error
        when {
            error != null -> EmptyState(PdIcons.Document, ErrorText.of(context, error), Modifier.padding(padding), actionLabel = stringResource(R.string.action_open_with), onAction = { node?.let(actions::openWith) })
            blocks == null -> LoadingState(Modifier.padding(padding))
            else -> {
                val list = rememberLazyListState(state.start.coerceIn(0, blocks.size))
                LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.drop(1).debounce(800).collect(model::save) }
                SelectionContainer {
                    LazyColumn(state = list, contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 32.dp)) {
                        if (state.limited) item { Banner(stringResource(R.string.document_limited), Modifier.padding(horizontal = Space.lg, vertical = Space.sm), actionLabel = stringResource(R.string.action_open_with), onAction = { node?.let(actions::openWith) }) }
                        if (blocks.isEmpty()) item { EmptyState(PdIcons.Document, stringResource(R.string.document_no_text), Modifier.fillParentMaxSize()) }
                        itemsIndexed(blocks) { _, block -> BlockView(block) }
                        if (state.truncated) item { Text(stringResource(R.string.document_truncated), Modifier.padding(Space.lg), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }
}

@Composable
private fun BlockView(block: DocBlock) {
    val pad = Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = 6.dp)
    when (block) {
        is DocBlock.Heading -> Text(block.text, pad.padding(top = Space.sm), style = if (block.level <= 1) MaterialTheme.typography.headlineSmall else if (block.level == 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall)
        is DocBlock.Paragraph -> Text(block.text, pad, style = MaterialTheme.typography.bodyLarge)
        is DocBlock.Section -> Column {
            ThinDivider(Modifier.padding(top = Space.lg))
            Text(block.title, pad, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        is DocBlock.Code -> Row(pad.background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small).horizontalScroll(rememberScrollState()).padding(Space.md)) { Text(block.text, style = MaterialTheme.typography.bodyMedium, fontFamily = MonoFont.family) }
        is DocBlock.Table -> TableView(block.rows)
    }
}

@Composable
private fun TableView(rows: List<List<String>>) {
    val columns = rows.maxOf { it.size }.coerceAtMost(60)
    val line = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.lg)) {
        for (c in 0 until columns) Column(Modifier.widthIn(min = 56.dp, max = 240.dp).width(IntrinsicSize.Max)) {
            rows.forEach { row ->
                Text(
                    row.getOrElse(c) { "" }, Modifier.fillMaxWidth().border(0.5.dp, line).padding(horizontal = Space.sm, vertical = 6.dp),
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                )
            }
        }
    }
}
