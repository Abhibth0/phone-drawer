package com.abhishek.phonedrawer.features.settings

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.archive.ArchiveFormat
import com.abhishek.phonedrawer.core.common.AppLocale
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.datastore.AppSettings
import com.abhishek.phonedrawer.core.datastore.ConflictDefault
import com.abhishek.phonedrawer.core.datastore.ExtractDefault
import com.abhishek.phonedrawer.core.datastore.FolderShape
import com.abhishek.phonedrawer.core.datastore.LaunchTab
import com.abhishek.phonedrawer.core.datastore.MediaOpener
import com.abhishek.phonedrawer.core.datastore.RowDensity
import com.abhishek.phonedrawer.core.datastore.SizeUnits
import com.abhishek.phonedrawer.core.datastore.TextScale
import com.abhishek.phonedrawer.core.datastore.ThemeMode
import com.abhishek.phonedrawer.core.datastore.ViewMode
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.ChoiceDialog
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.FolderColors
import com.abhishek.phonedrawer.core.designsystem.FolderIcon
import com.abhishek.phonedrawer.core.designsystem.FolderPalette
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.SwitchRow
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.core.permissions.AccessLevel
import com.abhishek.phonedrawer.core.security.Biometrics
import com.abhishek.phonedrawer.features.common.ColorDot
import com.abhishek.phonedrawer.features.common.ColorPicker
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.PickerDialog
import com.abhishek.phonedrawer.features.common.SheetTitle
import com.abhishek.phonedrawer.features.common.TypeColors
import com.abhishek.phonedrawer.features.common.colorName
import com.abhishek.phonedrawer.features.common.hex
import com.abhishek.phonedrawer.features.common.label
import com.abhishek.phonedrawer.navigation.Route

private enum class Section(val id: String, val title: Int, val icon: ImageVector) {
    GENERAL("general", R.string.settings_general, PdIcons.Sliders),
    APPEARANCE("appearance", R.string.settings_appearance, PdIcons.Palette),
    FILES("files", R.string.settings_files, PdIcons.Transfer),
    MEDIA("media", R.string.settings_media, PdIcons.Play),
    PRIVACY("privacy", R.string.settings_privacy, PdIcons.Shield),
    PERFORMANCE("performance", R.string.settings_performance, PdIcons.Speed),
    BACKUP("backup", R.string.settings_backup, PdIcons.Backup),
    ABOUT("about", R.string.about_title, PdIcons.Info),
}

/** One searchable setting; [title] is what the search looks at. */
private class Entry(val section: Section, val title: String, val content: @Composable () -> Unit)

private class Dialogs {
    var choice by mutableStateOf<(@Composable () -> Unit)?>(null)
}

@Composable
fun SettingsScreen(startSection: String?, actions: FileActionsViewModel, access: AccessLevel, onRequestAccess: () -> Unit, onBack: () -> Unit, onOpen: (Route) -> Unit, model: SettingsViewModel = hiltViewModel()) {
    val s = LocalAppSettings.current
    val dialogs = remember { Dialogs() }
    var query by rememberSaveable { mutableStateOf("") }
    var sectionId by rememberSaveable { mutableStateOf(startSection) }
    val section = Section.entries.firstOrNull { it.id == sectionId }
    val message by model.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) { message?.let { actions.message(it); model.messageShown() } }
    val entries = entries(s, model, actions, dialogs, access, onRequestAccess, onOpen)
    val leave = { if (section != null && startSection == null) sectionId = null else onBack() }
    BackHandler(section != null && startSection == null) { sectionId = null }

    PdScaffold(section?.let { stringResource(it.title) } ?: stringResource(R.string.settings_title), leave) { padding ->
        LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 32.dp)) {
            if (section == null) item(key = "search") {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.sm), placeholder = { Text(stringResource(R.string.settings_search)) }, singleLine = true,
                    leadingIcon = { Icon(PdIcons.Search, null) }, shape = MaterialTheme.shapes.medium,
                    trailingIcon = { if (query.isNotEmpty()) PdIconButton(PdIcons.Close, stringResource(R.string.action_clear), { query = "" }) },
                )
            }
            val shown = when {
                section != null -> entries.filter { it.section == section }
                query.isNotBlank() -> entries.filter { it.title.contains(query.trim(), ignoreCase = true) }
                else -> null
            }
            when {
                shown == null -> items(Section.entries, key = { it.id }) { target ->
                    ActionRow(stringResource(target.title), { if (target == Section.ABOUT) onOpen(Route.About) else sectionId = target.id }, icon = target.icon) { Icon(PdIcons.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                shown.isEmpty() -> item { EmptyState(PdIcons.Search, stringResource(R.string.search_no_results), Modifier.fillParentMaxSize()) }
                else -> items(shown, key = { it.section.id + it.title }) { it.content() }
            }
        }
    }
    dialogs.choice?.invoke()
}

