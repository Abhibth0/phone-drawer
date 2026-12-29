package com.abhishek.phonedrawer.features.texteditor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.designsystem.Banner
import com.abhishek.phonedrawer.core.designsystem.ChoiceDialog
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.InputDialog
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.PdTheme
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.data.files.FileOperations
import com.abhishek.phonedrawer.domain.documents.JsonFormatter
import com.abhishek.phonedrawer.domain.documents.TextEncoding
import com.abhishek.phonedrawer.domain.documents.TokenKind
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import javax.inject.Inject

/** Read-only access to text of any size: only page offsets stay in memory. */
class LargeText(private val file: File, private val encoding: TextEncoding) {
    private val offsets = ArrayList<Long>().apply { add(0) }
    val pages get() = offsets.size

    /** Splits at line breaks after roughly [PAGE] bytes. */
    fun index() {
        file.inputStream().buffered(1 shl 20).use { input ->
            val buffer = ByteArray(1 shl 16)
            var position = 0L
            var pageStart = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                for (i in 0 until n) {
                    val length = position + i + 1 - pageStart
                    if ((buffer[i] == '\n'.code.toByte() && length >= PAGE) || length >= PAGE * 8) {
                        pageStart = position + i + 1
                        offsets += pageStart
                    }
                }
                position += n
            }
            if (offsets.last() >= position && offsets.size > 1) offsets.removeAt(offsets.lastIndex)
        }
    }

    fun page(index: Int): String {
        val start = offsets[index]
        val end = offsets.getOrNull(index + 1) ?: file.length()
        val bytes = ByteArray((end - start).toInt())
        RandomAccessFile(file, "r").use { it.seek(start); it.readFully(bytes) }
        return encoding.decode(bytes).trimEnd('\n', '\r')
    }

    private companion object {
        const val PAGE = 4_096
    }
}

data class EditorState(
    val node: FileNode? = null,
    /** Set again whenever the editor has to show new content; typing does not change it. */
    val content: String? = null,
    val revision: Int = 0,
    val large: LargeText? = null,
    val encoding: TextEncoding = TextEncoding.UTF_8,
    val readOnly: Boolean = false,
    val error: ErrorKind? = null,
    val saving: Boolean = false,
)

@HiltViewModel
class TextEditorViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val gateway: StorageGateway,
    private val operations: FileOperations,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
) : ViewModel() {
    private val key = handle.toRoute<Route.TextEditor>().key
    private val _state = MutableStateFlow(EditorState())
    val state = _state.asStateFlow()

    /** Survives configuration changes together with the view model. */
    var draft: String? = null

    init {
        load(null)
    }

    fun load(encoding: TextEncoding?) {
        viewModelScope.launch {
            try {
                withContext(dispatchers.io) {
                    val node = gateway.requireNode(StorageRef.parse(key))
                    if (node.size > EDIT_LIMIT) {
                        val path = node.ref.localPath ?: throw StorageException(ErrorKind.TOO_LARGE)
                        val sample = gateway.openInput(node.ref).use { ByteArray(4_096).also { b -> it.read(b) } }
                        val detected = encoding ?: TextEncoding.detect(sample).takeIf { it != TextEncoding.WINDOWS_1252 } ?: TextEncoding.UTF_8
                        val large = LargeText(File(path), detected).apply { index() }
                        _state.update { it.copy(node = node, large = large, encoding = detected, readOnly = true) }
                    } else {
                        val bytes = gateway.openInput(node.ref).use { it.readBytes() }
                        val detected = encoding ?: TextEncoding.detect(bytes)
                        draft = null
                        _state.update { it.copy(node = node, content = detected.decode(bytes), revision = it.revision + 1, encoding = detected, readOnly = !node.canWrite) }
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.toErrorKind()) }
            }
        }
    }

    fun setReadOnly(on: Boolean) = _state.update { it.copy(readOnly = on) }
    fun setEncodingForSaving(encoding: TextEncoding) = _state.update { it.copy(encoding = encoding) }

    fun save(text: String, name: String?, onDone: (Throwable?) -> Unit) {
        val s = _state.value
        val node = s.node ?: return
        if (s.saving) return
        if (!s.encoding.canEncode(text)) {
            // Writing would silently lose characters, so the file moves to an encoding that has them all.
            _state.update { it.copy(encoding = TextEncoding.UTF_8) }
        }
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val result = runCatching {
                val bytes = _state.value.encoding.encode(text)
                if (name == null) {
                    operations.writeSafely(node.ref, bytes)
                } else {
                    val parent = operations.parent(node.ref) ?: throw StorageException(ErrorKind.INVALID_DESTINATION)
                    val target = operations.createFile(parent, operations.freeName(parent, name.trim(), false))
                    operations.writeSafely(target, bytes)
                }
            }
            result.onSuccess { ref -> _state.update { it.copy(node = operations.stat(ref) ?: node) }; draft = null }
            _state.update { it.copy(saving = false) }
            onDone(result.exceptionOrNull())
        }
    }

    fun setWrap(on: Boolean) {
        viewModelScope.launch { settings.update { it.copy(editorWrap = on) } }
    }

    fun setFontSize(size: Int) {
        viewModelScope.launch { settings.update { it.copy(editorFontSize = size.coerceIn(8, 32)) } }
    }

    private companion object {
        const val EDIT_LIMIT = 1_500_000L
    }
}

