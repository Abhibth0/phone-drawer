package com.abhishek.phonedrawer.features.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhishek.phonedrawer.BuildConfig
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.designsystem.MonoFont
import com.abhishek.phonedrawer.core.common.Diagnostics
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.BrandMark
import com.abhishek.phonedrawer.core.designsystem.InfoLine
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.SectionHeader
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.SwitchRow
import com.abhishek.phonedrawer.core.designsystem.TintedIcon
import com.abhishek.phonedrawer.data.files.BackupPart
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.SheetTitle
import com.abhishek.phonedrawer.features.common.TypeColors
import com.abhishek.phonedrawer.features.home.color
import com.abhishek.phonedrawer.features.home.icon
import com.abhishek.phonedrawer.features.home.label
import com.abhishek.phonedrawer.navigation.Route
import java.time.LocalDate

/** Reorder by dragging the handle or with the arrow buttons, which also work with TalkBack. */
@Composable
fun QuickAccessEditorScreen(onBack: () -> Unit, model: SettingsViewModel = hiltViewModel()) {
    val settings = LocalAppSettings.current
    val shown = settings.quickAccess
    val hidden = QuickCategory.entries.filter { it !in shown }
    val state = rememberLazyListState()
    var dragged by remember { mutableStateOf<QuickCategory?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val current by rememberUpdatedState(shown)
    fun save(list: List<QuickCategory>) = model.update { it.copy(quickAccess = list) }
    fun move(from: Int, to: Int) {
        if (to in current.indices) save(current.toMutableList().apply { add(to, removeAt(from)) })
    }
    PdScaffold(stringResource(R.string.quick_edit), onBack, actions = { TextButton({ save(QuickCategory.defaults) }) { Text(stringResource(R.string.action_reset)) } }) { padding ->
        LazyColumn(state = state, contentPadding = padding) {
            item(key = "options") {
                SwitchRow(stringResource(R.string.quick_counts), settings.quickAccessCounts, { v -> model.update { it.copy(quickAccessCounts = v) } })
                SwitchRow(stringResource(R.string.quick_compact), settings.quickAccessCompact, { v -> model.update { it.copy(quickAccessCompact = v) } })
                SectionHeader(stringResource(R.string.quick_shown))
            }
            itemsIndexed(shown, key = { _, c -> c.name }) { i, category ->
                val moving = dragged == category
                Row(
                    Modifier.fillMaxWidth().zIndex(if (moving) 1f else 0f).graphicsLayer { translationY = if (moving) offset else 0f }.then(if (moving) Modifier else Modifier.animateItem()).heightIn(min = 60.dp).padding(horizontal = Space.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TintedIcon(category.icon, category.color)
                    Text(stringResource(category.label), Modifier.weight(1f).padding(horizontal = Space.lg), style = MaterialTheme.typography.bodyLarge)
                    PdIconButton(PdIcons.ChevronUp, stringResource(R.string.move_up), { move(i, i - 1) }, enabled = i > 0)
                    PdIconButton(PdIcons.ChevronDown, stringResource(R.string.move_down), { move(i, i + 1) }, enabled = i < shown.lastIndex)
                    PdIconButton(PdIcons.Close, stringResource(R.string.action_remove), { save(shown - category) }, enabled = shown.size > 1)
                    Icon(
                        PdIcons.Menu, stringResource(R.string.drag_handle),
                        Modifier.size(48.dp).padding(12.dp).pointerInput(category) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragged = category; offset = 0f }, onDragEnd = { dragged = null; offset = 0f }, onDragCancel = { dragged = null; offset = 0f },
                            ) { change, delta ->
                                change.consume()
                                offset += delta.y
                                val row = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == category.name } ?: return@detectDragGesturesAfterLongPress
                                val from = current.indexOf(category)
                                val step = if (offset > row.size / 2) 1 else if (offset < -row.size / 2) -1 else 0
                                if (step != 0 && from + step in current.indices) {
                                    move(from, from + step)
                                    offset -= step * row.size
                                }
                            }
                        },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (hidden.isNotEmpty()) item(key = "hidden") { SectionHeader(stringResource(R.string.quick_available)) }
            items(hidden, key = { "h" + it.name }) { category ->
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = Space.lg), verticalAlignment = Alignment.CenterVertically) {
                    TintedIcon(category.icon, category.color)
                    Text(stringResource(category.label), Modifier.weight(1f).padding(horizontal = Space.lg), style = MaterialTheme.typography.bodyLarge)
                    PdIconButton(PdIcons.Plus, stringResource(R.string.action_add), { save(shown + category) })
                }
            }
        }
    }
}

