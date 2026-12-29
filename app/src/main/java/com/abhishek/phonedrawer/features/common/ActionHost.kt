package com.abhishek.phonedrawer.features.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.archive.ArchiveFormat
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.ConfirmDialog
import com.abhishek.phonedrawer.core.designsystem.FolderColors
import com.abhishek.phonedrawer.core.designsystem.FolderIcon
import com.abhishek.phonedrawer.core.designsystem.FolderPalette
import com.abhishek.phonedrawer.core.designsystem.FolderSymbol
import com.abhishek.phonedrawer.core.designsystem.InfoLine
import com.abhishek.phonedrawer.core.designsystem.InputDialog
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.ThinDivider
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.MimeTypes
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.VolumeType
import com.abhishek.phonedrawer.core.media.MetadataEntry
import com.abhishek.phonedrawer.core.transfer.ArchiveOptions
import com.abhishek.phonedrawer.core.transfer.Conflict
import com.abhishek.phonedrawer.core.transfer.ConflictAction
import com.abhishek.phonedrawer.core.transfer.ConflictDecision
import com.abhishek.phonedrawer.data.files.FolderStats
import com.abhishek.phonedrawer.navigation.Route

val VolumeType.icon
    get() = when (this) {
        VolumeType.INTERNAL -> PdIcons.Storage
        VolumeType.SD_CARD -> PdIcons.SdCard
        VolumeType.USB -> PdIcons.Usb
        VolumeType.GRANTED_FOLDER -> PdIcons.Folder
    }

/** Draws whichever dialog the file actions asked for. Placed once, above all screens. */
@Composable
fun ActionHost(actions: FileActionsViewModel) {
    val dialog by actions.dialog.collectAsStateWithLifecycle()
    val conflict by actions.conflict.collectAsStateWithLifecycle()

    conflict?.let { prompt -> ConflictDialog(prompt.conflict, actions::displayPath, prompt::decide) }

    when (val d = dialog) {
        null -> Unit
        is ActionDialog.Menu -> FileMenuSheet(d.node, d.inExplorer, actions)
        is ActionDialog.Rename -> RenameDialog(d.node, actions::dismiss) { actions.rename(d.node, it) }
        is ActionDialog.ConfirmTrash -> ConfirmDialog(
            title = stringResource(R.string.trash_title, itemsLabel(d.nodes)),
            message = LocalAppSettings.current.trashDays.let {
                if (it > 0) pluralStringResource(R.plurals.trash_message, it, it) else stringResource(R.string.trash_message_forever)
            },
            confirmLabel = stringResource(R.string.action_trash), danger = true,
            onConfirm = { actions.dismiss(); actions.moveToTrash(d.nodes) }, onDismiss = actions::dismiss,
        )
        is ActionDialog.ConfirmDelete -> ConfirmDialog(
            title = stringResource(R.string.delete_title, itemsLabel(d.nodes)),
            message = (if (d.notRecoverable) stringResource(R.string.delete_not_recoverable) + "\n\n" else "") + stringResource(R.string.delete_message),
            confirmLabel = stringResource(R.string.action_delete_forever), danger = true,
            onConfirm = { actions.dismiss(); actions.deleteForever(d.nodes) }, onDismiss = actions::dismiss,
        )
        is ActionDialog.Properties -> PropertiesSheet(d.nodes, actions)
        is ActionDialog.FolderLook -> FolderLookSheet(d.nodes, actions)
        is ActionDialog.Compress -> CompressDialog(d.nodes, actions)
        is ActionDialog.ExtractTarget -> PdSheet(actions::dismiss) {
            SheetTitle(stringResource(R.string.extract_title))
            ActionRow(stringResource(R.string.extract_new_folder), { actions.extractHere(d.nodes, true) }, icon = PdIcons.FolderPlus)
            ActionRow(stringResource(R.string.extract_here), { actions.extractHere(d.nodes, false) }, icon = PdIcons.Folder)
            ActionRow(stringResource(R.string.extract_choose), { actions.show(ActionDialog.PickFolder(d.nodes, Purpose.EXTRACT)) }, icon = PdIcons.Move)
        }
        is ActionDialog.ExtractPassword -> InputDialog(
            stringResource(R.string.archive_password_title), "", stringResource(R.string.action_extract),
            { actions.dismiss(); actions.startExtract(d.nodes, d.target, d.options, it) }, actions::dismiss,
            label = stringResource(R.string.password_label), password = true, validate = { if (it.isEmpty()) "" else null },
        )
        is ActionDialog.RetryPassword -> InputDialog(
            stringResource(R.string.archive_password_title), "", stringResource(R.string.action_extract),
            { actions.retryWithPassword(d.job, it) }, actions::dismiss,
            label = stringResource(R.string.password_label), password = true,
            message = stringResource(if (d.job.error == "WRONG_PASSWORD") R.string.archive_wrong_password else R.string.archive_needs_password, d.job.sourceLabel),
            validate = { if (it.isEmpty()) "" else null },
        )
        is ActionDialog.NewItem -> NewItemDialog(d.folder, actions::dismiss) { actions.create(d.parent, it, d.folder) }
        is ActionDialog.PickFolder -> PickerDialog(
            title = stringResource(
                when (d.purpose) {
                    Purpose.MOVE -> R.string.move_title
                    Purpose.COPY -> R.string.copy_title
                    Purpose.EXTRACT -> R.string.extract_title
                },
            ),
            pickFolder = true,
            confirmLabel = stringResource(if (d.purpose == Purpose.EXTRACT) R.string.action_extract else R.string.picker_use_folder),
            onPick = { target, _ ->
                actions.dismiss()
                when (d.purpose) {
                    Purpose.MOVE -> actions.transferTo(d.nodes, target, move = true)
                    Purpose.COPY -> actions.transferTo(d.nodes, target, move = false)
                    Purpose.EXTRACT -> actions.startExtract(d.nodes, target, ArchiveOptions(intoNewFolder = true))
                }
            },
            onDismiss = actions::dismiss,
        )
        is ActionDialog.ClipContents -> AlertDialog(
            actions::dismiss,
            title = { Text(itemsLabel(d.nodes)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(d.nodes, key = { it.key }) { FileRow(it, FileItemCallbacks({}, {}, null), summary = fileSummary(it)) }
                }
            },
            confirmButton = { TextButton(actions::dismiss) { Text(stringResource(R.string.action_close)) } },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        )
        is ActionDialog.Tags -> TagsDialog(d.nodes, actions::dismiss)
    }
}