@Composable
private fun tokenColors(): Map<TokenKind, Int> {
    val dark = PdTheme.extra.isDark
    return remember(dark) {
        (if (dark) mapOf(
            TokenKind.KEYWORD to 0xFFC4A5FF, TokenKind.STRING to 0xFF8FD694, TokenKind.NUMBER to 0xFFF7B267, TokenKind.COMMENT to 0xFF8791A3,
            TokenKind.TAG to 0xFF74B9FF, TokenKind.HEADING to 0xFF74B9FF, TokenKind.PROPERTY to 0xFF7FD6E0,
        ) else mapOf(
            TokenKind.KEYWORD to 0xFF7430C9, TokenKind.STRING to 0xFF1A7A3C, TokenKind.NUMBER to 0xFFA8500B, TokenKind.COMMENT to 0xFF667085,
            TokenKind.TAG to 0xFF1069DC, TokenKind.HEADING to 0xFF1069DC, TokenKind.PROPERTY to 0xFF0B7285,
        )).mapValues { it.value.toInt() }
    }
}

@Composable
fun TextEditorScreen(actions: FileActionsViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit, model: TextEditorViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val settings = LocalAppSettings.current
    val context = LocalContext.current
    val resources = LocalResources.current
    var editor by remember { mutableStateOf<CodeEditText?>(null) }
    var dirty by remember { mutableStateOf(model.draft != null) }
    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var savingAs by remember { mutableStateOf(false) }
    var encodings by remember { mutableStateOf(false) }
    var fontSize by remember { mutableStateOf(false) }
    val node = state.node
    val savedText = stringResource(R.string.editor_saved)

    fun save(name: String? = null, then: () -> Unit = {}) {
        val text = editor?.text?.toString() ?: return
        model.save(text, name) { error ->
            if (error == null) {
                dirty = false
                actions.message(savedText)
                then()
            } else {
                actions.report(error)
            }
        }
    }
    val close = { if (dirty) leaving = true else onBack() }
    BackHandler(dirty) { leaving = true }

    PdScaffold(
        (if (dirty) "• " else "") + node?.name.orEmpty(), close, subtitle = if (state.readOnly) stringResource(R.string.access_read_only) else state.encoding.label,
        actions = {
            if (state.content != null) {
                if (!state.readOnly) {
                    PdIconButton(PdIcons.Undo, stringResource(R.string.action_undo), { editor?.undoEdit() }, enabled = canUndo)
                    PdIconButton(PdIcons.Redo, stringResource(R.string.action_redo), { editor?.redoEdit() }, enabled = canRedo)
                    PdIconButton(PdIcons.Save, stringResource(R.string.action_save), { save() }, enabled = dirty && !state.saving)
                }
                Box {
                    PdIconButton(PdIcons.More, stringResource(R.string.action_more), { menu = true })
                    DropdownMenu(menu, { menu = false }) {
                        @Composable
                        fun item(label: Int, checked: Boolean? = null, enabled: Boolean = true, action: () -> Unit) = DropdownMenuItem({ Text(stringResource(label)) }, { menu = false; action() }, enabled = enabled, trailingIcon = checked?.let { { Checkbox(it, null) } })
                        item(R.string.editor_find) { finding = true }
                        item(R.string.editor_wrap, settings.editorWrap) { model.setWrap(!settings.editorWrap) }
                        item(R.string.access_read_only, state.readOnly, node?.canWrite == true) { model.setReadOnly(!state.readOnly) }
                        item(R.string.editor_font) { fontSize = true }
                        item(R.string.editor_encoding) { encodings = true }
                        if (node?.extension == "json") item(R.string.editor_format_json, enabled = !state.readOnly) {
                            val formatted = JsonFormatter.format(editor?.text?.toString().orEmpty())
                            if (formatted == null) actions.message(resources.getString(R.string.editor_invalid_json)) else editor?.text?.let { it.replace(0, it.length, formatted) }
                        }
                        if (node?.extension == "md" || node?.extension == "markdown") item(R.string.editor_preview) { onOpen(Route.DocumentViewer(node.key)) }
                        item(R.string.editor_save_as) { savingAs = true }
                        item(R.string.action_share) { node?.let { actions.share(listOf(it)) } }
                        item(R.string.action_open_with) { node?.let(actions::openWith) }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding()) {
            val large = state.large
            val content = state.content
            when {
                state.error != null -> EmptyState(PdIcons.Document, ErrorText.of(context, state.error!!), actionLabel = stringResource(R.string.action_open_with), onAction = { node?.let(actions::openWith) })
                large != null -> LargeTextView(large, settings.editorFontSize)
                content == null -> LoadingState()
                else -> {
                    if (finding) FindBar(editor, state.readOnly, actions) { finding = false }
                    val colors = tokenColors()
                    val ink = MaterialTheme.colorScheme.onSurface.toArgb()
                    val gutter = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f).toArgb()
                    AndroidView(
                        { ctx ->
                            CodeEditText(ctx).also { view ->
                                view.extension = node?.extension.orEmpty()
                                view.setTextSize(settings.editorFontSize.toFloat())
                                view.onEdited = { u, r ->
                                    canUndo = u
                                    canRedo = r
                                    if (view.tag != null) {
                                        dirty = u || model.draft != null
                                        if (dirty) model.draft = view.text.toString()
                                    }
                                }
                                editor = view
                            }
                        },
                        Modifier.fillMaxSize(),
                        update = { view ->
                            if (view.tag != state.revision) {
                                view.tag = null
                                view.load(model.draft ?: content)
                                view.tag = state.revision
                            }
                            view.setTextColor(ink)
                            view.gutterColor = gutter
                            view.tokenColors = colors
                            view.setWrap(settings.editorWrap)
                            if (view.textSize != settings.editorFontSize * resources.displayMetrics.scaledDensity) view.setTextSize(settings.editorFontSize.toFloat())
                            view.setEditable(!state.readOnly)
                        },
                    )
                }
            }
        }
    }
    if (leaving) AlertDialog(
        { leaving = false }, title = { Text(stringResource(R.string.editor_unsaved_title)) }, text = { Text(stringResource(R.string.editor_unsaved)) },
        confirmButton = { TextButton({ leaving = false; save(then = onBack) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = {
            Row {
                TextButton({ leaving = false; model.draft = null; onBack() }) { Text(stringResource(R.string.editor_discard), color = MaterialTheme.colorScheme.error) }
                TextButton({ leaving = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
    if (savingAs) InputDialog(stringResource(R.string.editor_save_as), node?.name.orEmpty(), stringResource(R.string.action_save), { savingAs = false; save(it) }, { savingAs = false }, validate = { FileNames.validate(it.trim())?.let { p -> stringResource(ErrorText.nameProblem(p)) } })
    if (fontSize) ChoiceDialog(stringResource(R.string.editor_font), listOf(10, 12, 14, 16, 18, 22, 26).map { it to "$it sp" }, settings.editorFontSize, model::setFontSize) { fontSize = false }
    if (encodings) ChoiceDialog(stringResource(if (dirty) R.string.editor_encoding_save else R.string.editor_encoding), TextEncoding.entries.map { it to it.label }, state.encoding, { if (dirty) model.setEncodingForSaving(it) else model.load(it) }) { encodings = false }
}

@Composable
private fun FindBar(editor: CodeEditText?, readOnly: Boolean, actions: FileActionsViewModel, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    val resources = LocalResources.current
    fun find(forward: Boolean) {
        if (editor?.find(query, forward, matchCase) == false) actions.message(resources.getString(R.string.search_no_results))
    }
    Column(Modifier.padding(horizontal = Space.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text(stringResource(R.string.editor_find)) })
            PdIconButton(PdIcons.ChevronUp, stringResource(R.string.player_previous), { find(false) })
            PdIconButton(PdIcons.ChevronDown, stringResource(R.string.player_next), { find(true) })
            PdIconButton(PdIcons.Close, stringResource(R.string.action_close), onClose)
        }
        if (!readOnly) Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(replacement, { replacement = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text(stringResource(R.string.rename_replace)) })
            TextButton({ editor?.replaceSelection(query, replacement, matchCase) }) { Text(stringResource(R.string.conflict_replace)) }
            TextButton({
                val n = editor?.replaceAll(query, replacement, matchCase) ?: 0
                actions.message(resources.getQuantityString(R.plurals.editor_replaced, n, n))
            }) { Text(stringResource(R.string.editor_replace_all)) }
        }
        Row(Modifier.toggleable(matchCase, role = Role.Checkbox) { matchCase = it }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(matchCase, null, Modifier.padding(horizontal = Space.md))
            Text(stringResource(R.string.search_match_case), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun LargeTextView(large: LargeText, fontSize: Int) {
    Banner(stringResource(R.string.editor_large), Modifier.padding(horizontal = Space.lg, vertical = Space.sm))
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = Space.md)) {
            items(large.pages, key = { it }) { index ->
                val text by produceState("", index) { value = withContext(Dispatchers.IO) { runCatching { large.page(index) }.getOrDefault("") } }
                Text(text, Modifier.fillMaxWidth(), fontFamily = MonoFont.family, fontSize = fontSize.sp, lineHeight = (fontSize * 1.4f).sp, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