@Composable
private fun entries(
    s: AppSettings, model: SettingsViewModel, actions: FileActionsViewModel, dialogs: Dialogs, access: AccessLevel, onRequestAccess: () -> Unit, onOpen: (Route) -> Unit,
): List<Entry> {
    val list = ArrayList<Entry>()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val set = model::update

    @Composable
    fun switch(section: Section, title: Int, value: Boolean, hint: Int? = null, enabled: Boolean = true, change: (Boolean) -> Unit) {
        val text = stringResource(title)
        val summary = hint?.let { stringResource(it) }
        list += Entry(section, text) { SwitchRow(text, value, change, summary = summary, enabled = enabled) }
    }

    @Composable
    fun action(section: Section, title: Int, summary: String? = null, danger: Boolean = false, enabled: Boolean = true, run: () -> Unit) {
        val text = stringResource(title)
        list += Entry(section, text) { ActionRow(text, run, summary = summary, danger = danger, enabled = enabled) }
    }

    @Composable
    fun <T> choice(section: Section, title: Int, options: List<Pair<T, String>>, value: T, pick: (T) -> Unit) {
        val text = stringResource(title)
        list += Entry(section, text) {
            ActionRow(text, { dialogs.choice = { ChoiceDialog(text, options, value, pick) { dialogs.choice = null } } }, summary = options.firstOrNull { it.first == value }?.second)
        }
    }

    @Composable
    fun slider(section: Section, title: Int, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, format: (Float) -> String, change: (Float) -> Unit) {
        val text = stringResource(title)
        list += Entry(section, text) {
            var current by remember(value) { mutableStateOf(value) }
            Column(Modifier.padding(horizontal = Space.xl, vertical = Space.xs)) {
                Text("$text: ${format(current)}", style = MaterialTheme.typography.bodyLarge)
                Slider(current, { current = it }, valueRange = range, steps = steps, onValueChangeFinished = { change(current) })
            }
        }
    }

    // ---- general ----
    val g = Section.GENERAL
    val language = remember { AppLocale.current(context) }
    choice(g, R.string.set_language, listOf("" to stringResource(R.string.follow_system), "en" to "English", "hi" to "हिन्दी"), language) { tag ->
        set { it.copy(language = tag) }
        if (AppLocale.apply(context, tag)) (activity as? Activity)?.recreate()
    }
    choice(g, R.string.set_launch, listOf(LaunchTab.HOME to stringResource(R.string.tab_home), LaunchTab.FOLDERS to stringResource(R.string.tab_folders)), s.launchTab) { v -> set { it.copy(launchTab = v) } }
    val pick = stringResource(R.string.picker_choose_folder)
    action(g, R.string.set_start_folder, s.startFolder?.let { actions.displayPath(StorageRef.parse(it)) } ?: stringResource(R.string.storage_locations)) {
        dialogs.choice = { PickerDialog(pick, true, { ref, _ -> dialogs.choice = null; set { it.copy(startFolder = ref.key) } }, { dialogs.choice = null }) }
    }
    if (s.startFolder != null) action(g, R.string.set_start_reset) { set { it.copy(startFolder = null) } }
    switch(g, R.string.set_remember_folder, s.rememberLastFolder) { v -> set { it.copy(rememberLastFolder = v) } }
    switch(g, R.string.set_restore_tabs, s.restoreTabs) { v -> set { it.copy(restoreTabs = v) } }
    switch(g, R.string.setting_show_hidden, s.showHidden) { v -> set { it.copy(showHidden = v) } }
    switch(g, R.string.set_extensions, s.showExtensions) { v -> set { it.copy(showExtensions = v) } }
    switch(g, R.string.set_folder_sizes, s.showFolderSizes, R.string.set_folder_sizes_hint) { v -> set { it.copy(showFolderSizes = v) } }
    switch(g, R.string.set_item_count, s.showItemCount) { v -> set { it.copy(showItemCount = v) } }
    switch(g, R.string.set_thumbnails, s.showThumbnails) { v -> set { it.copy(showThumbnails = v) } }
    switch(g, R.string.set_recent, s.showRecentFiles) { v -> set { it.copy(showRecentFiles = v) } }
    switch(g, R.string.set_opened, s.showRecentlyOpened, R.string.set_opened_hint) { v -> set { it.copy(showRecentlyOpened = v) } }
    choice(g, R.string.set_units, listOf(SizeUnits.DECIMAL to "1 MB = 1,000,000", SizeUnits.BINARY to "1 MiB = 1,048,576"), s.sizeUnits) { v -> set { it.copy(sizeUnits = v) } }
    action(g, R.string.quick_edit) { onOpen(Route.QuickAccessEditor) }
    action(
        g, R.string.set_access,
        stringResource(when (access) { AccessLevel.FULL -> R.string.access_full; AccessLevel.MEDIA_ONLY -> R.string.access_media; AccessLevel.NONE -> R.string.access_none }), run = onRequestAccess,
    )

    // ---- appearance ----
    val a = Section.APPEARANCE
    choice(
        a, R.string.set_theme,
        listOf(ThemeMode.SYSTEM to stringResource(R.string.follow_system), ThemeMode.LIGHT to stringResource(R.string.theme_light), ThemeMode.DARK to stringResource(R.string.theme_dark), ThemeMode.AMOLED to stringResource(R.string.theme_amoled)), s.theme,
    ) { v -> set { it.copy(theme = v) } }
    switch(a, R.string.set_amoled, s.amoledWhenDark, enabled = s.theme != ThemeMode.AMOLED) { v -> set { it.copy(amoledWhenDark = v) } }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) switch(a, R.string.set_dynamic, s.dynamicColor, R.string.set_dynamic_hint) { v -> set { it.copy(dynamicColor = v) } }
    val accentTitle = stringResource(R.string.set_accent)
    list += Entry(a, accentTitle) {
        ActionRow(accentTitle, { dialogs.choice = { AccentSheet(s.accentColor, { v -> set { it.copy(accentColor = v) } }) { dialogs.choice = null } } }, enabled = !s.dynamicColor, summary = if (s.accentColor == null) stringResource(R.string.color_standard) else null) { ColorSwatch(s.accentColor ?: 0xFF1069DC.toInt()) }
    }
    val folderTitle = stringResource(R.string.set_folder_color)
    list += Entry(a, folderTitle) {
        ActionRow(folderTitle, { dialogs.choice = { FolderColorSheet(s.folderColor, { v -> set { it.copy(folderColor = v) } }) { dialogs.choice = null } } }, summary = stringResource(R.string.set_folder_color_hint)) { FolderIcon(Modifier.width(40.dp)) }
    }
    choice(a, R.string.set_folder_shape, listOf(FolderShape.CLASSIC to stringResource(R.string.shape_classic), FolderShape.FLAT to stringResource(R.string.shape_flat), FolderShape.SHARP to stringResource(R.string.shape_sharp)), s.folderShape) { v -> set { it.copy(folderShape = v) } }
    choice(a, R.string.set_view, ViewMode.entries.map { it to stringResource(it.label) }, s.defaultView) { v -> set { it.copy(defaultView = v) } }
    slider(a, R.string.set_icon_size, s.iconScale, 0.8f..1.5f, 6, { "${Math.round(it * 100)}%" }) { v -> set { it.copy(iconScale = v) } }
    slider(a, R.string.set_columns, s.gridColumns.toFloat(), 2f..8f, 5, { it.toInt().toString() }) { v -> set { it.copy(gridColumns = v.toInt()) } }
    choice(a, R.string.set_density, listOf(RowDensity.COMFORTABLE to stringResource(R.string.density_comfortable), RowDensity.COMPACT to stringResource(R.string.view_compact)), s.density) { v -> set { it.copy(density = v) } }
    choice(a, R.string.set_text, listOf(TextScale.SMALL to stringResource(R.string.text_small), TextScale.DEFAULT to stringResource(R.string.text_default), TextScale.LARGE to stringResource(R.string.text_large)), s.textScale) { v -> set { it.copy(textScale = v) } }
    switch(a, R.string.set_animations, s.animations, R.string.set_animations_hint) { v -> set { it.copy(animations = v) } }
    switch(a, R.string.set_haptics, s.haptics) { v -> set { it.copy(haptics = v) } }

    // ---- file operations ----
    val f = Section.FILES
    choice(f, R.string.set_conflict, listOf(ConflictDefault.ASK to stringResource(R.string.ask_every_time), ConflictDefault.KEEP_BOTH to stringResource(R.string.conflict_keep_both), ConflictDefault.SKIP to stringResource(R.string.conflict_skip), ConflictDefault.REPLACE to stringResource(R.string.conflict_replace)), s.conflictDefault) { v -> set { it.copy(conflictDefault = v) } }
    switch(f, R.string.set_confirm, s.confirmDelete, R.string.set_confirm_hint) { v -> set { it.copy(confirmDelete = v) } }
    switch(f, R.string.set_bin, s.useRecycleBin, R.string.set_bin_hint) { v -> set { it.copy(useRecycleBin = v) } }
    choice(f, R.string.set_bin_days, listOf(7, 15, 30, 60).map { it to pluralStringResource(R.plurals.days, it, it) } + (0 to stringResource(R.string.never)), s.trashDays) { v -> set { it.copy(trashDays = v) } }
    switch(f, R.string.set_verify, s.verifyCopies, R.string.set_verify_hint) { v -> set { it.copy(verifyCopies = v) } }
    action(f, R.string.set_notifications, stringResource(R.string.set_notifications_hint)) {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
    choice(f, R.string.set_archive, ArchiveFormat.entries.filter { it.canCreate && it != ArchiveFormat.GZIP }.map { it.extension to it.extension.uppercase() }, s.archiveFormat) { v -> set { it.copy(archiveFormat = v) } }
    slider(f, R.string.set_compression, s.compressionLevel.toFloat(), 0f..9f, 8, { it.toInt().toString() }) { v -> set { it.copy(compressionLevel = v.toInt()) } }
    choice(f, R.string.set_extract, listOf(ExtractDefault.ASK to stringResource(R.string.ask_every_time), ExtractDefault.NEW_FOLDER to stringResource(R.string.extract_new_folder), ExtractDefault.HERE to stringResource(R.string.extract_here)), s.extractDefault) { v -> set { it.copy(extractDefault = v) } }
    val associationTitle = stringResource(R.string.set_associations)
    list += Entry(f, associationTitle) { ActionRow(associationTitle, { dialogs.choice = { AssociationSheet(model) { dialogs.choice = null } } }, summary = stringResource(R.string.set_associations_hint)) }

    // ---- media ----
    val m = Section.MEDIA
    val openers = listOf(MediaOpener.BUILT_IN to stringResource(R.string.app_name), MediaOpener.SYSTEM to stringResource(R.string.other_app))
    choice(m, R.string.set_audio_player, openers, s.audioOpener) { v -> set { it.copy(audioOpener = v) } }
    choice(m, R.string.set_video_player, openers, s.videoOpener) { v -> set { it.copy(videoOpener = v) } }
    choice(m, R.string.set_image_viewer, openers, s.imageOpener) { v -> set { it.copy(imageOpener = v) } }
    switch(m, R.string.set_resume, s.resumePlayback) { v -> set { it.copy(resumePlayback = v) } }
    switch(m, R.string.set_playback_history, s.playbackHistory) { v -> set { it.copy(playbackHistory = v) } }
    action(m, R.string.set_clear_playback, run = model::clearPlayback)
    switch(m, R.string.set_background_video, s.backgroundVideoAudio, R.string.set_background_video_hint) { v -> set { it.copy(backgroundVideoAudio = v) } }
    choice(m, R.string.set_subtitles, listOf(0.8f to stringResource(R.string.text_small), 1f to stringResource(R.string.text_default), 1.4f to stringResource(R.string.text_large), 1.9f to stringResource(R.string.text_largest)), s.subtitleScale) { v -> set { it.copy(subtitleScale = v) } }
    choice(m, R.string.set_slideshow, listOf(2, 3, 4, 6, 10).map { it to pluralStringResource(R.plurals.seconds, it, it) }, s.slideshowSeconds) { v -> set { it.copy(slideshowSeconds = v) } }

    // ---- privacy ----
    val p = Section.PRIVACY
    val canLock = remember { Biometrics.canLockApp(context) }
    switch(p, R.string.set_app_lock, s.appLock, if (canLock) R.string.set_app_lock_hint else R.string.set_app_lock_missing, canLock || s.appLock) { v -> set { it.copy(appLock = v) } }
    action(p, R.string.vault_title, stringResource(R.string.set_vault_hint)) { onOpen(Route.Vault) }
    switch(p, R.string.set_hide_previews, s.hidePreviews, R.string.set_hide_previews_hint) { v -> set { it.copy(hidePreviews = v) } }
    action(p, R.string.set_clear_recent, run = model::clearRecent)
    switch(p, R.string.set_search_history, s.searchHistory) { v -> set { it.copy(searchHistory = v) } }
    action(p, R.string.set_clear_search, run = model::clearSearchHistory)
    switch(p, R.string.set_indexing, s.searchIndexing, R.string.set_indexing_hint) { model.setIndexing(it) }
    switch(p, R.string.set_content_indexing, s.contentIndexing, R.string.set_content_indexing_hint, s.searchIndexing) { model.setContentIndexing(it) }
    val excludedTitle = stringResource(R.string.set_excluded)
    list += Entry(p, excludedTitle) { ActionRow(excludedTitle, { dialogs.choice = { ExcludedSheet(model) { dialogs.choice = null } } }, summary = stringResource(R.string.set_excluded_hint)) }

    // ---- storage and performance ----
    val t = Section.PERFORMANCE
    choice(t, R.string.set_cache, listOf(64, 128, 256, 512).map { it to Formats.size(context, it * 1_000_000L) }, s.thumbnailCacheMb) { v -> set { it.copy(thumbnailCacheMb = v) } }
    val clearTitle = stringResource(R.string.set_clear_cache)
    list += Entry(t, clearTitle) {
        val size by model.cacheSize.collectAsStateWithLifecycle()
        ActionRow(clearTitle, model::clearThumbnails, summary = Formats.size(LocalContext.current, size))
    }
    val rebuildTitle = stringResource(R.string.set_rebuild)
    list += Entry(t, rebuildTitle) {
        val status by model.indexStatus.collectAsStateWithLifecycle()
        val count by model.indexedFiles.collectAsStateWithLifecycle(0)
        Column {
            ActionRow(rebuildTitle, model::rebuildIndex, enabled = !status.running && s.searchIndexing, summary = pluralStringResource(R.plurals.indexed, count, Formats.number(LocalContext.current, count)))
            if (status.running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = Space.xl))
        }
    }
    switch(t, R.string.set_background_scan, s.backgroundScans, R.string.set_background_scan_hint) { v -> set { it.copy(backgroundScans = v) } }
    switch(t, R.string.set_charging, s.scanOnlyWhenCharging, enabled = s.backgroundScans) { v -> set { it.copy(scanOnlyWhenCharging = v) } }
    switch(t, R.string.automation_pause, s.automationPaused) { v -> set { it.copy(automationPaused = v) } }

    action(Section.BACKUP, R.string.backup_title, stringResource(R.string.backup_hint)) { onOpen(Route.BackupRestore) }
    action(Section.BACKUP, R.string.vault_backup, stringResource(R.string.vault_backup_hint)) { onOpen(Route.Vault) }
    return list
}

