package com.abhishek.phonedrawer.features.documentviewer

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.AppScope
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.database.DocumentBookmarkEntity
import com.abhishek.phonedrawer.core.database.MediaDao
import com.abhishek.phonedrawer.core.database.ReadingPositionEntity
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.InputDialog
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.data.files.FileOperations
import com.abhishek.phonedrawer.features.common.ActionDialog
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.SheetTitle
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PdfState(
    val node: FileNode? = null,
    val document: PdfDocument? = null,
    val startPage: Int = 0,
    val error: ErrorKind? = null,
    val query: String? = null,
    val hits: List<PdfHit> = emptyList(),
    val searching: Float? = null,
)

@HiltViewModel
class PdfViewModel @Inject constructor(
    handle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val dao: MediaDao,
    private val operations: FileOperations,
    @AppScope private val appScope: CoroutineScope,
) : ViewModel() {
    private val key = handle.toRoute<Route.PdfViewer>().key
    private val _state = MutableStateFlow(PdfState())
    val state = _state.asStateFlow()
    val bookmarks = dao.bookmarks(key)
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            _state.update { it.copy(node = operations.stat(StorageRef.parse(key)), startPage = dao.readingPosition(key)?.page ?: 0) }
            open(null)
        }
    }

    fun open(password: String?) {
        viewModelScope.launch {
            _state.update { it.copy(error = null) }
            runCatching { PdfDocument.open(context, key, password) }
                .onSuccess { doc -> _state.update { it.copy(document = doc) } }
                .onFailure { e -> _state.update { it.copy(error = e.toErrorKind()) } }
        }
    }

    fun savePage(page: Int) {
        appScope.launch { dao.saveReadingPosition(ReadingPositionEntity(key, page, 0, System.currentTimeMillis())) }
    }

    fun toggleBookmark(page: Int, on: Boolean) {
        viewModelScope.launch { if (on) dao.addBookmark(DocumentBookmarkEntity(key = key, page = page, createdAt = System.currentTimeMillis())) else dao.removeBookmark(key, page) }
    }

    fun setQuery(query: String?) {
        searchJob?.cancel()
        _state.update { it.copy(query = query, hits = if (query == null) emptyList() else it.hits, searching = null) }
    }

    fun search() {
        val s = _state.value
        val doc = s.document ?: return
        val query = s.query?.trim().orEmpty()
        if (query.isEmpty()) return
        searchJob?.cancel()
        _state.update { it.copy(hits = emptyList(), searching = 0f) }
        searchJob = viewModelScope.launch {
            for (page in 0 until doc.pageCount) {
                val hit = doc.search(page, query)
                _state.update { it.copy(hits = if (hit != null) it.hits + hit else it.hits, searching = (page + 1f) / doc.pageCount) }
            }
            _state.update { it.copy(searching = null) }
        }
    }

    override fun onCleared() {
        val doc = _state.value.document ?: return
        appScope.launch { doc.close() }
    }
}

