package com.abhishek.phonedrawer.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.datastore.LaunchTab
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.designsystem.BrandMark
import com.abhishek.phonedrawer.core.designsystem.LocalMotion
import com.abhishek.phonedrawer.core.designsystem.Meter
import com.abhishek.phonedrawer.core.designsystem.Motion
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.ThinDivider
import com.abhishek.phonedrawer.core.filesystem.StorageVolumeInfo
import com.abhishek.phonedrawer.features.common.icon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LaunchTab.icon get() = if (this == LaunchTab.HOME) PdIcons.Home else PdIcons.Folder
private val LaunchTab.label get() = if (this == LaunchTab.HOME) R.string.tab_home else R.string.tab_folders

/** The two primary destinations, the navigation drawer and the mini player. */
@Composable
fun MainShell(
    tab: LaunchTab,
    onTab: (LaunchTab) -> Unit,
    volumes: List<StorageVolumeInfo>,
    onNavigate: (Route) -> Unit,
    transferBar: @Composable () -> Unit,
    miniPlayer: @Composable () -> Unit,
    content: @Composable (LaunchTab, onMenu: () -> Unit) -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val holder = rememberSaveableStateHolder()
    val rail = LocalWindowInfo.current.containerDpSize.width >= 600.dp
    // The drawer is built once the first screen is up, so it neither slows the start nor the first opening.
    var drawerReady by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(700)
        drawerReady = true
    }
    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            DrawerSheet(drawerReady || drawer.targetValue == DrawerValue.Open, tab, volumes, onTab = { scope.launch { drawer.close() }; onTab(it) }) { scope.launch { drawer.close() }; onNavigate(it) }
        },
    ) {
        val openMenu: () -> Unit = { scope.launch { drawer.open() } }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Row {
                if (rail) SideRail(tab, onTab)
                Column(Modifier.weight(1f)) {
                    Box(Modifier.weight(1f).then(if (rail) Modifier else Modifier.consumeWindowInsets(WindowInsets.navigationBars))) {
                        // Only the visible tab is composed; its state is kept while the other one is shown.
                        holder.SaveableStateProvider(tab.name) { content(tab, openMenu) }
                    }
                    transferBar()
                    miniPlayer()
                    if (!rail) BottomBar(tab, onTab)
                }
            }
        }
    }
}

@Composable
private fun BottomBar(tab: LaunchTab, onTab: (LaunchTab) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            ThinDivider()
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).height(64.dp).selectableGroup(),
                Arrangement.SpaceEvenly, Alignment.CenterVertically,
            ) { LaunchTab.entries.forEach { TabItem(it, it == tab, Modifier.weight(1f)) { onTab(it) } } }
        }
    }
}

@Composable
private fun SideRail(tab: LaunchTab, onTab: (LaunchTab) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)).width(88.dp).selectableGroup(),
            Arrangement.spacedBy(Space.md, Alignment.CenterVertically),
        ) { LaunchTab.entries.forEach { TabItem(it, it == tab, Modifier.fillMaxWidth()) { onTab(it) } } }
    }
}

