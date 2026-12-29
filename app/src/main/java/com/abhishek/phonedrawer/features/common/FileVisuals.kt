package com.abhishek.phonedrawer.features.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.datastore.RowDensity
import com.abhishek.phonedrawer.core.datastore.ViewMode
import com.abhishek.phonedrawer.core.designsystem.FolderIcon
import com.abhishek.phonedrawer.core.designsystem.FolderPalette
import com.abhishek.phonedrawer.core.designsystem.FolderSymbol
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.LocalMotion
import com.abhishek.phonedrawer.core.designsystem.Motion
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.SelectionMark
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.TintedIcon
import com.abhishek.phonedrawer.core.designsystem.pressScale
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.media.ThumbnailRequest
import com.abhishek.phonedrawer.data.files.FolderStyle

/** Provided at the root so that every folder icon follows individual customisation. */
val LocalFolderStyles = staticCompositionLocalOf<Map<String, FolderStyle>> { emptyMap() }
val LocalFavoriteKeys = staticCompositionLocalOf<Set<String>> { emptySet() }

object TypeColors {
    val purple = Color(0xFF7C5CE0)
    val coral = Color(0xFFEB5545)
    val orange = Color(0xFFE8792B)
    val blue = Color(0xFF1F7AE8)
    val indigo = Color(0xFF4B5FD6)
    val red = Color(0xFFD93636)
    val green = Color(0xFF2E9E57)
    val amber = Color(0xFFC98A0C)
    val pink = Color(0xFFD9488F)
    val teal = Color(0xFF14918F)
    val gold = Color(0xFFC79A12)
    val cyan = Color(0xFF0C93B4)
    val slate = Color(0xFF64748B)
}

val FileType.icon: ImageVector
    get() = when (this) {
        FileType.FOLDER -> PdIcons.Folder
        FileType.IMAGE -> PdIcons.Image
        FileType.VIDEO -> PdIcons.Video
        FileType.AUDIO -> PdIcons.Music
        FileType.PDF -> PdIcons.Pdf
        FileType.DOCUMENT, FileType.TEXT -> PdIcons.Document
        FileType.SPREADSHEET -> PdIcons.Sheet
        FileType.PRESENTATION -> PdIcons.Slides
        FileType.EBOOK -> PdIcons.Book
        FileType.CODE -> PdIcons.Code
        FileType.APK -> PdIcons.Apk
        FileType.ARCHIVE -> PdIcons.Archive
        FileType.OTHER -> PdIcons.File
    }

val FileType.color: Color
    get() = when (this) {
        FileType.FOLDER -> TypeColors.blue
        FileType.IMAGE -> TypeColors.purple
        FileType.VIDEO -> TypeColors.coral
        FileType.AUDIO -> TypeColors.orange
        FileType.PDF -> TypeColors.red
        FileType.DOCUMENT, FileType.TEXT -> TypeColors.indigo
        FileType.SPREADSHEET -> TypeColors.green
        FileType.PRESENTATION -> TypeColors.orange
        FileType.EBOOK -> TypeColors.teal
        FileType.CODE -> TypeColors.cyan
        FileType.APK -> TypeColors.green
        FileType.ARCHIVE -> TypeColors.amber
        FileType.OTHER -> TypeColors.slate
    }

val FileType.label: Int
    get() = when (this) {
        FileType.FOLDER -> R.string.type_folder
        FileType.IMAGE -> R.string.type_image
        FileType.VIDEO -> R.string.type_video
        FileType.AUDIO -> R.string.type_audio
        FileType.PDF -> R.string.type_pdf
        FileType.DOCUMENT -> R.string.type_document
        FileType.SPREADSHEET -> R.string.type_spreadsheet
        FileType.PRESENTATION -> R.string.type_presentation
        FileType.EBOOK -> R.string.type_ebook
        FileType.TEXT -> R.string.type_text
        FileType.CODE -> R.string.type_code
        FileType.APK -> R.string.type_apk
        FileType.ARCHIVE -> R.string.type_archive
        FileType.OTHER -> R.string.type_other
    }