@Composable
fun itemsLabel(nodes: List<FileNode>) =
    if (nodes.size == 1) nodes.first().name else pluralStringResource(R.plurals.items, nodes.size, nodes.size)

@Composable
fun SheetTitle(text: String, subtitle: String? = null) = Column(Modifier.padding(horizontal = Space.xl).padding(bottom = Space.md)) {
    Text(text, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun nameProblem(name: String): String? = FileNames.validate(name.trim())?.let { stringResource(ErrorText.nameProblem(it)) }

@Composable
fun RenameDialog(node: FileNode, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    val (base, extension) = if (node.isDirectory) node.name to "" else FileNames.split(node.name)
    InputDialog(
        title = stringResource(R.string.action_rename), initial = node.name, confirmLabel = stringResource(R.string.action_rename),
        onConfirm = onRename, onDismiss = onDismiss, selection = 0..base.length,
        warning = { if (extension.isNotEmpty() && !it.trim().endsWith(extension, ignoreCase = true)) stringResource(R.string.extension_warning) else null },
        validate = { nameProblem(it) },
    )
}

@Composable
fun NewItemDialog(folder: Boolean, onDismiss: () -> Unit, onCreate: (String) -> Unit) = InputDialog(
    title = stringResource(if (folder) R.string.action_new_folder else R.string.action_new_file),
    initial = if (folder) "" else "new.txt", confirmLabel = stringResource(R.string.action_create),
    onConfirm = onCreate, onDismiss = onDismiss, selection = if (folder) null else 0..3, validate = { nameProblem(it) },
)

@Composable
private fun FileMenuSheet(node: FileNode, inExplorer: Boolean, actions: FileActionsViewModel) {
    val favorites by actions.favorites.collectAsStateWithLifecycle()
    val list = listOf(node)
    val writable = node.canWrite
    val pinned by produceState(false, node.key) { value = actions.isPinned(node) }
    fun run(block: () -> Unit): () -> Unit = { actions.dismiss(); block() }

    PdSheet(actions::dismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.xl).padding(bottom = Space.md), verticalAlignment = Alignment.CenterVertically) {
            FilePreview(node, Modifier.size(48.dp), iconSize = 48.dp)
            Column(Modifier.padding(start = Space.lg)) {
                Text(node.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(fileSummary(node, detailed = true), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ThinDivider()
        ActionRow(stringResource(R.string.action_open), run { actions.open(node) }, icon = PdIcons.Eye)
        if (node.isDirectory) {
            ActionRow(stringResource(R.string.action_new_tab), run { actions.openFolder(node.ref, newTab = true) }, icon = PdIcons.Tabs)
            ActionRow(stringResource(R.string.action_other_pane), run { actions.openFolder(node.ref, otherPane = true) }, icon = PdIcons.Panes)
        } else {
            ActionRow(stringResource(R.string.action_open_with), run { actions.openWith(node) }, icon = PdIcons.OpenWith)
            ActionRow(stringResource(R.string.action_share), run { actions.share(list) }, icon = PdIcons.Share)
        }
        if (!inExplorer) ActionRow(stringResource(R.string.action_show_in_folder), run { actions.showInFolder(node) }, icon = PdIcons.Folder)
        ThinDivider(Modifier.padding(vertical = Space.xs))
        ActionRow(stringResource(R.string.action_copy), run { actions.pickUp(list, cut = false) }, icon = PdIcons.Copy)
        ActionRow(stringResource(R.string.action_cut), run { actions.pickUp(list, cut = true) }, icon = PdIcons.Cut, enabled = writable)
        ActionRow(stringResource(R.string.action_move), { actions.show(ActionDialog.PickFolder(list, Purpose.MOVE)) }, icon = PdIcons.Move, enabled = writable)
        ActionRow(stringResource(R.string.action_rename), { actions.show(ActionDialog.Rename(node)) }, icon = PdIcons.Rename, enabled = writable)
        ActionRow(stringResource(R.string.action_duplicate), run { actions.duplicate(list) }, icon = PdIcons.Duplicate, enabled = writable)
        if (node.type == FileType.ARCHIVE) {
            ActionRow(stringResource(R.string.action_extract), { actions.dismiss(); actions.extract(list) }, icon = PdIcons.OpenWith, enabled = writable)
        }
        ActionRow(stringResource(R.string.action_compress), { actions.show(ActionDialog.Compress(list)) }, icon = PdIcons.Archive, enabled = writable)
        if (!writable) {
            Text(stringResource(R.string.read_only_hint), Modifier.padding(horizontal = Space.xl, vertical = Space.xs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ThinDivider(Modifier.padding(vertical = Space.xs))
        ActionRow(
            stringResource(if (node.key in favorites) R.string.action_favorite_remove else R.string.action_favorite_add), run { actions.toggleFavorite(list) },
            icon = if (node.key in favorites) PdIcons.StarFilled else PdIcons.Star,
        )
        ActionRow(stringResource(R.string.action_tags), { actions.show(ActionDialog.Tags(list)) }, icon = PdIcons.Tag)
        if (node.isDirectory) {
            ActionRow(stringResource(if (pinned) R.string.action_unpin else R.string.action_pin), run { actions.setPinned(node, !pinned) }, icon = PdIcons.Pin)
            ActionRow(stringResource(R.string.action_folder_look), { actions.show(ActionDialog.FolderLook(list)) }, icon = PdIcons.Palette)
            ActionRow(stringResource(R.string.action_folder_size), { actions.show(ActionDialog.Properties(list)) }, icon = PdIcons.Weight)
        } else {
            ActionRow(stringResource(R.string.action_to_vault), run { actions.moveToVault(list) }, icon = PdIcons.Shield)
        }
        if (node.ref is StorageRef.Local) {
            ActionRow(stringResource(R.string.action_shortcut), run { actions.addShortcut(node) }, icon = PdIcons.Home)
            ActionRow(stringResource(R.string.action_copy_path), run { actions.copyText(node.ref.path) }, icon = PdIcons.Code)
        } else {
            ActionRow(stringResource(R.string.action_copy_uri), run { actions.copyText(node.key) }, icon = PdIcons.Code)
        }
        ActionRow(stringResource(R.string.action_properties), { actions.show(ActionDialog.Properties(list)) }, icon = PdIcons.Info)
        ThinDivider(Modifier.padding(vertical = Space.xs))
        ActionRow(stringResource(R.string.action_trash), run { actions.delete(list) }, icon = PdIcons.Trash, danger = true)
        ActionRow(stringResource(R.string.action_delete_forever), { actions.askDeleteForever(list) }, icon = PdIcons.TrashForever, danger = true, enabled = writable)
    }
}

@Composable
private fun PropertiesSheet(nodes: List<FileNode>, actions: FileActionsViewModel) {
    val context = LocalContext.current
    val single = nodes.singleOrNull()
    val needsScan = nodes.any { it.isDirectory } || nodes.size > 1
    val stats by produceState(FolderStats()) { if (needsScan) actions.folderStats(nodes).collect { value = it } }
    val details by produceState(emptyList<MetadataEntry>()) { if (single != null) value = actions.metadata.read(single) }
    val created by produceState<Long?>(null) { if (single != null) value = actions.creationTime(single) }
    var revealed by remember { mutableStateOf(false) }

    PdSheet(actions::dismiss) {
        SheetTitle(single?.name ?: itemsLabel(nodes), single?.let { stringResource(it.type.label) })
        if (needsScan) {
            InfoLine(
                stringResource(R.string.prop_size),
                Formats.size(context, stats.bytes) + if (stats.finished) " (${Formats.exactBytes(context, stats.bytes)})" else " " + stringResource(R.string.calculating),
            )
            InfoLine(
                stringResource(R.string.prop_contains),
                pluralStringResource(R.plurals.files, stats.files, stats.files) + ", " + pluralStringResource(R.plurals.folders, stats.folders, stats.folders),
            )
        }
        if (single != null) {
            if (!single.isDirectory) {
                InfoLine(stringResource(R.string.prop_size), Formats.size(context, single.size) + " (${Formats.exactBytes(context, single.size)})")
                InfoLine(stringResource(R.string.prop_extension), single.extension)
                InfoLine(stringResource(R.string.prop_mime), single.mimeType ?: MimeTypes.of(single.name))
            }
            val location = single.parentPath?.let { actions.displayPath(StorageRef.Local(it)) } ?: actions.displayPath(single.ref)
            InfoLine(stringResource(R.string.prop_location), location)
            InfoLine(stringResource(if (single.ref is StorageRef.Local) R.string.prop_path else R.string.prop_uri), single.key)
            created?.let { InfoLine(stringResource(R.string.prop_created), Formats.dateTime(context, it)) }
            single.addedAt?.let { InfoLine(stringResource(R.string.prop_added), Formats.dateTime(context, it)) }
            if (single.lastModified > 0) InfoLine(stringResource(R.string.prop_modified), Formats.dateTime(context, single.lastModified))
            InfoLine(stringResource(R.string.prop_access), stringResource(if (single.canWrite) R.string.access_read_write else R.string.access_read_only))
            InfoLine(stringResource(R.string.prop_hidden), stringResource(if (single.isHidden) R.string.yes else R.string.no))
        }
        if (details.isNotEmpty()) {
            ThinDivider(Modifier.padding(vertical = Space.sm))
            details.forEach { entry ->
                if (entry.sensitive && !revealed) {
                    ActionRow(stringResource(R.string.show_location), { revealed = true }, icon = PdIcons.Eye)
                } else {
                    InfoLine(stringResource(entry.label), entry.value)
                }
            }
        }
        if (single != null && !single.isDirectory) {
            ThinDivider(Modifier.padding(vertical = Space.sm))
            ActionRow(stringResource(R.string.tool_checksum), { actions.dismiss(); actions.navigate(Route.Checksum(single.key)) }, icon = PdIcons.Hash)
            ActionRow(stringResource(R.string.tool_hex), { actions.dismiss(); actions.navigate(Route.HexViewer(single.key)) }, icon = PdIcons.Hex)
        }
        if (single != null && single.isDirectory) {
            ThinDivider(Modifier.padding(vertical = Space.sm))
            ActionRow(stringResource(R.string.action_folder_look), { actions.show(ActionDialog.FolderLook(nodes)) }, icon = PdIcons.Palette)
            single.ref.let { ref ->
                if (ref is StorageRef.Local) ActionRow(stringResource(R.string.folder_usage), { actions.dismiss(); actions.navigate(Route.FolderUsage(ref.path)) }, icon = PdIcons.Chart)
            }
        }
    }
}

@Composable
fun colorName(id: String): String = stringResource(
    when (id) {
        "sky" -> R.string.color_sky
        "ocean" -> R.string.color_ocean
        "yellow" -> R.string.color_yellow
        "orange" -> R.string.color_orange
        "red" -> R.string.color_red
        "pink" -> R.string.color_pink
        "purple" -> R.string.color_purple
        "green" -> R.string.color_green
        "mint" -> R.string.color_mint
        "teal" -> R.string.color_teal
        "brown" -> R.string.color_brown
        "graphite" -> R.string.color_graphite
        else -> R.string.color_gray
    },
)

private val FolderSymbol.label
    get() = when (this) {
        FolderSymbol.STAR -> R.string.symbol_star
        FolderSymbol.HEART -> R.string.symbol_heart
        FolderSymbol.LOCK -> R.string.symbol_lock
        FolderSymbol.CAMERA -> R.string.symbol_camera
        FolderSymbol.MUSIC -> R.string.symbol_music
        FolderSymbol.VIDEO -> R.string.symbol_video
        FolderSymbol.CODE -> R.string.symbol_code
        FolderSymbol.WORK -> R.string.symbol_work
        FolderSymbol.DOCUMENTS -> R.string.symbol_documents
        FolderSymbol.DOWNLOADS -> R.string.symbol_downloads
        FolderSymbol.PERSONAL -> R.string.symbol_personal
    }

@Composable
fun ColorDot(color: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.RadioButton, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(34.dp).background(Color(color), CircleShape)
                .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Icon(PdIcons.Check, null, Modifier.size(18.dp), tint = Color.White) }
    }
}

@Composable
private fun FolderLookSheet(nodes: List<FileNode>, actions: FileActionsViewModel) {
    val current = LocalFolderStyles.current[nodes.first().key]
    val settings = LocalAppSettings.current
    val standard = settings.folderColor ?: FolderPalette.SKY_BLUE_ARGB
    var color by remember { mutableStateOf(current?.color) }
    var symbol by remember { mutableStateOf(FolderSymbol.of(current?.symbol)) }
    var custom by remember { mutableStateOf(false) }

    PdSheet(actions::dismiss) {
        SheetTitle(stringResource(R.string.action_folder_look), itemsLabel(nodes))
        FolderIcon(Modifier.width(132.dp).align(Alignment.CenterHorizontally), color ?: standard, symbol)
        Spacer(Modifier.height(Space.md))
        if (custom) {
            ColorPicker(color ?: standard, { color = it }, Modifier.padding(horizontal = Space.xl))
            TextButton({ custom = false }, Modifier.padding(horizontal = Space.md)) { Text(stringResource(R.string.color_presets)) }
        } else {
            FlowRow(Modifier.padding(horizontal = Space.md)) {
                FolderColors.presets.forEach { (id, value) -> ColorDot(value, colorName(id), (color ?: standard) == value) { color = value } }
            }
            val recent = settings.recentColors.filter { c -> FolderColors.presets.none { it.second == c } }
            if (recent.isNotEmpty()) {
                Text(stringResource(R.string.color_recent), Modifier.padding(horizontal = Space.xl, vertical = Space.xs), style = MaterialTheme.typography.labelMedium)
                FlowRow(Modifier.padding(horizontal = Space.md)) { recent.forEach { c -> ColorDot(c, hex(c), color == c) { color = c } } }
            }
            TextButton({ custom = true }, Modifier.padding(horizontal = Space.md)) { Text(stringResource(R.string.color_custom)) }
        }
        Text(stringResource(R.string.folder_symbol), Modifier.padding(horizontal = Space.xl, vertical = Space.xs), style = MaterialTheme.typography.titleSmall)
        FlowRow(Modifier.padding(horizontal = Space.lg), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            FilterChip(symbol == null, { symbol = null }, { Text(stringResource(R.string.symbol_none)) })
            FolderSymbol.entries.forEach { s ->
                FilterChip(symbol == s, { symbol = s }, { Text(stringResource(s.label)) }, leadingIcon = { Icon(s.icon, null, Modifier.size(18.dp)) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(Space.xl), Arrangement.spacedBy(Space.md)) {
            OutlinedButton({ actions.setFolderLook(nodes, null, null); actions.dismiss() }, Modifier.weight(1f), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_reset)) }
            Button({ actions.setFolderLook(nodes, color, symbol?.name); actions.dismiss() }, Modifier.weight(1f), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_apply)) }
        }
    }
}

fun hex(color: Int) = "#%06X".format(color and 0xFFFFFF)

/** Saturation/brightness field, hue slider and hex entry, all editing the same colour. */
@Composable
fun ColorPicker(color: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) } }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var saturation by remember { mutableFloatStateOf(start[1]) }
    var brightness by remember { mutableFloatStateOf(start[2]) }
    var text by remember { mutableStateOf(hex(color)) }
    fun emit() {
        val c = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))
        text = hex(c)
        onChange(c)
    }
    fun pick(at: Offset, width: Int, height: Int) {
        saturation = (at.x / width).coerceIn(0f, 1f)
        brightness = 1 - (at.y / height).coerceIn(0f, 1f)
        emit()
    }
    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(150.dp).clip(MaterialTheme.shapes.small)
                .pointerInput(Unit) { detectTapGestures { pick(it, size.width, size.height) } }
                .pointerInput(Unit) { detectDragGestures { change, _ -> change.consume(); pick(change.position, size.width, size.height) } },
        ) {
            drawRect(Color.hsv(hue, 1f, 1f))
            drawRect(Brush.horizontalGradient(listOf(Color.White, Color.Transparent)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val at = Offset(saturation * size.width, (1 - brightness) * size.height)
            drawCircle(Color.White, 10.dp.toPx(), at, style = Stroke(3.dp.toPx()))
            drawCircle(Color.Black.copy(alpha = 0.5f), 12.dp.toPx(), at, style = Stroke(1.dp.toPx()))
        }
        Labeled(R.string.color_hue) { Slider(hue, { hue = it; emit() }, valueRange = 0f..359f) }
        Labeled(R.string.color_saturation) { Slider(saturation, { saturation = it; emit() }) }
        Labeled(R.string.color_brightness) { Slider(brightness, { brightness = it; emit() }) }
        val parsed = parseHex(text)
        OutlinedTextField(
            text,
            { value ->
                text = value
                parseHex(value)?.let { c ->
                    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(c, it) }
                    hue = hsv[0]
                    saturation = hsv[1]
                    brightness = hsv[2]
                    onChange(c)
                }
            },
            Modifier.fillMaxWidth(), label = { Text("HEX") }, singleLine = true, isError = parsed == null,
        )
    }
}