@Composable
private fun TabItem(item: LaunchTab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val spec = if (LocalMotion.current) Motion.STANDARD else 0
    val color by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, tween(spec), label = "tab")
    val width by animateDpAsState(if (selected) 60.dp else 32.dp, tween(spec), label = "pill")
    val pill by animateColorAsState(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer, tween(spec), label = "pillColor")
    Column(
        modifier.selectable(selected, role = Role.Tab, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(30.dp).width(width).background(pill, CircleShape), contentAlignment = Alignment.Center) {
            Icon(item.icon, null, Modifier.size(23.dp), tint = color)
        }
        Text(stringResource(item.label), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
private fun DrawerSheet(ready: Boolean, tab: LaunchTab, volumes: List<StorageVolumeInfo>, onTab: (LaunchTab) -> Unit, onOpen: (Route) -> Unit) {
    ModalDrawerSheet(Modifier.width(316.dp), drawerContainerColor = MaterialTheme.colorScheme.surfaceContainer, drawerShape = MaterialTheme.shapes.large) {
        if (ready) LazyColumn(Modifier.testTag("drawer"), contentPadding = PaddingValues(bottom = Space.xl)) {
            item {
                Row(Modifier.padding(horizontal = Space.xl, vertical = Space.lg), verticalAlignment = Alignment.CenterVertically) {
                    BrandMark(Modifier.size(46.dp))
                    Column(Modifier.padding(start = Space.md)) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.tagline), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                volumes.filter { it.totalBytes != null }.forEach { DrawerVolume(it) { onOpen(Route.Analyzer) } }
                Spacer(Modifier.height(Space.sm))
            }
            item {
                DrawerItem(PdIcons.Home, R.string.tab_home, tab == LaunchTab.HOME) { onTab(LaunchTab.HOME) }
                DrawerItem(PdIcons.Folder, R.string.tab_folders, tab == LaunchTab.FOLDERS) { onTab(LaunchTab.FOLDERS) }
                DrawerItem(PdIcons.Star, R.string.cat_favorites) { onOpen(Route.Favorites) }
                DrawerItem(PdIcons.Clock, R.string.recent_title) { onOpen(Route.Category(QuickCategory.RECENT)) }
                DrawerItem(PdIcons.History, R.string.opened_title) { onOpen(Route.RecentlyOpened) }
                DrawerItem(PdIcons.Download, R.string.cat_downloads) { onOpen(Route.Category(QuickCategory.DOWNLOADS)) }
            }
            item {
                DrawerSection(R.string.drawer_tools) {
                    DrawerItem(PdIcons.Chart, R.string.analyzer_title) { onOpen(Route.Analyzer) }
                    DrawerItem(PdIcons.Broom, R.string.cleanup_title) { onOpen(Route.Cleanup) }
                    DrawerItem(PdIcons.Duplicate, R.string.duplicates_title) { onOpen(Route.Duplicates) }
                    DrawerItem(PdIcons.Weight, R.string.cat_large) { onOpen(Route.Category(QuickCategory.LARGE_FILES)) }
                    DrawerItem(PdIcons.Transfer, R.string.transfers_title) { onOpen(Route.Transfers) }
                    DrawerItem(PdIcons.Archive, R.string.archives_title) { onOpen(Route.Category(QuickCategory.ARCHIVES)) }
                    DrawerItem(PdIcons.Trash, R.string.cat_bin) { onOpen(Route.RecycleBin) }
                    DrawerItem(PdIcons.Shield, R.string.vault_title) { onOpen(Route.Vault) }
                    DrawerItem(PdIcons.Bolt, R.string.automation_title) { onOpen(Route.Automation) }
                    DrawerItem(PdIcons.Tools, R.string.tools_title) { onOpen(Route.FileTools) }
                }
            }
            item {
                DrawerSection(R.string.drawer_preferences) {
                    DrawerItem(PdIcons.Palette, R.string.settings_appearance) { onOpen(Route.Settings("appearance")) }
                    DrawerItem(PdIcons.Settings, R.string.settings_title) { onOpen(Route.Settings()) }
                    DrawerItem(PdIcons.Help, R.string.help_title) { onOpen(Route.Help) }
                    DrawerItem(PdIcons.Info, R.string.about_title) { onOpen(Route.About) }
                }
            }
        }
    }
}

@Composable
private fun DrawerVolume(volume: StorageVolumeInfo, onClick: () -> Unit) {
    val context = LocalContext.current
    Surface(onClick, Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.xs), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(volume.type.icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(volume.name, Modifier.weight(1f).padding(horizontal = Space.sm), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                Text(Formats.percent(context, volume.usedFraction), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Meter(volume.usedFraction, Modifier.padding(vertical = Space.sm), height = 5.dp)
            Text(
                stringResource(R.string.storage_summary, Formats.size(context, volume.usedBytes ?: 0), Formats.size(context, volume.totalBytes ?: 0), Formats.size(context, volume.freeBytes ?: 0)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DrawerItem(icon: ImageVector, label: Int, selected: Boolean = false, onClick: () -> Unit) = NavigationDrawerItem(
    label = { Text(stringResource(label), style = MaterialTheme.typography.bodyLarge) }, selected = selected, onClick = onClick,
    icon = { Icon(icon, null, Modifier.size(22.dp)) }, modifier = Modifier.padding(horizontal = Space.md).heightIn(max = 50.dp),
    shape = MaterialTheme.shapes.small,
    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = MaterialTheme.colorScheme.primaryContainer, unselectedContainerColor = MaterialTheme.colorScheme.surfaceContainer),
)

@Composable
private fun DrawerSection(title: Int, content: @Composable ColumnScope.() -> Unit) = Column {
    ThinDivider(Modifier.padding(horizontal = Space.xl, vertical = Space.sm))
    Text(
        stringResource(title), Modifier.padding(horizontal = Space.xxl, vertical = Space.xs).semantics { heading() },
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    content()
}