@Composable
private fun ColorSwatch(color: Int) = Box(Modifier.size(28.dp).background(Color(color), CircleShape))

private val accents = listOf(0xFF1069DC.toInt(), TypeColors.indigo.toArgb(), TypeColors.purple.toArgb(), TypeColors.pink.toArgb(), TypeColors.red.toArgb(), TypeColors.orange.toArgb(), TypeColors.amber.toArgb(), TypeColors.green.toArgb(), TypeColors.teal.toArgb(), TypeColors.cyan.toArgb(), TypeColors.slate.toArgb())

@Composable
private fun AccentSheet(current: Int?, onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    var custom by remember { mutableStateOf(false) }
    PdSheet(onDismiss) {
        SheetTitle(stringResource(R.string.set_accent))
        if (custom) ColorPicker(current ?: accents.first(), onPick, Modifier.padding(horizontal = Space.xl)) else {
            FlowRow(Modifier.padding(horizontal = Space.md)) { accents.forEachIndexed { i, c -> ColorDot(c, hex(c), (current ?: accents.first()) == c) { onPick(if (i == 0) null else c) } } }
            TextButton({ custom = true }, Modifier.padding(horizontal = Space.md)) { Text(stringResource(R.string.color_custom)) }
        }
        Text(stringResource(R.string.set_accent_note), Modifier.padding(horizontal = Space.xl, vertical = Space.sm), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FolderColorSheet(current: Int?, onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    var custom by remember { mutableStateOf(false) }
    val color = current ?: FolderPalette.SKY_BLUE_ARGB
    PdSheet(onDismiss) {
        SheetTitle(stringResource(R.string.set_folder_color))
        FolderIcon(Modifier.width(120.dp).align(Alignment.CenterHorizontally), color)
        if (custom) ColorPicker(color, onPick, Modifier.padding(horizontal = Space.xl)) else {
            FlowRow(Modifier.padding(Space.md)) { FolderColors.presets.forEach { (id, c) -> ColorDot(c, colorName(id), color == c) { onPick(if (c == FolderPalette.SKY_BLUE_ARGB) null else c) } } }
            TextButton({ custom = true }, Modifier.padding(horizontal = Space.md)) { Text(stringResource(R.string.color_custom)) }
        }
    }
}

@Composable
private fun ExcludedSheet(model: SettingsViewModel, onDismiss: () -> Unit) {
    val folders by model.excluded.collectAsStateWithLifecycle(emptyList())
    var picking by remember { mutableStateOf(false) }
    PdSheet(onDismiss) {
        SheetTitle(stringResource(R.string.set_excluded), stringResource(R.string.set_excluded_hint))
        folders.forEach { ActionRow(it.path.substringAfterLast('/'), null, icon = PdIcons.Folder, summary = it.path) { PdIconButton(PdIcons.Close, stringResource(R.string.action_remove), { model.include(it.path) }) } }
        ActionRow(stringResource(R.string.set_excluded_add), { picking = true }, icon = PdIcons.Plus)
    }
    if (picking) PickerDialog(stringResource(R.string.picker_choose_folder), true, { ref, _ -> picking = false; ref.localPath?.let(model::exclude) }, { picking = false }, localOnly = true)
}

@Composable
private fun AssociationSheet(model: SettingsViewModel, onDismiss: () -> Unit) {
    val rules by model.associations.collectAsStateWithLifecycle(emptyList())
    var extension by remember { mutableStateOf("") }
    PdSheet(onDismiss) {
        SheetTitle(stringResource(R.string.set_associations), stringResource(R.string.set_associations_hint))
        rules.forEach { rule ->
            ActionRow("." + rule.extension, null, icon = PdIcons.File, summary = stringResource(if (rule.target == "system") R.string.other_app else R.string.associate_text)) { PdIconButton(PdIcons.Close, stringResource(R.string.action_remove), { model.removeAssociation(rule.extension) }) }
        }
        OutlinedTextField(extension, { extension = it.trim().take(12) }, Modifier.fillMaxWidth().padding(horizontal = Space.xl), label = { Text(stringResource(R.string.prop_extension)) }, singleLine = true)
        FlowRow(Modifier.padding(horizontal = Space.lg), Arrangement.spacedBy(Space.sm)) {
            TextButton({ model.associate(extension, "system"); extension = "" }, enabled = extension.isNotBlank()) { Text(stringResource(R.string.associate_system)) }
            TextButton({ model.associate(extension, "text"); extension = "" }, enabled = extension.isNotBlank()) { Text(stringResource(R.string.associate_text)) }
        }
    }
}
