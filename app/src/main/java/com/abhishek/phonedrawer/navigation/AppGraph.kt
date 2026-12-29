package com.abhishek.phonedrawer.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.abhishek.phonedrawer.core.datastore.LaunchTab
import com.abhishek.phonedrawer.features.archives.ArchiveBrowserScreen
import com.abhishek.phonedrawer.features.audioplayer.MiniPlayer
import com.abhishek.phonedrawer.features.audioplayer.MusicLibraryScreen
import com.abhishek.phonedrawer.features.audioplayer.MusicPlayerScreen
import com.abhishek.phonedrawer.features.audioplayer.PlaylistScreen
import com.abhishek.phonedrawer.features.automation.AutomationScreen
import com.abhishek.phonedrawer.features.automation.RuleEditorScreen
import com.abhishek.phonedrawer.features.cleanup.CleanupListScreen
import com.abhishek.phonedrawer.features.cleanup.CleanupScreen
import com.abhishek.phonedrawer.features.cleanup.DuplicatesScreen
import com.abhishek.phonedrawer.features.cleanup.SimilarImagesScreen
import com.abhishek.phonedrawer.features.collections.CategoryScreen
import com.abhishek.phonedrawer.features.collections.FavoritesScreen
import com.abhishek.phonedrawer.features.collections.RecentlyOpenedScreen
import com.abhishek.phonedrawer.features.documentviewer.DocumentViewerScreen
import com.abhishek.phonedrawer.features.documentviewer.PdfViewerScreen
import com.abhishek.phonedrawer.features.folders.FoldersScreen
import com.abhishek.phonedrawer.features.home.HomeScreen
import com.abhishek.phonedrawer.features.imageviewer.ImageViewerScreen
import com.abhishek.phonedrawer.features.onboarding.OnboardingScreen
import com.abhishek.phonedrawer.features.recyclebin.RecycleBinScreen
import com.abhishek.phonedrawer.features.search.SearchScreen
import com.abhishek.phonedrawer.features.settings.AboutScreen
import com.abhishek.phonedrawer.features.settings.BackupRestoreScreen
import com.abhishek.phonedrawer.features.settings.HelpScreen
import com.abhishek.phonedrawer.features.settings.LicensesScreen
import com.abhishek.phonedrawer.features.settings.QuickAccessEditorScreen
import com.abhishek.phonedrawer.features.settings.SettingsScreen
import com.abhishek.phonedrawer.features.storage.AnalyzerScreen
import com.abhishek.phonedrawer.features.storage.FolderUsageScreen
import com.abhishek.phonedrawer.features.texteditor.TextEditorScreen
import com.abhishek.phonedrawer.features.tools.ApkViewerScreen
import com.abhishek.phonedrawer.features.tools.BatchRenameScreen
import com.abhishek.phonedrawer.features.tools.ChecksumScreen
import com.abhishek.phonedrawer.features.tools.CompareFilesScreen
import com.abhishek.phonedrawer.features.tools.CompareFoldersScreen
import com.abhishek.phonedrawer.features.tools.FileToolsScreen
import com.abhishek.phonedrawer.features.tools.HexViewerScreen
import com.abhishek.phonedrawer.features.tools.SplitMergeScreen
import com.abhishek.phonedrawer.features.tools.SyncFoldersScreen
import com.abhishek.phonedrawer.features.transfers.TransferDetailsScreen
import com.abhishek.phonedrawer.features.transfers.TransferStrip
import com.abhishek.phonedrawer.features.transfers.TransfersScreen
import com.abhishek.phonedrawer.features.vault.VaultBackupScreen
import com.abhishek.phonedrawer.features.vault.VaultScreen
import com.abhishek.phonedrawer.features.vault.VaultViewModel
import com.abhishek.phonedrawer.features.videoplayer.VideoPlayerScreen

/** The vault screens share one view model, so a backup runs with the vault that was just opened. */
@Composable
private fun NavBackStackEntry.vaultModel(s: AppScreens): VaultViewModel {
    val owner = remember(this) { runCatching { s.nav.getBackStackEntry<Route.Vault>() }.getOrDefault(this) }
    return hiltViewModel(owner)
}