/** File name as the user wants to see it. */
@Composable
fun displayName(node: FileNode): String =
    if (LocalAppSettings.current.showExtensions || node.isDirectory) node.name else FileNames.split(node.name).first

@Composable
fun StyledFolderIcon(key: String, modifier: Modifier = Modifier) {
    val style = LocalFolderStyles.current[key]
    FolderIcon(
        modifier,
        color = style?.color ?: LocalAppSettings.current.folderColor ?: FolderPalette.SKY_BLUE_ARGB,
        symbol = FolderSymbol.of(style?.symbol),
    )
}

/** Real preview when one exists, otherwise a type icon. Never a placeholder that pretends to be a preview. */
@Composable
fun FilePreview(node: FileNode, modifier: Modifier = Modifier, iconSize: Dp = 40.dp, corner: Dp = 10.dp) {
    val settings = LocalAppSettings.current
    if (node.isDirectory) {
        Box(modifier, contentAlignment = Alignment.Center) { StyledFolderIcon(node.key, Modifier.width(iconSize * 1.08f)) }
        return
    }
    val model = remember(node.key, node.lastModified) { ThumbnailRequest.modelFor(node) }
    var loaded by remember(node.key, node.lastModified) { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(corner)), contentAlignment = Alignment.Center) {
        if (!loaded) TintedIcon(node.type.icon, node.type.color, container = iconSize, glyph = iconSize * 0.55f)
        if (model != null && settings.showThumbnails && !settings.hidePreviews) {
            AsyncImage(
                model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                onSuccess = { loaded = true }, onError = { loaded = false },
            )
            if (loaded && node.type == FileType.VIDEO) {
                Box(Modifier.size(iconSize * 0.5f).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                    Icon(PdIcons.Play, null, Modifier.size(iconSize * 0.3f), tint = Color.White)
                }
            }
        }
    }
}

/** Second line of a row: size, date and, where useful, the item count, duration or location. */
@Composable
fun fileSummary(node: FileNode, detailed: Boolean = false, location: Boolean = false, useAdded: Boolean = false): String {
    val context = LocalContext.current
    val parts = ArrayList<String>(4)
    if (node.isDirectory) {
        node.childCount?.let { parts += pluralStringResource(R.plurals.items, it, it) }
        if (node.size > 0) parts += Formats.size(context, node.size)
    } else {
        parts += Formats.size(context, node.size)
    }
    node.durationMs?.let { parts += Formats.duration(it) }
    val time = if (useAdded) node.addedAt ?: node.lastModified else node.lastModified
    if (time > 0) parts += if (detailed) Formats.dateTime(context, time) else Formats.shortDate(context, time)
    if (location) node.parentPath?.let { parts += it.substringAfterLast('/') }
    return parts.joinToString("  ·  ")
}

data class FileItemCallbacks(
    val onClick: (FileNode) -> Unit,
    val onLongClick: (FileNode) -> Unit,
    val onMenu: ((FileNode) -> Unit)?,
)

@Composable
private fun selectionBackground(selected: Boolean, highlighted: Boolean): Color {
    val target = when {
        selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
        highlighted -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.28f)
        else -> Color.Transparent
    }
    val color by animateColorAsState(target, tween(if (LocalMotion.current) Motion.STANDARD else 0), label = "row")
    return color
}