@Composable
fun PdfViewerScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: PdfViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val bookmarks by model.bookmarks.collectAsStateWithLifecycle(emptyList())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val doc = state.document
    if (doc == null) {
        PdScaffold(state.node?.name.orEmpty(), onBack) { padding ->
            when (val error = state.error) {
                null -> LoadingState(Modifier.padding(padding))
                ErrorKind.PASSWORD_REQUIRED, ErrorKind.WRONG_PASSWORD -> if (PdfDocument.supportsText) {
                    InputDialog(stringResource(R.string.pdf_password), "", stringResource(R.string.action_open), model::open, onBack, label = stringResource(R.string.password_label), password = true, message = if (error == ErrorKind.WRONG_PASSWORD) stringResource(R.string.error_wrong_password) else null)
                } else {
                    EmptyState(PdIcons.Lock, stringResource(R.string.pdf_password_unsupported), Modifier.padding(padding), actionLabel = stringResource(R.string.action_open_with), onAction = { state.node?.let(actions::openWith) })
                }
                else -> EmptyState(PdIcons.Pdf, ErrorText.of(context, error), Modifier.padding(padding), actionLabel = stringResource(R.string.action_open_with), onAction = { state.node?.let(actions::openWith) })
            }
        }
        return
    }

    val start = state.startPage.coerceIn(0, doc.pageCount - 1)
    val list = rememberLazyListState(start)
    val pager = rememberPagerState(start) { doc.pageCount }
    var paged by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(start) }
    var menu by remember { mutableStateOf(false) }
    var jumping by remember { mutableStateOf(false) }
    var overview by remember { mutableStateOf(false) }
    var marks by remember { mutableStateOf(false) }
    var pageText by remember { mutableStateOf<String?>(null) }
    val marked = bookmarks.any { it.page == page }
    fun goTo(target: Int) {
        val to = target.coerceIn(0, doc.pageCount - 1)
        scope.launch { if (paged) pager.scrollToPage(to) else list.scrollToItem(to) }
    }
    LaunchedEffect(paged) { snapshotFlow { if (paged) pager.currentPage else list.firstVisibleItemIndex }.collect { page = it; model.savePage(it) } }

    PdScaffold(
        state.node?.name.orEmpty(), onBack, subtitle = stringResource(R.string.pdf_page_of, page + 1, doc.pageCount),
        actions = {
            if (PdfDocument.supportsText) PdIconButton(PdIcons.Search, stringResource(R.string.action_search), { model.setQuery("") })
            PdIconButton(if (marked) PdIcons.BookmarkFilled else PdIcons.Bookmark, stringResource(if (marked) R.string.pdf_unmark else R.string.pdf_mark), { model.toggleBookmark(page, !marked) })
            Box {
                PdIconButton(PdIcons.More, stringResource(R.string.action_more), { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.pdf_jump)) }, { menu = false; jumping = true })
                    DropdownMenuItem({ Text(stringResource(R.string.pdf_overview)) }, { menu = false; overview = true })
                    DropdownMenuItem({ Text(stringResource(R.string.pdf_bookmarks)) }, { menu = false; marks = true })
                    DropdownMenuItem({ Text(stringResource(if (paged) R.string.pdf_continuous else R.string.pdf_paged)) }, { menu = false; val at = page; paged = !paged; scope.launch { if (paged) pager.scrollToPage(at) else list.scrollToItem(at) } })
                    if (PdfDocument.supportsText) DropdownMenuItem({ Text(stringResource(R.string.pdf_select_text)) }, { menu = false; scope.launch { pageText = doc.text(page).orEmpty() } })
                    DropdownMenuItem({ Text(stringResource(R.string.action_share)) }, { menu = false; state.node?.let { actions.share(listOf(it)) } })
                    DropdownMenuItem({ Text(stringResource(R.string.action_open_with)) }, { menu = false; state.node?.let(actions::openWith) })
                    DropdownMenuItem({ Text(stringResource(R.string.action_properties)) }, { menu = false; state.node?.let { actions.show(ActionDialog.Properties(listOf(it))) } })
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(top = padding.calculateTopPadding())) {
            state.query?.let { query ->
                PdfSearchBar(query, state.hits, page, state.searching != null, { model.setQuery(it) }, model::search, ::goTo)
                state.searching?.let { LinearProgressIndicator({ it }, Modifier.fillMaxWidth()) }
            }
            Box(Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                if (paged) HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { index ->
                    BoxWithConstraints(Modifier.fillMaxSize().padding(Space.sm), contentAlignment = Alignment.Center) {
                        PdfPage(doc, index, with(LocalDensity.current) { maxWidth.roundToPx() }, state.hits.firstOrNull { it.page == index }, Modifier.fillMaxWidth())
                    }
                } else ContinuousPages(doc, list, state.hits, padding.calculateBottomPadding())
                Text(
                    "${page + 1} / ${doc.pageCount}", Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding() + Space.lg)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape).clickable { jumping = true }.padding(horizontal = Space.md, vertical = 6.dp),
                    color = Color.White, style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
    if (jumping) InputDialog(
        stringResource(R.string.pdf_jump), (page + 1).toString(), stringResource(R.string.action_open), { jumping = false; goTo((it.toIntOrNull() ?: 1) - 1) }, { jumping = false },
        label = stringResource(R.string.pdf_page_number, doc.pageCount), number = true, validate = { if (it.toIntOrNull()?.let { n -> n in 1..doc.pageCount } == true) null else stringResource(R.string.pdf_page_number, doc.pageCount) },
    )
    if (overview) PdSheet({ overview = false }) {
        SheetTitle(stringResource(R.string.pdf_overview))
        LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.heightIn(max = 520.dp).padding(horizontal = Space.lg), horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            items(doc.pageCount) { i ->
                Column(Modifier.clickable { overview = false; goTo(i) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    PdfPage(doc, i, 260, null, Modifier.fillMaxWidth().then(if (i == page) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier))
                    Text("${i + 1}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    if (marks) PdSheet({ marks = false }) {
        SheetTitle(stringResource(R.string.pdf_bookmarks))
        if (bookmarks.isEmpty()) Text(stringResource(R.string.pdf_no_bookmarks), Modifier.padding(horizontal = Space.xl), style = MaterialTheme.typography.bodyMedium)
        bookmarks.forEach { b -> ActionRow(stringResource(R.string.pdf_page, b.page + 1), { marks = false; goTo(b.page) }, icon = PdIcons.Bookmark) { PdIconButton(PdIcons.Close, stringResource(R.string.action_remove), { model.toggleBookmark(b.page, false) }) } }
    }
    pageText?.let { text ->
        PdSheet({ pageText = null }) {
            SheetTitle(stringResource(R.string.pdf_page, page + 1))
            SelectionContainer { Text(text.ifBlank { stringResource(R.string.pdf_no_text) }, Modifier.padding(horizontal = Space.xl), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun PdfSearchBar(query: String, hits: List<PdfHit>, page: Int, running: Boolean, onQuery: (String?) -> Unit, onSearch: () -> Unit, onGo: (Int) -> Unit) =
    Row(Modifier.padding(horizontal = Space.sm), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            query, { onQuery(it) }, Modifier.weight(1f), singleLine = true, placeholder = { Text(stringResource(R.string.pdf_find)) },
            suffix = { if (!running) Text(hits.sumOf { it.areas.size }.toString()) }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        )
        PdIconButton(PdIcons.ChevronUp, stringResource(R.string.player_previous), { hits.lastOrNull { it.page < page }?.let { onGo(it.page) } }, enabled = hits.any { it.page < page })
        PdIconButton(PdIcons.ChevronDown, stringResource(R.string.player_next), { hits.firstOrNull { it.page > page }?.let { onGo(it.page) } }, enabled = hits.any { it.page > page })
        PdIconButton(PdIcons.Close, stringResource(R.string.action_close), { onQuery(null) })
    }

@Composable
private fun ContinuousPages(doc: PdfDocument, list: LazyListState, hits: List<PdfHit>, bottom: Dp) {
    var zoom by remember { mutableFloatStateOf(1f) }
    val sideways = rememberScrollState()
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val base = maxWidth
        val density = LocalDensity.current
        /** Keeps the document point under the fingers in place while its size changes. */
        fun zoomTo(target: Float, at: Offset) {
            val next = target.coerceIn(1f, 5f)
            val factor = next / zoom
            if (factor == 1f) return
            val dx = (sideways.value + at.x) * factor - at.x - sideways.value
            val dy = (list.firstVisibleItemScrollOffset + at.y) * factor - at.y - list.firstVisibleItemScrollOffset
            zoom = next
            scope.launch {
                sideways.scrollTo((sideways.value + dx).toInt().coerceAtLeast(0))
                list.scroll { scrollBy(dy) }
            }
        }
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoomTo(if (zoom > 1.2f) 1f else 2.2f, it) }) }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                val middle = Offset(pressed.map { it.position.x }.average().toFloat(), pressed.map { it.position.y }.average().toFloat())
                                zoomTo(zoom * event.calculateZoom(), middle)
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .horizontalScroll(sideways, enabled = zoom > 1f),
        ) {
            LazyColumn(Modifier.width(base * zoom), list, PaddingValues(top = Space.sm, bottom = bottom + 64.dp), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                items(doc.pageCount, key = { it }) { index ->
                    // Rendering width follows the zoom in steps, so pinching does not re-render every frame.
                    val step = if (zoom <= 1.2f) 1f else if (zoom <= 2.4f) 2f else 3f
                    PdfPage(doc, index, with(density) { (base * step).roundToPx() }, hits.firstOrNull { it.page == index }, Modifier.fillMaxWidth().padding(horizontal = Space.sm))
                }
            }
        }
    }
}

@Composable
private fun PdfPage(doc: PdfDocument, index: Int, width: Int, hit: PdfHit?, modifier: Modifier) {
    val ratio by produceState(0.707f, index) { value = doc.ratio(index) }
    val bitmap by produceState<Bitmap?>(null, index, width) { value = doc.render(index, width) }
    val description = stringResource(R.string.pdf_page, index + 1)
    Box(modifier.aspectRatio(ratio).background(Color.White)) {
        bitmap?.let { Image(it.asImageBitmap(), description, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        if (hit != null) Canvas(Modifier.fillMaxSize()) {
            hit.areas.forEach { a -> drawRect(Color(0x66FFC400), Offset(a.left * size.width, a.top * size.height), Size(a.width() * size.width, a.height() * size.height)) }
        }
    }
}
