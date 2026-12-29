package com.abhishek.phonedrawer.core.datastore

import androidx.annotation.Keep
import com.abhishek.phonedrawer.core.filesystem.SortOrder
import kotlinx.serialization.Serializable

@Serializable enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }
@Serializable enum class ViewMode { GRID, LIST, COMPACT, DETAILED }
@Serializable enum class LaunchTab { HOME, FOLDERS }
@Serializable enum class ConflictDefault { ASK, KEEP_BOTH, SKIP, REPLACE }
@Serializable enum class RowDensity { COMFORTABLE, COMPACT }
@Serializable enum class SizeUnits { DECIMAL, BINARY }
@Serializable enum class FolderShape { CLASSIC, FLAT, SHARP }
@Serializable enum class ExtractDefault { ASK, HERE, NEW_FOLDER }
@Serializable enum class MediaOpener { BUILT_IN, SYSTEM }
@Serializable enum class TextScale(val factor: Float) { SMALL(0.92f), DEFAULT(1f), LARGE(1.1f) }

/** Part of navigation routes, which look the names up at run time; hence kept in release builds. */
@Keep
@Serializable
enum class QuickCategory {
    IMAGES, VIDEOS, AUDIO, DOWNLOADS, DOCUMENTS, PDF, APKS, ARCHIVES, MUSIC, SCREENSHOTS, FAVORITES, RECENT,
    CAMERA, LARGE_FILES, VAULT, RECYCLE_BIN;

    companion object {
        val defaults = entries.take(12)
    }
}

/**
 * All user preferences. Stored as one JSON document so that export, import and defaults for new
 * fields share a single definition.
 */
@Serializable
data class AppSettings(
    val onboardingDone: Boolean = false,
    val launchTab: LaunchTab = LaunchTab.HOME,
    val startFolder: String? = null,
    /** BCP-47 tag, or empty to follow the system. */
    val language: String = "",
    val rememberLastFolder: Boolean = false,
    val restoreTabs: Boolean = true,
    val showHidden: Boolean = false,
    val showExtensions: Boolean = true,
    val showFolderSizes: Boolean = false,
    val showItemCount: Boolean = true,
    val showThumbnails: Boolean = true,
    val showRecentFiles: Boolean = true,
    val showRecentlyOpened: Boolean = true,
    val sizeUnits: SizeUnits = SizeUnits.DECIMAL,

    val theme: ThemeMode = ThemeMode.SYSTEM,
    val amoledWhenDark: Boolean = false,
    val dynamicColor: Boolean = false,
    /** ARGB; null uses the Phone Drawer blue. */
    val accentColor: Int? = null,
    val folderColor: Int? = null,
    val folderShape: FolderShape = FolderShape.CLASSIC,
    val recentColors: List<Int> = emptyList(),
    val iconScale: Float = 1f,
    val gridColumns: Int = 3,
    val density: RowDensity = RowDensity.COMFORTABLE,
    val textScale: TextScale = TextScale.DEFAULT,
    val animations: Boolean = true,
    val haptics: Boolean = true,

    val defaultView: ViewMode = ViewMode.LIST,
    val defaultSort: SortOrder = SortOrder(),
    val recentGrid: Boolean = false,

    val quickAccess: List<QuickCategory> = QuickCategory.defaults,
    val quickAccessCounts: Boolean = true,
    val quickAccessCompact: Boolean = false,

    val conflictDefault: ConflictDefault = ConflictDefault.ASK,
    val confirmDelete: Boolean = true,
    val useRecycleBin: Boolean = true,
    /** Days before items leave the Recycle Bin; 0 = never. */
    val trashDays: Int = 30,
    val verifyCopies: Boolean = true,
    /** The notification permission is requested once, when the first longer transfer runs. */
    val notificationsAsked: Boolean = false,
    val archiveFormat: String = "zip",
    val compressionLevel: Int = 5,
    val extractDefault: ExtractDefault = ExtractDefault.ASK,

    val audioOpener: MediaOpener = MediaOpener.BUILT_IN,
    val videoOpener: MediaOpener = MediaOpener.BUILT_IN,
    val imageOpener: MediaOpener = MediaOpener.BUILT_IN,
    val resumePlayback: Boolean = true,
    val playbackHistory: Boolean = true,
    val backgroundVideoAudio: Boolean = false,
    val subtitleScale: Float = 1f,
    val slideshowSeconds: Int = 4,

    val appLock: Boolean = false,
    val vaultLockOnLeave: Boolean = true,
    /** Minutes without touching the vault until it locks. */
    val vaultTimeout: Int = 5,
    val hidePreviews: Boolean = false,
    val searchHistory: Boolean = true,
    val searchIndexing: Boolean = true,
    val contentIndexing: Boolean = false,

    val thumbnailCacheMb: Int = 128,
    val scanOnlyWhenCharging: Boolean = false,
    val backgroundScans: Boolean = true,
    val automationPaused: Boolean = false,

    val editorFontSize: Int = 14,
    val editorWrap: Boolean = true,
)