@Composable
private fun Labeled(label: Int, content: @Composable () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(stringResource(label), Modifier.width(96.dp), style = MaterialTheme.typography.bodySmall)
    content()
}

fun parseHex(text: String): Int? {
    val digits = text.trim().removePrefix("#")
    if (digits.length != 6 || digits.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) return null
    return (0xFF000000 or digits.toLong(16)).toInt()
}

@Composable
private fun CompressDialog(nodes: List<FileNode>, actions: FileActionsViewModel) {
    val settings = LocalAppSettings.current
    val initial = if (nodes.size == 1) FileNames.split(nodes.first().name).first else stringResource(R.string.archive_default_name)
    var name by remember { mutableStateOf(initial) }
    var format by remember { mutableStateOf(ArchiveFormat.entries.firstOrNull { it.extension == settings.archiveFormat && it.canCreate } ?: ArchiveFormat.ZIP) }
    var level by remember { mutableFloatStateOf(settings.compressionLevel.toFloat()) }
    var password by remember { mutableStateOf("") }
    val problem = nameProblem(name)
    val local = nodes.all { it.ref is StorageRef.Local }
    val formats = ArchiveFormat.entries.filter {
        it.canCreate && (it != ArchiveFormat.GZIP || (nodes.size == 1 && !nodes.first().isDirectory)) && (it != ArchiveFormat.SEVEN_Z || local)
    }
    AlertDialog(
        actions::dismiss,
        title = { Text(stringResource(R.string.compress_title, itemsLabel(nodes)), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.name_label)) }, singleLine = true, isError = problem != null, supportingText = problem?.let { { Text(it) } }, suffix = { Text("." + format.extension) })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    formats.forEach { FilterChip(format == it, { format = it }, { Text(it.extension.uppercase()) }) }
                }
                if (format != ArchiveFormat.TAR) {
                    Text(stringResource(R.string.compress_level, level.toInt()), Modifier.padding(top = Space.sm), style = MaterialTheme.typography.bodyMedium)
                    Slider(level, { level = it }, valueRange = (if (format == ArchiveFormat.ZIP) 0f else 1f)..9f, steps = if (format == ArchiveFormat.ZIP) 8 else 7)
                    Text(stringResource(R.string.compress_level_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (format.canEncrypt) {
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().padding(top = Space.sm), label = { Text(stringResource(R.string.compress_password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), supportingText = { Text(stringResource(R.string.compress_password_hint)) })
                }
            }
        },
        confirmButton = {
            TextButton(
                {
                    actions.compress(
                        nodes, ArchiveOptions(name = "${name.trim()}.${format.extension}", format = format.extension, level = level.toInt()),
                        password.takeIf { format.canEncrypt },
                    )
                },
                enabled = problem == null,
            ) { Text(stringResource(R.string.action_compress)) }
        },
        dismissButton = { TextButton(actions::dismiss) { Text(stringResource(R.string.action_cancel)) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
}

/** Side-by-side comparison of the two files that want the same name. */
@Composable
fun ConflictDialog(conflict: Conflict, displayPath: (StorageRef) -> String, onDecide: (ConflictDecision) -> Unit) {
    var all by remember(conflict) { mutableStateOf(false) }
    var renaming by remember(conflict) { mutableStateOf(false) }
    val incoming = conflict.incoming
    val merging = incoming.isDirectory && conflict.existing.isDirectory
    if (renaming) {
        RenameDialog(incoming, { renaming = false }) { onDecide(ConflictDecision(ConflictAction.RENAME, it.trim())) }
        return
    }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(if (merging) R.string.conflict_folder_title else R.string.conflict_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(displayPath(conflict.targetFolder), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ConflictSide(stringResource(R.string.conflict_incoming), incoming)
                ConflictSide(stringResource(R.string.conflict_existing), conflict.existing)
                Row(Modifier.fillMaxWidth().clickable { all = !all }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(all, null, Modifier.padding(end = Space.md))
                    Text(stringResource(R.string.conflict_apply_all), style = MaterialTheme.typography.bodyMedium)
                }
                @Composable
                fun choice(label: Int, action: ConflictAction) =
                    OutlinedButton({ onDecide(ConflictDecision(action, applyToAll = all)) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) { Text(stringResource(label)) }
                Button({ onDecide(ConflictDecision(ConflictAction.KEEP_BOTH, applyToAll = all)) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.conflict_keep_both)) }
                choice(R.string.conflict_skip, ConflictAction.SKIP)
                choice(if (merging) R.string.conflict_merge else R.string.conflict_replace, ConflictAction.REPLACE)
                OutlinedButton({ renaming = true }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.conflict_rename)) }
            }
        },
        confirmButton = { TextButton({ onDecide(ConflictDecision(ConflictAction.CANCEL)) }) { Text(stringResource(R.string.conflict_cancel)) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
}

@Composable
private fun ConflictSide(label: String, node: FileNode) {
    Column(Modifier.padding(vertical = Space.xs)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        FileRow(node, FileItemCallbacks({}, {}, null), summary = fileSummary(node, detailed = true))
    }
}

/** A conflict raised outside the transfer queue, for example while restoring from the Recycle Bin. */
class ConflictPromptState(val conflict: Conflict, val onDecide: (ConflictDecision) -> Unit)