@Composable
fun FileRow(
    node: FileNode,
    callbacks: FileItemCallbacks,
    modifier: Modifier = Modifier,
    mode: ViewMode = ViewMode.LIST,
    selected: Boolean = false,
    selecting: Boolean = false,
    highlighted: Boolean = false,
    location: Boolean = false,
    useAdded: Boolean = false,
    summary: String? = null,
) {
    val settings = LocalAppSettings.current
    val compact = mode == ViewMode.COMPACT
    val dense = compact || settings.density == RowDensity.COMPACT
    val icon = (if (compact) 30.dp else if (mode == ViewMode.DETAILED) 48.dp else 42.dp) * settings.iconScale
    val source = remember { MutableInteractionSource() }
    val name = displayName(node)
    val description = summary ?: fileSummary(node, mode == ViewMode.DETAILED, location, useAdded)
    Row(
        modifier.fillMaxWidth().padding(horizontal = Space.sm).clip(MaterialTheme.shapes.small)
            .background(selectionBackground(selected, highlighted))
            .combinedClickable(source, ripple(), onClick = { callbacks.onClick(node) }, onLongClick = { callbacks.onLongClick(node) })
            .semantics(mergeDescendants = true) { this.selected = selected }
            .heightIn(min = if (dense) 48.dp else 60.dp)
            .padding(start = Space.sm, top = if (dense) 4.dp else Space.sm, bottom = if (dense) 4.dp else Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            FilePreview(node, Modifier.size(icon), iconSize = icon)
            if (selecting) SelectionMark(selected, Modifier.align(Alignment.BottomEnd))
        }
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    maxLines = if (compact) 1 else 2, overflow = if (compact) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
                )
                if (node.key in LocalFavoriteKeys.current) {
                    Icon(PdIcons.StarFilled, stringResource(R.string.favorite_mark), Modifier.padding(start = 6.dp).size(14.dp), tint = TypeColors.gold)
                }
            }
            if (!compact && description.isNotEmpty()) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (compact) {
            Text(
                if (node.isDirectory) "" else Formats.size(LocalContext.current, node.size), Modifier.padding(horizontal = Space.sm),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (callbacks.onMenu != null && !selecting) {
            PdIconButton(PdIcons.More, stringResource(R.string.more_for, name), { callbacks.onMenu.invoke(node) }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Spacer(Modifier.width(Space.md))
        }
    }
}

@Composable
fun FileGridCell(
    node: FileNode,
    callbacks: FileItemCallbacks,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selecting: Boolean = false,
    highlighted: Boolean = false,
    useAdded: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val name = displayName(node)
    val context = LocalContext.current
    Column(
        modifier.scale(pressScale(source)).clip(MaterialTheme.shapes.small).background(selectionBackground(selected, highlighted))
            .combinedClickable(source, ripple(), onClick = { callbacks.onClick(node) }, onLongClick = { callbacks.onLongClick(node) })
            .semantics(mergeDescendants = true) { this.selected = selected }.padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.12f), contentAlignment = Alignment.Center) {
            if (node.isDirectory) {
                StyledFolderIcon(node.key, Modifier.fillMaxWidth(0.82f))
            } else {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small))
                FilePreview(node, Modifier.fillMaxSize(), iconSize = 46.dp, corner = 12.dp)
            }
            if (node.key in LocalFavoriteKeys.current) {
                Icon(PdIcons.StarFilled, stringResource(R.string.favorite_mark), Modifier.align(Alignment.TopStart).padding(6.dp).size(16.dp), tint = TypeColors.gold)
            }
            node.durationMs?.let {
                Text(
                    Formats.duration(it), Modifier.align(Alignment.BottomEnd).padding(5.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall, color = Color.White,
                )
            }
            if (selecting) {
                SelectionMark(selected, Modifier.align(Alignment.TopEnd).padding(5.dp))
            } else if (callbacks.onMenu != null) {
                PdIconButton(
                    PdIcons.More, stringResource(R.string.more_for, name), { callbacks.onMenu.invoke(node) },
                    Modifier.align(Alignment.TopEnd), tint = if (node.isDirectory) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Text(
            name, Modifier.padding(top = 5.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2, minLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        val line = when {
            node.isDirectory -> node.childCount?.let { pluralStringResource(R.plurals.items, it, it) }
            else -> Formats.size(context, node.size)
        }
        val time = if (useAdded) node.addedAt ?: node.lastModified else node.lastModified
        if (line != null) {
            Text(
                if (useAdded) "$line · ${Formats.shortDate(context, time)}" else line, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