@Composable
fun BackupRestoreScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: SettingsViewModel = hiltViewModel()) {
    var parts by remember { mutableStateOf(BackupPart.entries.toSet()) }
    val message by model.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) { message?.let { actions.message(it); model.messageShown() } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { model.export(it, parts) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::import) }
    PdScaffold(stringResource(R.string.backup_title), onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()), Arrangement.spacedBy(Space.xs)) {
            Text(stringResource(R.string.backup_text), Modifier.padding(horizontal = Space.lg), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listOf(BackupPart.SETTINGS to R.string.settings_title, BackupPart.FAVORITES to R.string.cat_favorites, BackupPart.FOLDER_STYLES to R.string.backup_styles, BackupPart.TAGS to R.string.action_tags).forEach { (part, label) ->
                SwitchRow(stringResource(label), part in parts, { parts = if (it) parts + part else parts - part })
            }
            Button({ save.launch("PhoneDrawer-Settings-${LocalDate.now()}.json") }, Modifier.fillMaxWidth().padding(horizontal = Space.lg), enabled = parts.isNotEmpty(), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.backup_export)) }
            OutlinedButton({ open.launch(arrayOf("application/json", "application/octet-stream")) }, Modifier.fillMaxWidth().padding(horizontal = Space.lg), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.backup_import)) }
            Text(stringResource(R.string.backup_note), Modifier.padding(horizontal = Space.lg), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private data class Topic(val icon: ImageVector, val title: Int, val text: Int)

private val topics = listOf(
    Topic(PdIcons.Lock, R.string.help_access, R.string.help_access_text),
    Topic(PdIcons.Folder, R.string.help_restricted, R.string.help_restricted_text),
    Topic(PdIcons.SelectAll, R.string.help_select, R.string.help_select_text),
    Topic(PdIcons.Transfer, R.string.help_move, R.string.help_move_text),
    Topic(PdIcons.Trash, R.string.help_bin, R.string.help_bin_text),
    Topic(PdIcons.Shield, R.string.help_vault, R.string.help_vault_text),
    Topic(PdIcons.Usb, R.string.help_usb, R.string.help_usb_text),
    Topic(PdIcons.Video, R.string.help_formats, R.string.help_formats_text),
)

@Composable
fun HelpScreen(actions: FileActionsViewModel, onBack: () -> Unit) = PdScaffold(stringResource(R.string.help_title), onBack) { padding ->
    var open by remember { mutableStateOf<Topic?>(null) }
    var log by remember { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding = padding) {
        items(topics, key = { it.title }) { topic ->
            ActionRow(stringResource(topic.title), { open = if (open == topic) null else topic }, icon = topic.icon, summary = if (open == topic) stringResource(topic.text) else null) {
                Icon(if (open == topic) PdIcons.ChevronUp else PdIcons.ChevronDown, null, Modifier.size(18.dp))
            }
        }
        item { ActionRow(stringResource(R.string.diagnostics), { log = Diagnostics.read() }, icon = PdIcons.Tools, summary = stringResource(R.string.diagnostics_hint)) }
    }
    log?.let { text ->
        PdSheet({ log = null }) {
            SheetTitle(stringResource(R.string.diagnostics), stringResource(R.string.diagnostics_hint))
            Row(Modifier.padding(horizontal = Space.md)) {
                TextButton({ actions.copyText(text) }) { Text(stringResource(R.string.action_copy)) }
                TextButton({ Diagnostics.clear(); log = null }) { Text(stringResource(R.string.action_clear)) }
            }
            SelectionContainer { Text(text, Modifier.padding(horizontal = Space.lg), fontFamily = MonoFont.family, fontSize = 11.sp, lineHeight = 15.sp) }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit, onOpen: (Route) -> Unit) = PdScaffold(stringResource(R.string.about_title), onBack) { padding ->
    var formats by remember { mutableStateOf(false) }
    Column(Modifier.padding(padding).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        BrandMark(Modifier.size(120.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.tagline), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.padding(vertical = Space.lg)) {
            InfoLine(stringResource(R.string.apk_version), BuildConfig.VERSION_NAME)
            InfoLine(stringResource(R.string.about_build), BuildConfig.VERSION_CODE.toString())
            InfoLine(stringResource(R.string.about_developer), "Abhishek Patel")
        }
        Row(Modifier.padding(horizontal = Space.xl, vertical = Space.sm)) {
            TintedIcon(PdIcons.Shield, TypeColors.green)
            Text(stringResource(R.string.about_privacy), Modifier.padding(start = Space.lg), style = MaterialTheme.typography.bodyMedium)
        }
        ActionRow(stringResource(R.string.about_formats), { formats = true }, icon = PdIcons.File)
        ActionRow(stringResource(R.string.about_licenses), { onOpen(Route.Licenses) }, icon = PdIcons.Document)
    }
    if (formats) PdSheet({ formats = false }) {
        SheetTitle(stringResource(R.string.about_formats))
        InfoLine(stringResource(R.string.cat_images), "JPG, PNG, WebP, GIF, BMP, HEIF/HEIC, AVIF (Android 12+), SVG")
        InfoLine(stringResource(R.string.cat_videos), "MP4, MKV, WebM, MOV, 3GP, TS, AVI, FLV")
        InfoLine(stringResource(R.string.cat_audio), "MP3, AAC, M4A, FLAC, WAV, OGG, Opus, AMR, MIDI")
        InfoLine(stringResource(R.string.cat_documents), "PDF, TXT, Markdown, CSV, JSON, XML, LOG")
        InfoLine(stringResource(R.string.about_text_preview), "DOCX, XLSX, PPTX, ODT, ODS, ODP, EPUB")
        InfoLine(stringResource(R.string.cat_archives), "ZIP, 7Z, RAR, TAR, GZ, BZ2, XZ")
        Text(stringResource(R.string.about_formats_note), Modifier.padding(horizontal = Space.xl, vertical = Space.sm), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private data class Library(val name: String, val owner: String, val license: String, val text: Int)

private val libraries = listOf(
    Library("AndroidX, Jetpack Compose, Material 3, Room, DataStore, WorkManager, Navigation, Biometric", "The Android Open Source Project", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("AndroidX Media3 (ExoPlayer)", "The Android Open Source Project", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("Kotlin, kotlinx.coroutines, kotlinx.serialization, AtomicFU", "JetBrains s.r.o. and contributors", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("Dagger and Hilt", "The Dagger Authors", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("Tink", "Google LLC", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("Guava, Gson, Error Prone annotations", "Google LLC", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("Coil", "Coil Contributors", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("Okio", "Square, Inc.", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("Accompanist", "The Android Open Source Project", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("AndroidSVG", "Paul LeBeau, Cave Rock Software Ltd.", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("zip4j", "Srikanth Reddy Lingala", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("Apache Commons Compress, IO, Lang, Codec", "The Apache Software Foundation", "Apache License 2.0", R.raw.license_apache_2_0),
    Library("XZ for Java", "The XZ for Java authors and contributors", "BSD Zero Clause License", R.raw.license_0bsd_xz),
    Library("SLF4J", "QOS.ch Sarl", "MIT License", R.raw.license_mit_slf4j),
    Library("junrar", "junrar contributors; UnRAR by Alexander Roshal", "UnRAR License", R.raw.license_unrar),
)

@Composable
fun LicensesScreen(onBack: () -> Unit) = PdScaffold(stringResource(R.string.about_licenses), onBack) { padding ->
    var shown by remember { mutableStateOf<Library?>(null) }
    val resources = LocalResources.current
    LazyColumn(contentPadding = padding) {
        items(libraries, key = { it.name }) { ActionRow(it.name, { shown = it }, summary = it.owner + "\n" + it.license) }
    }
    shown?.let { library ->
        val text = remember(library) { resources.openRawResource(library.text).use { it.readBytes().decodeToString() } }
        PdSheet({ shown = null }) {
            SheetTitle(library.license, library.owner)
            SelectionContainer { Text(text, Modifier.padding(horizontal = Space.lg), fontFamily = MonoFont.family, fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.Start) }
        }
    }
}
