package com.abhishek.phonedrawer.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Phone Drawer's own icon set: 24-unit grid, 1.7 stroke, round joins, with an optional soft
 * fill layer that gives category icons their two-tone look under a single tint.
 */
object PdIcons {
    private fun icon(stroke: String, soft: String? = null, solid: String? = null, mirror: Boolean = false) = lazy(LazyThreadSafetyMode.NONE) {
        val ink = SolidColor(Color.Black)
        ImageVector.Builder("pd", 24.dp, 24.dp, 24f, 24f, autoMirror = mirror).apply {
            soft?.let { addPath(addPathNodes(it), fill = ink, fillAlpha = 0.18f) }
            if (stroke.isNotEmpty()) {
                addPath(
                    addPathNodes(stroke), stroke = ink, strokeLineWidth = 1.7f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
            solid?.let { addPath(addPathNodes(it), pathFillType = PathFillType.EvenOdd, fill = ink) }
        }.build()
    }

    private const val PAGE = "M7 3h6.5L19 8.5V19a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"
    private const val FOLD = "M13.5 3v4a1.5 1.5 0 0 0 1.5 1.5h4"
    private const val DOT = "a1.25 1.25 0 1 0 2.5 0a1.25 1.25 0 1 0-2.5 0z"

    // Navigation and structure
    val Home by icon("M4 10.8 12 4l8 6.8V18a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2zM9.5 20v-5a1 1 0 0 1 1-1h3a1 1 0 0 1 1 1v5", "M4 10.8 12 4l8 6.8V18a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z")
    val Folder by icon("M3 7a2 2 0 0 1 2-2h4l2.2 2.5H19a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM3 11h18", "M3 11h18v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    val FolderPlus by icon("M3 7a2 2 0 0 1 2-2h4l2.2 2.5H19a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM12 10.5v5M9.5 13h5")
    val FilePlus by icon("$PAGE$FOLD M12 12v5M9.5 14.5h5")
    val Menu by icon("M4 7h16M4 12h11M4 17h16")
    val Search by icon("M4 10.5a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0-13 0M15.3 15.3 20 20")
    val More by icon("", solid = "M10.75 5.5$DOT M10.75 12$DOT M10.75 18.5$DOT")
    val Back by icon("M20 12H4.5M10.5 6l-6 6 6 6", mirror = true)
    val Close by icon("M6 6l12 12M18 6 6 18")
    val Check by icon("M5 12.5 10 17.5 19 7")
    val ChevronRight by icon("M9.5 6l6 6-6 6", mirror = true)
    val ChevronDown by icon("M6 9.5l6 6 6-6")
    val ChevronUp by icon("M6 14.5l6-6 6 6")
    val Plus by icon("M12 5v14M5 12h14")
    val Minus by icon("M5 12h14")
    val Grid by icon("M5 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1zM15 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1zM5 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1zM15 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z")
    val ListView by icon("M9 6h11M9 12h11M9 18h11M4.5 6h.01M4.5 12h.01M4.5 18h.01")
    val Sort by icon("M7 5v14M3.5 15.5 7 19l3.5-3.5M13 7h7.5M13 12h5.5M13 17h3.5")
    val Filter by icon("M4 6h16M7 12h10M10 18h4")
    val Sliders by icon("M4 7h9M17 7h3M4 17h3M11 17h9M13 7a2 2 0 1 0 4 0a2 2 0 1 0-4 0M7 17a2 2 0 1 0 4 0a2 2 0 1 0-4 0")
    val Settings by icon("M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0M10.3 3.8h3.4l.5 2.3 1.6.9 2.2-.7 1.7 2.9-1.7 1.6v2.4l1.7 1.6-1.7 2.9-2.2-.7-1.6.9-.5 2.3h-3.4l-.5-2.3-1.6-.9-2.2.7-1.7-2.9L6 13.2v-2.4L4.3 9.2l1.7-2.9 2.2.7 1.6-.900z")
    val Palette by icon("M12 3.5a8.5 8.5 0 1 0 0 17c1.5 0 2-1 1.6-2.2-.5-1.5.4-2.8 2-2.8h2.2a2.7 2.7 0 0 0 2.7-2.7C20.5 7.5 16.7 3.5 12 3.5z", "M12 3.5a8.5 8.5 0 1 0 0 17c1.5 0 2-1 1.6-2.2-.5-1.5.4-2.8 2-2.8h2.2a2.7 2.7 0 0 0 2.7-2.7C20.5 7.5 16.7 3.5 12 3.5z", "M6.5 11.5$DOT M9 7.7$DOT M13.8 7.7$DOT")
    val Help by icon("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0M9.7 9.5a2.4 2.4 0 1 1 3.5 2.2c-.8.4-1.2.9-1.2 1.8M12 16.7h.01")
    val Info by icon("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0M12 11v5.5M12 7.7h.01")
    val Warning by icon("M10.3 4.7 3 17.3A2 2 0 0 0 4.7 20.3h14.6a2 2 0 0 0 1.7-3L13.7 4.7a2 2 0 0 0-3.4 0zM12 9.5v4M12 17h.01", "M10.3 4.7 3 17.3A2 2 0 0 0 4.7 20.3h14.6a2 2 0 0 0 1.7-3L13.7 4.7a2 2 0 0 0-3.4 0z")
    val Globe by icon("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0M3.5 12h17M12 3.5c2.5 2.5 3.5 5.3 3.5 8.5s-1 6-3.5 8.5c-2.5-2.5-3.5-5.3-3.5-8.5s1-6 3.5-8.5z")
    val Tabs by icon("M8 8h10a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2zM4 15V6a2 2 0 0 1 2-2h10", "M8 8h10a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2z")
    val Panes by icon("M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM12 5v14", "M12 5h7a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-7z")
    val Swap by icon("M4 8.5h14M14.5 5 18 8.5 14.5 12M20 15.5H6M9.5 12 6 15.5 9.5 19")

    // File types and categories
    val File by icon("$PAGE$FOLD", PAGE)
    val Image by icon("M6 4h12a2.5 2.5 0 0 1 2.5 2.5v11A2.5 2.5 0 0 1 18 20H6a2.5 2.5 0 0 1-2.5-2.5v-11A2.5 2.5 0 0 1 6 4zM4 16.5l4.3-4.3a1.5 1.5 0 0 1 2.1 0l4.6 4.6M13.5 15.3l1.7-1.7a1.5 1.5 0 0 1 2.1 0l3 3M14 8.7a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0-2.6 0", "M4 16.5l4.3-4.3a1.5 1.5 0 0 1 2.1 0l7.6 7.8H6a2.5 2.5 0 0 1-2.5-2.5z")
    val Video by icon("M5.5 5.5h9a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2zM16.5 10.5l4-2.5v8l-4-2.5", "M5.5 5.5h9a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2z")
    val Audio by icon("M4 10v4M8 6.5v11M12 4v16M16 7.5v9M20 10.5v3")
    val Music by icon("M9 17.5V6l10.5-2.2v11.5M4 17.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0M14.5 15.3a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0", "M9 6l10.5-2.2v3.7L9 9.7zM4 17.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0M14.5 15.3a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0")
    val Download by icon("M12 4v11M7.5 11 12 15.5 16.5 11M4.5 17v1a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2v-1")
    val Document by icon("$PAGE$FOLD M8.5 12.5h7M8.5 16h4.5", PAGE)
    val Pdf by icon("$PAGE$FOLD M8.3 16.8c2-1 3.7-3.7 3.9-6.1.1-1-1.2-1-1.1 0 .3 2.5 2.1 4.6 4.5 5 .9.1.9-1 0-1.1-2.3-.2-5 .5-6.9 1.7-.8.6-1 .8-.4.5z", PAGE)
    val Sheet by icon("$PAGE$FOLD M8 12.5h8v5H8zM8 15h8M12 12.5v5", PAGE)
    val Slides by icon("M4 5h16M5.5 5v9a1.5 1.5 0 0 0 1.5 1.5h10a1.5 1.5 0 0 0 1.5-1.5V5M12 15.5V18M8.5 20.5 12 18l3.5 2.5M9 12v-2M12 12V8M15 12v-3", "M5.5 5h13v9a1.5 1.5 0 0 1-1.5 1.5H7a1.5 1.5 0 0 1-1.5-1.5z")
    val Book by icon("M12 6.5C10.5 5 8 4.5 4 4.5v13c4 0 6.5.5 8 2 1.5-1.5 4-2 8-2v-13c-4 0-6.5.500-8 2zM12 6.5v13", "M12 6.5C10.5 5 8 4.5 4 4.5v13c4 0 6.5.5 8 2z")
    val Code by icon("M8.5 7.5 4 12l4.5 4.5M15.5 7.5 20 12l-4.5 4.5M13.5 5l-3 14")
    val Apk by icon("M6 10.5a6 6 0 0 1 12 0zM6 12.5h12v5a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2zM8.2 6 6.7 3.7M15.8 6l1.5-2.3", "M6 12.5h12v5a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2z", "M8.7 8.6a.8.8 0 1 0 1.6 0a.8.8 0 1 0-1.6 0zM13.7 8.6a.8.8 0 1 0 1.6 0a.8.8 0 1 0-1.6 0z")
    val Archive by icon("M5 4h14a1.5 1.5 0 0 1 1.5 1.5V8h-17V5.5A1.5 1.5 0 0 1 5 4zM4.5 8v9.5A2.5 2.5 0 0 0 7 20h10a2.5 2.5 0 0 0 2.5-2.5V8M9.5 12h5", "M4.5 8h15v9.5A2.5 2.5 0 0 1 17 20H7a2.5 2.5 0 0 1-2.5-2.5z")
    val Screenshot by icon("M9 3h6a2.5 2.5 0 0 1 2.5 2.5v13A2.5 2.5 0 0 1 15 21H9a2.5 2.5 0 0 1-2.5-2.5v-13A2.5 2.5 0 0 1 9 3zM9.5 9V7.5a1 1 0 0 1 1-1H12M14.5 15v1.5a1 1 0 0 1-1 1H12", "M9 3h6a2.5 2.5 0 0 1 2.5 2.5v13A2.5 2.5 0 0 1 15 21H9a2.5 2.5 0 0 1-2.5-2.5v-13A2.5 2.5 0 0 1 9 3z")
    val Camera by icon("M4 8.5a2 2 0 0 1 2-2h1.5L9 4.5h6l1.5 2H18a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2zM8.7 12.5a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0-6.6 0", "M4 8.5a2 2 0 0 1 2-2h1.5L9 4.5h6l1.5 2H18a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z")
    private const val STAR = "M12 3.7l2.5 5.2 5.7.8-4.1 4 1 5.7-5.1-2.7-5.1 2.7 1-5.7-4.1-4 5.7-.8z"
    val Star by icon(STAR, STAR)
    val StarFilled by icon(STAR, solid = STAR)
    val Clock by icon("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0M12 7v5l3.5 2", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0")
    val History by icon("M4 12a8 8 0 1 0 2.5-5.8L4 8.5M4 4v4.5h4.5M12 8v4.2l3 1.8")

    // Actions
    val Copy by icon("M10 8h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-8a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2zM5 16a1.5 1.5 0 0 1-1-1.5V6a2 2 0 0 1 2-2h8.5A1.5 1.5 0 0 1 16 5")
    val Cut by icon("M4 18a2.3 2.3 0 1 0 4.6 0a2.3 2.3 0 1 0-4.6 0M15.4 18a2.3 2.3 0 1 0 4.6 0a2.3 2.3 0 1 0-4.6 0M7.6 16.2 17 4M16.4 16.2 7 4")
    val Paste by icon("M9 5H7a2 2 0 0 0-2 2v11a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2M10 3.5h4a1 1 0 0 1 1 1V6a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1V4.5a1 1 0 0 1 1-1zM12 10.5v5.5M9.5 13.5 12 16l2.5-2.5")
    val Move by icon("M3 7a2 2 0 0 1 2-2h4l2.2 2.5H19a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM8 13h7.5M12.7 10.2 15.5 13l-2.8 2.8")
    val Rename by icon("M4 20l1-4L16 5a2 2 0 0 1 3 3L8 19zM14 7l3 3")
    val Trash by icon("M4.5 7h15M9.5 7V5a1 1 0 0 1 1-1h3a1 1 0 0 1 1 1v2M6.5 7l.8 11.2A2 2 0 0 0 9.3 20h5.4a2 2 0 0 0 2-1.8L17.5 7M10.3 11v5M13.7 11v5", "M6.5 7l.8 11.2A2 2 0 0 0 9.3 20h5.4a2 2 0 0 0 2-1.8L17.5 7z")
    val TrashForever by icon("M4.5 7h15M9.5 7V5a1 1 0 0 1 1-1h3a1 1 0 0 1 1 1v2M6.5 7l.8 11.2A2 2 0 0 0 9.3 20h5.4a2 2 0 0 0 2-1.8L17.5 7M10.2 11.5l3.6 4M13.8 11.5l-3.6 4")
    val Restore by icon("M4 12a8 8 0 1 0 2.5-5.8L4 8.5M4 4v4.5h4.5")
    val Share by icon("M15.5 6a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0M3.5 12a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0M15.5 18a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0M8.2 10.8l7.6-3.6M8.2 13.2l7.6 3.6")
    val OpenWith by icon("M13.5 4.5h6v6M19.5 4.5 11 13M17.5 14v3.5a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2H10")
    val SelectAll by icon("M6 4h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM8 12.3l2.8 2.7L16 9.3")
    val Invert by icon("M6 4h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM4.5 19.5l15-15", solid = "M19.4 4.6 4.6 19.4C5 19.8 5.5 20 6 20h12a2 2 0 0 0 2-2V6c0-.5-.2-1-.6-1.4z")
    val Pin by icon("M9 4h6l-.7 6 3.2 3v1.5h-11V13l3.2-3zM12 14.5V20", "M9 4h6l-.7 6 3.2 3v1.5h-11V13l3.2-3z")
    val Tag by icon("M4 5.5A1.5 1.5 0 0 1 5.5 4h6l8 8a2 2 0 0 1 0 2.8l-4.7 4.7a2 2 0 0 1-2.8 0l-8-8zM8.3 8.3h.01", "M4 5.5A1.5 1.5 0 0 1 5.5 4h6l8 8a2 2 0 0 1 0 2.8l-4.7 4.7a2 2 0 0 1-2.8 0l-8-8z")
    val Refresh by icon("M20 11a8 8 0 0 0-14.5-3.5L4 9.5M4 5v4.5h4.5M4 13a8 8 0 0 0 14.5 3.5l1.5-2M20 19v-4.5h-4.5")
    val Save by icon("M6 4h10l4 4v10a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM8 4v4.5h6.5V4M7.5 20v-6h9v6")
    val Undo by icon("M8.5 5 4.5 9l4 4M4.5 9H14a5 5 0 0 1 0 10H8")
    val Redo by icon("M15.5 5l4 4-4 4M19.5 9H10a5 5 0 0 0 0 10h6")
    val Wrap by icon("M4 6h16M4 12h12.5a3 3 0 0 1 0 6H12M14 15.5 11.5 18l2.5 2.5M4 18h3.5")
    val Eye by icon("M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12zM9.2 12a2.8 2.8 0 1 0 5.6 0a2.8 2.8 0 1 0-5.6 0")
    val Bookmark by icon("M7 4h10a1.5 1.5 0 0 1 1.5 1.5V20L12 15.8 5.5 20V5.5A1.5 1.5 0 0 1 7 4z")
    val BookmarkFilled by icon("M7 4h10a1.5 1.5 0 0 1 1.5 1.5V20L12 15.8 5.5 20V5.5A1.5 1.5 0 0 1 7 4z", solid = "M7 4h10a1.5 1.5 0 0 1 1.5 1.5V20L12 15.8 5.5 20V5.5A1.5 1.5 0 0 1 7 4z")

    // Storage, tools and security
    val Storage by icon("M6 3.5h12a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2zM4 14.5h16M8 17.5h.01M12 17.5h4", "M4 14.5h16v4a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z")
    val SdCard by icon("M10 3.5h7a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V8.5zM10.5 7v2.5M13 7v2.5M15.5 7v2.5", "M10 3.5h7a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V8.5z")
    val Usb by icon("M12 20V5M9.5 7 12 4l2.5 3M12 15.5l-4.5-2.3V10M12 13l4.5-2.3V8.5M10.5 20a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0M6.3 8.8h2.4M15.3 7.2h2.4")
    val Chart by icon("M12 3.5v8.5h8.5A8.5 8.5 0 1 1 12 3.5zM15.5 4.2a8.5 8.5 0 0 1 4.3 4.3h-4.3z", "M12 3.5v8.5h8.5A8.5 8.5 0 1 1 12 3.5z")
    val Broom by icon("M19.5 4.5l-7 7M10.5 9.5l4 4c.6 2.5-.5 5-2.5 6.5L4 12c1.5-2 4-3.1 6.5-2.5zM6.8 14.8l2-2M9.3 17.3l2-2", "M10.5 9.5l4 4c.6 2.5-.5 5-2.5 6.5L4 12c1.5-2 4-3.1 6.5-2.5z")
    val Duplicate by icon("M10 4h6l4 4v7a2 2 0 0 1-2 2h-8a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM5 8v10a2 2 0 0 0 2 2h8", "M10 4h6l4 4v7a2 2 0 0 1-2 2h-8a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z")
    val Weight by icon("M7.5 9h9l2.5 9.5a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 18.5zM9.5 6.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0", "M7.5 9h9l2.5 9.5a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 18.5z")
    val Transfer by icon("M8 20V5M4.5 8.5 8 5l3.5 3.5M16 4v15M12.5 15.5 16 19l3.5-3.5")
    val Bolt by icon("M13 3.5 5.5 13.5H11l-1 7 7.5-10H12z", "M13 3.5 5.5 13.5H11l-1 7 7.5-10H12z")
    val Tools by icon("M14.5 6.5a4 4 0 0 1 5-2l-2.7 2.7.5 2 2 .5L22 7a4 4 0 0 1-5.5 4.7L8 20.2a2 2 0 0 1-3-3l8.5-8.5a4 4 0 0 1 1-2.2z")
    val Lock by icon("M7 10.5h10a2 2 0 0 1 2 2V18a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-5.5a2 2 0 0 1 2-2zM8 10.5V8a4 4 0 0 1 8 0v2.5M12 14.2v2", "M7 10.5h10a2 2 0 0 1 2 2V18a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-5.5a2 2 0 0 1 2-2z")
    val Key by icon("M4 15.5a4 4 0 1 0 8 0a4 4 0 1 0-8 0M10.9 12.7 19.5 4M16 7.5l2.5 2.5M13.5 10l1.5 1.5")
    val Fingerprint by icon("M6 9a6.5 6.5 0 0 1 12 1.5c.3 1.5.2 3.5 0 5M5.5 13c.2 1.5 0 3-.5 4.5M8.5 19.5c1-2 1.2-4.5 1-7.5a2.5 2.5 0 0 1 5 0c.2 3-.1 5.5-1 8M12 12.5c.1 3-.2 5-.9 7.5M17.2 18.5l-.4 1.2")
    val Shield by icon("M12 3.5l7 2.7v5.3c0 4.3-2.8 7.5-7 9-4.2-1.5-7-4.7-7-9V6.2zM9 12l2.2 2.2L15.2 10", "M12 3.5l7 2.7v5.3c0 4.3-2.8 7.5-7 9-4.2-1.5-7-4.7-7-9V6.2z")
    val Hash by icon("M9.5 4 7.5 20M16.5 4l-2 16M4.5 9h16M3.5 15h16")
    val Compare by icon("M10.5 5H6a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h4.5M13.5 5H18a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-4.5M12 3v18", "M12 5h6a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-6z")
    val Split by icon("M12 20v-6L6 8M12 14l6-6M6 12V8h4M18 12V8h-4M12 4v3")
    val Merge by icon("M6 20l6-6 6 6M12 14V4M8.5 7.5 12 4l3.5 3.5")
    val Hex by icon("M12 3.5 19.5 8v8L12 20.5 4.5 16V8zM9.5 10v4M9.5 12h5M14.5 10v4")
    val Braces by icon("M9 4.5H8a2 2 0 0 0-2 2v3A2.5 2.5 0 0 1 4 12a2.5 2.5 0 0 1 2 2.5v3a2 2 0 0 0 2 2h1M15 4.5h1a2 2 0 0 1 2 2v3a2.5 2.5 0 0 0 2 2.5 2.5 2.5 0 0 0-2 2.5v3a2 2 0 0 1-2 2h-1")
    val Sync by icon("M4 9.5h12.5M13 6l3.5 3.5L13 13M20 14.5H7.5M11 11l-3.5 3.5L11 18", mirror = true)
    val Backup by icon("M12 15V5M8 9l4-4 4 4M4.5 13.5V17a3 3 0 0 0 3 3h9a3 3 0 0 0 3-3v-3.5")

    // Media
    val Play by icon("", solid = "M8 5.2c0-1 1.1-1.6 2-1.1l9 6.8c.8.5.8 1.7 0 2.2l-9 6.8c-.9.5-2-.1-2-1.1z")
    val Pause by icon("", solid = "M8 5h1.5a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM14.5 5H16a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-1.5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z")
    val Next by icon("M18 6v12", solid = "M6 6.2c0-.8.9-1.3 1.6-.8l8 5.8c.6.4.6 1.2 0 1.6l-8 5.8c-.7.5-1.6 0-1.6-.8z")
    val Previous by icon("M6 6v12", solid = "M18 6.2c0-.8-.9-1.3-1.6-.8l-8 5.8c-.6.4-.6 1.2 0 1.6l8 5.8c.7.5 1.6 0 1.6-.8z")
    val Forward by icon("M20 12a8 8 0 1 1-2.5-5.8L20 8.5M20 4v4.5h-4.5")
    val Rewind by icon("M4 12a8 8 0 1 0 2.5-5.8L4 8.5M4 4v4.5h4.5")
    val Shuffle by icon("M4 7h2.5c1.5 0 2.6.7 3.5 2l4 6c.9 1.3 2 2 3.5 2H20M17.5 14.5 20 17l-2.5 2.5M4 17h2.5c1.3 0 2.3-.5 3.1-1.5M14 8.5c.9-1 1.9-1.5 3.2-1.5H20M17.5 4.5 20 7l-2.5 2.5")
    val Repeat by icon("M17 3.5 20 6.5l-3 3M20 6.5H8a4 4 0 0 0-4 4v1M7 20.5l-3-3 3-3M4 17.5h12a4 4 0 0 0 4-4v-1")
    val RepeatOne by icon("M17 3.5 20 6.5l-3 3M20 6.5H8a4 4 0 0 0-4 4v1M7 20.5l-3-3 3-3M4 17.5h12a4 4 0 0 0 4-4v-1M11 10.5l1.3-.8v4.6")
    val Volume by icon("M4 9.5h3l4.5-4v13l-4.5-4H4zM15 9a4.2 4.2 0 0 1 0 6M17.7 6.5a8 8 0 0 1 0 11", "M4 9.5h3l4.5-4v13l-4.5-4H4z")
    val Brightness by icon("M8 12a4 4 0 1 0 8 0a4 4 0 1 0-8 0M12 3v2M12 19v2M3 12h2M19 12h2M5.7 5.7l1.4 1.4M16.9 16.9l1.4 1.4M5.7 18.3l1.4-1.4M16.9 7.1l1.4-1.4")
    val Rotate by icon("M9 7h6a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2zM3.5 9A9 9 0 0 1 13 3.2M13 3.2 11 5M20.5 15a9 9 0 0 1-9.5 5.8M11 20.8l2-1.8")
    val Speed by icon("M4.5 17.5a8.5 8.5 0 1 1 15 0M12 14l3.5-4.5M10.8 14a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0-2.4 0")
    val Subtitles by icon("M5.5 5h13a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM7 12.5h4M13.5 12.5H17M7 15.5h7M16.5 15.5h.5")
    val Timer by icon("M4.5 13a7.5 7.5 0 1 0 15 0a7.5 7.5 0 1 0-15 0M12 9v4l2.5 1.5M9.5 3h5")
    val Equalizer by icon("M6 4v6M6 14v6M12 4v9M12 17v3M18 4v3M18 11v9M4 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0M10 15a2 2 0 1 0 4 0a2 2 0 1 0-4 0M16 9a2 2 0 1 0 4 0a2 2 0 1 0-4 0")
    val Playlist by icon("M4 6h12M4 11h12M4 16h6M14.5 17.5a2 2 0 1 0 4 0a2 2 0 1 0-4 0M18.5 17.5V11l2-1")
    private const val HEART = "M12 19.5C6.5 15.8 4 12.8 4 9.5A4.3 4.3 0 0 1 12 7.3 4.3 4.3 0 0 1 20 9.5c0 3.3-2.5 6.3-8 10z"
    val Heart by icon(HEART, HEART)
    val Person by icon("M8.5 8a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0M5 19.5c.5-3.5 3.3-5.5 7-5.5s6.5 2 7 5.5", "M5 19.5c.5-3.5 3.3-5.5 7-5.5s6.5 2 7 5.5z")
    val Disc by icon("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0M9.5 12a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0")
    val Pip by icon("M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM12.5 12h5v3.5h-5z", "M12.5 12h5v3.5h-5z")
    val Fit by icon("M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM7 11V9h2M17 13v2h-2")
    val Lyrics by icon("M4 6h10M4 11h7M4 16h5M13 17.5a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0-4.4 0M17.4 17.5V9.5l3-1.5")
    val Wallpaper by icon("M8 4H6a2 2 0 0 0-2 2v2M16 4h2a2 2 0 0 1 2 2v2M4 16v2a2 2 0 0 0 2 2h2M20 16v2a2 2 0 0 1-2 2h-2M7 15l3-3.5 2.3 2.5 1.7-2 3 3.5")
    val Slideshow by icon("M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM8 20.5h8", solid = "M10.3 8.3v5.4c0 .4.4.6.7.4l4-2.7c.3-.2.3-.6 0-.8l-4-2.7c-.3-.2-.7 0-.7.4z")
    val Work by icon("M5 8h14a1.5 1.5 0 0 1 1.5 1.5V17a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2V9.5A1.5 1.5 0 0 1 5 8zM9 8V6a1.5 1.5 0 0 1 1.5-1.5h3A1.5 1.5 0 0 1 15 6v2M3.5 13h17", "M5 8h14a1.5 1.5 0 0 1 1.5 1.5V17a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2V9.5A1.5 1.5 0 0 1 5 8z")
}