fun NavGraphBuilder.appGraph(s: AppScreens, tab: () -> LaunchTab, onTab: (LaunchTab) -> Unit) {
    val back = s::back
    composable<Route.Onboarding> {
        val access by s.app.access.level.collectAsStateWithLifecycle()
        OnboardingScreen(access, s.requestFullAccess, s.requestMediaAccess) {
            s.app.finishOnboarding()
            s.nav.navigate(Route.Main) { popUpTo(Route.Onboarding) { inclusive = true } }
        }
    }
    composable<Route.Main> {
        val access by s.app.access.level.collectAsStateWithLifecycle()
        val volumes by s.app.volumes.collectAsStateWithLifecycle()
        val active by s.actions.active.collectAsStateWithLifecycle()
        val player by s.music.ui.collectAsStateWithLifecycle()
        MainShell(
            tab(), onTab, volumes, s::go,
            transferBar = { TransferStrip(active) { s.go(Route.Transfers) } },
            miniPlayer = { MiniPlayer(player, { s.go(Route.MusicPlayer) }, s.music.player::toggle, s.music.player::next) },
        ) { current, openMenu ->
            when (current) {
                LaunchTab.HOME -> HomeScreen(s.home, s.actions, access, openMenu, s::go, s.requestFullAccess)
                LaunchTab.FOLDERS -> FoldersScreen(s.folders, s.actions, access, true, openMenu, s.requestFullAccess, s::go)
            }
        }
    }

    // Collections and search
    composable<Route.Category> { CategoryScreen(s.actions, back, s.requestFullAccess) }
    composable<Route.Favorites> { FavoritesScreen(s.actions, back) }
    composable<Route.RecentlyOpened> { RecentlyOpenedScreen(s.actions, back) }
    composable<Route.Search> { SearchScreen(s.actions, back) }

    // Storage and cleanup
    composable<Route.Analyzer> { AnalyzerScreen(s.actions, back, s::go) }
    composable<Route.FolderUsage> { FolderUsageScreen(s.actions, back) }
    composable<Route.Cleanup> { CleanupScreen(back, s::go, s.requestFullAccess) }
    composable<Route.CleanupList> { CleanupListScreen(s.actions, back) }
    composable<Route.Duplicates> { DuplicatesScreen(s.actions, back) }
    composable<Route.SimilarImages> { SimilarImagesScreen(s.actions, back) }
    composable<Route.RecycleBin> { RecycleBinScreen(s.actions, back) }

    // Transfers and archives
    composable<Route.Transfers> { TransfersScreen(back, s::go) }
    composable<Route.TransferDetails> { TransferDetailsScreen(back) }
    composable<Route.ArchiveBrowser> { ArchiveBrowserScreen(s.actions, back) }

    // Viewers
    composable<Route.ImageViewer> { ImageViewerScreen(s.actions, back) }
    composable<Route.VideoPlayer> { VideoPlayerScreen(s.actions, back) }
    composable<Route.MusicPlayer> { MusicPlayerScreen(s.music, s.actions, back, s::go) }
    composable<Route.MusicLibrary> { MusicLibraryScreen(s.music, s.actions, back, s::go) }
    composable<Route.Playlist> { it.toRoute<Route.Playlist>().let { p -> PlaylistScreen(p.id, p.name, s.music, back) } }
    composable<Route.PdfViewer> { PdfViewerScreen(s.actions, back) }
    composable<Route.DocumentViewer> { DocumentViewerScreen(s.actions, back, s::go) }
    composable<Route.TextEditor> { TextEditorScreen(s.actions, back, s::go) }

    // Tools
    composable<Route.FileTools> { FileToolsScreen(back, s::go) }
    composable<Route.BatchRename> { BatchRenameScreen(back, { s.actions.message(it); back() }) }
    composable<Route.Checksum> { ChecksumScreen(s.actions, back) }
    composable<Route.CompareFiles> { CompareFilesScreen(back) }
    composable<Route.CompareFolders> { CompareFoldersScreen(s.actions, back) }
    composable<Route.SplitMerge> { SplitMergeScreen(s.actions, back) }
    composable<Route.SyncFolders> { SyncFoldersScreen(back, s::go) }
    composable<Route.HexViewer> { HexViewerScreen(back) }
    composable<Route.ApkViewer> { ApkViewerScreen(s.actions, back) }
    composable<Route.Automation> { AutomationScreen(s.actions, back, s::go) }
    composable<Route.RuleEditor> { RuleEditorScreen(s.actions, back) }

    // Vault
    composable<Route.Vault> { VaultScreen(it.vaultModel(s), s.actions, back, s::go) }
    composable<Route.VaultBackup> { VaultBackupScreen(it.vaultModel(s), back, s.actions) }

    // Settings and information
    composable<Route.Settings> {
        val access by s.app.access.level.collectAsStateWithLifecycle()
        SettingsScreen(it.toRoute<Route.Settings>().section, s.actions, access, s.requestFullAccess, back, s::go)
    }
    composable<Route.QuickAccessEditor> { QuickAccessEditorScreen(back) }
    composable<Route.BackupRestore> { BackupRestoreScreen(s.actions, back) }
    composable<Route.Help> { HelpScreen(s.actions, back) }
    composable<Route.About> { AboutScreen(back, s::go) }
    composable<Route.Licenses> { LicensesScreen(back) }
}
