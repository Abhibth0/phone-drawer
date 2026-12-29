package com.abhishek.phonedrawer.navigation

import com.abhishek.phonedrawer.core.datastore.QuickCategory
import kotlinx.serialization.Serializable

/** Every destination. Home and Folders are tabs inside [Main]; all others open on top of it. */
@Serializable
sealed interface Route {
    @Serializable data object Onboarding : Route
    @Serializable data object Main : Route
    @Serializable data class Category(val category: QuickCategory) : Route
    @Serializable data object RecentlyOpened : Route
    @Serializable data object Favorites : Route
    @Serializable data class Search(val folder: String? = null) : Route
    @Serializable data object Analyzer : Route
    @Serializable data class FolderUsage(val path: String) : Route
    @Serializable data object Cleanup : Route
    @Serializable data class CleanupList(val kind: String) : Route
    @Serializable data object Duplicates : Route
    @Serializable data object SimilarImages : Route
    @Serializable data object Transfers : Route
    @Serializable data class TransferDetails(val id: Long) : Route
    @Serializable data object BatchRename : Route
    @Serializable data class ArchiveBrowser(val key: String) : Route
    @Serializable data object RecycleBin : Route
    @Serializable data class ImageViewer(val key: String) : Route
    @Serializable data class VideoPlayer(val key: String) : Route
    @Serializable data object MusicPlayer : Route
    @Serializable data object MusicLibrary : Route
    @Serializable data class Playlist(val id: Long, val name: String) : Route
    @Serializable data class PdfViewer(val key: String) : Route
    @Serializable data class DocumentViewer(val key: String) : Route
    @Serializable data class TextEditor(val key: String) : Route
    @Serializable data class ApkViewer(val key: String) : Route
    @Serializable data class HexViewer(val key: String) : Route
    @Serializable data object Vault : Route
    @Serializable data object VaultBackup : Route
    @Serializable data object FileTools : Route
    @Serializable data class Checksum(val key: String? = null) : Route
    @Serializable data object CompareFiles : Route
    @Serializable data object CompareFolders : Route
    @Serializable data class SplitMerge(val key: String? = null) : Route
    @Serializable data object SyncFolders : Route
    @Serializable data object Automation : Route
    @Serializable data class RuleEditor(val id: Long = 0) : Route
    @Serializable data class Settings(val section: String? = null) : Route
    @Serializable data object QuickAccessEditor : Route
    @Serializable data object BackupRestore : Route
    @Serializable data object Help : Route
    @Serializable data object About : Route
    @Serializable data object Licenses : Route
}
