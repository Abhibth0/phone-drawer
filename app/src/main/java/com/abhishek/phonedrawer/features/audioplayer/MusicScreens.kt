package com.abhishek.phonedrawer.features.audioplayer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.ChoiceDialog
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.InputDialog
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.Meter
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.SwitchRow
import com.abhishek.phonedrawer.core.designsystem.TintedIcon
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.media.ThumbnailRequest
import com.abhishek.phonedrawer.data.media.Song
import com.abhishek.phonedrawer.data.music.PlayerUi
import com.abhishek.phonedrawer.data.music.QueueItem
import com.abhishek.phonedrawer.domain.documents.LyricLine
import com.abhishek.phonedrawer.features.common.ActionDialog
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.LocalFavoriteKeys
import com.abhishek.phonedrawer.features.common.SheetTitle
import com.abhishek.phonedrawer.features.common.TypeColors
import com.abhishek.phonedrawer.navigation.Route

@Composable
fun AlbumArt(key: String, modifier: Modifier = Modifier, icon: Dp = 24.dp) {
    var loaded by remember(key) { mutableStateOf(false) }
    Box(modifier.clip(MaterialTheme.shapes.extraSmall).background(TypeColors.pink.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        if (!loaded) Icon(PdIcons.Music, null, Modifier.size(icon), tint = TypeColors.pink)
        AsyncImage(ThumbnailRequest(key, FileType.AUDIO, 0, 0), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { loaded = true })
    }
}

/** Sits above the bottom navigation while a queue exists. */
@Composable
fun MiniPlayer(ui: PlayerUi, onOpen: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit) {
    AnimatedVisibility(ui.current != null, enter = expandVertically(), exit = shrinkVertically()) {
        val song = ui.current ?: return@AnimatedVisibility
        Surface(onOpen, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column {
                Meter(if (ui.duration > 0) ui.position.toFloat() / ui.duration else 0f, height = 2.dp)
                Row(Modifier.fillMaxWidth().padding(start = Space.md, end = Space.xs, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    AlbumArt(song.key, Modifier.size(42.dp))
                    Column(Modifier.weight(1f).padding(horizontal = Space.md)) {
                        Text(song.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        song.artist?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    PdIconButton(if (ui.playing) PdIcons.Pause else PdIcons.Play, stringResource(if (ui.playing) R.string.action_pause else R.string.action_play), onToggle)
                    PdIconButton(PdIcons.Next, stringResource(R.string.player_next), onNext)
                }
            }
        }
    }
}

private enum class LibraryTab(val label: Int) {
    SONGS(R.string.music_songs), ALBUMS(R.string.music_albums), ARTISTS(R.string.music_artists), PLAYLISTS(R.string.music_playlists),
    GENRES(R.string.music_genres), FOLDERS(R.string.tab_folders), RECENT(R.string.music_recent), FAVORITES(R.string.cat_favorites),
}

@Composable
fun MusicLibraryScreen(model: MusicViewModel, actions: FileActionsViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit) {
    val songs by model.songs.collectAsStateWithLifecycle()
    val ui by model.ui.collectAsStateWithLifecycle()
    val recent by model.recent.collectAsStateWithLifecycle(emptyList())
    val favorites by model.favorites.collectAsStateWithLifecycle(emptyList())
    val playlists by model.playlists.collectAsStateWithLifecycle(emptyList())
    var tab by rememberSaveable { mutableStateOf(LibraryTab.SONGS) }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    val unknown = stringResource(R.string.unknown)

    BackHandler(group != null) { group = null }
    PdScaffold(
        group ?: stringResource(R.string.cat_music), { if (group != null) group = null else onBack() },
        subtitle = songs?.let { pluralStringResource(R.plurals.songs, it.size, it.size) },
        actions = { if (tab == LibraryTab.PLAYLISTS) PdIconButton(PdIcons.Plus, stringResource(R.string.playlist_new), { creating = true }) },
        bottomBar = { MiniPlayer(ui, { onOpen(Route.MusicPlayer) }, model.player::toggle, model.player::next) },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            PrimaryScrollableTabRow(tab.ordinal, containerColor = MaterialTheme.colorScheme.background, edgePadding = Space.sm) {
                LibraryTab.entries.forEach { Tab(tab == it, { tab = it; group = null }, text = { Text(stringResource(it.label)) }) }
            }
            val all = songs ?: return@Column LoadingState()
            if (tab == LibraryTab.PLAYLISTS) {
                if (playlists.isEmpty()) EmptyState(PdIcons.Playlist, stringResource(R.string.playlists_empty), actionLabel = stringResource(R.string.playlist_new), onAction = { creating = true })
                else LazyColumn { items(playlists, key = { it.id }) { p -> ActionRow(p.name, { onOpen(Route.Playlist(p.id, p.name)) }, icon = PdIcons.Playlist, summary = pluralStringResource(R.plurals.songs, p.count, p.count)) } }
                return@Column
            }
            val grouped: Map<String, List<Song>>? = remember(all, tab) {
                when (tab) {
                    LibraryTab.ALBUMS -> all.groupBy { it.album ?: unknown }.mapValues { e -> e.value.sortedBy { it.track } }
                    LibraryTab.ARTISTS -> all.groupBy { it.artist ?: unknown }
                    LibraryTab.GENRES -> all.groupBy { it.genre ?: unknown }
                    LibraryTab.FOLDERS -> all.groupBy { it.node.parentPath?.substringAfterLast('/') ?: unknown }
                    else -> null
                }?.toSortedMap(String.CASE_INSENSITIVE_ORDER)
            }
            val list = when {
                grouped != null -> grouped[group]
                tab == LibraryTab.RECENT -> recent
                tab == LibraryTab.FAVORITES -> favorites
                else -> all
            }
            when {
                all.isEmpty() -> EmptyState(PdIcons.Music, stringResource(R.string.music_empty), message = stringResource(R.string.music_empty_hint))
                list == null -> LazyColumn {
                    items(grouped!!.entries.toList(), key = { it.key }) { (name, members) ->
                        Row(Modifier.fillMaxWidth().clickable { group = name }.padding(horizontal = Space.lg, vertical = Space.sm), verticalAlignment = Alignment.CenterVertically) {
                            if (tab == LibraryTab.ALBUMS) AlbumArt(members.first().node.key, Modifier.size(48.dp)) else TintedIcon(
                                when (tab) {
                                    LibraryTab.ARTISTS -> PdIcons.Person
                                    LibraryTab.FOLDERS -> PdIcons.Folder
                                    else -> PdIcons.Disc
                                }, TypeColors.pink, container = 48.dp,
                            )
                            Column(Modifier.padding(start = Space.lg)) {
                                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(pluralStringResource(R.plurals.songs, members.size, members.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                list.isEmpty() -> EmptyState(PdIcons.Music, stringResource(R.string.music_nothing_here))
                else -> SongList(list, ui.current?.key, model, actions)
            }
        }
    }
    if (creating) InputDialog(stringResource(R.string.playlist_new), "", stringResource(R.string.action_create), { model.createPlaylist(it); creating = false }, { creating = false }, validate = { if (it.isBlank()) stringResource(R.string.name_empty) else null })
}

@Composable
private fun SongList(songs: List<Song>, playing: String?, model: MusicViewModel, actions: FileActionsViewModel) {
    var adding by remember { mutableStateOf<Song?>(null) }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.padding(horizontal = Space.sm)) {
                TextButton({ model.player.playSongs(songs, 0) }) { Icon(PdIcons.Play, null, Modifier.size(18.dp)); Text(stringResource(R.string.music_play_all), Modifier.padding(start = Space.sm)) }
                TextButton({ model.player.playSongs(songs, songs.indices.random(), shuffle = true) }) { Icon(PdIcons.Shuffle, null, Modifier.size(18.dp)); Text(stringResource(R.string.player_shuffle), Modifier.padding(start = Space.sm)) }
            }
        }
        itemsIndexed(songs, key = { _, s -> s.node.key }) { i, song ->
            var menu by remember { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth().combinedClickable(onLongClick = { menu = true }) { model.player.playSongs(songs, i) }.padding(start = Space.lg, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlbumArt(song.node.key, Modifier.size(46.dp))
                Column(Modifier.weight(1f).padding(horizontal = Space.md)) {
                    Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (song.node.key == playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    Text(listOfNotNull(song.artist, Formats.duration(song.durationMs)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    PdIconButton(PdIcons.More, stringResource(R.string.more_for, song.title), { menu = true }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.music_add_queue)) }, { menu = false; model.player.append(listOf(song)) })
                        DropdownMenuItem({ Text(stringResource(R.string.music_add_playlist)) }, { menu = false; adding = song })
                        DropdownMenuItem({ Text(stringResource(R.string.music_file_options)) }, { menu = false; actions.show(ActionDialog.Menu(song.node, false)) })
                    }
                }
            }
        }
    }
    adding?.let { song -> AddToPlaylistSheet(listOf(song), model) { adding = null } }
}

@Composable
private fun AddToPlaylistSheet(songs: List<Song>, model: MusicViewModel, onDismiss: () -> Unit) {
    val playlists by model.playlists.collectAsStateWithLifecycle(emptyList())
    var creating by remember { mutableStateOf(false) }
    PdSheet(onDismiss) {
        SheetTitle(stringResource(R.string.music_add_playlist))
        ActionRow(stringResource(R.string.playlist_new), { creating = true }, icon = PdIcons.Plus)
        playlists.forEach { p -> ActionRow(p.name, { model.addToPlaylist(p.id, songs); onDismiss() }, icon = PdIcons.Playlist, summary = pluralStringResource(R.plurals.songs, p.count, p.count)) }
    }
    if (creating) InputDialog(stringResource(R.string.playlist_new), "", stringResource(R.string.action_create), { model.createPlaylist(it, songs); onDismiss() }, { creating = false }, validate = { if (it.isBlank()) stringResource(R.string.name_empty) else null })
}

@Composable
fun PlaylistScreen(id: Long, name: String, model: MusicViewModel, onBack: () -> Unit) {
    val items by remember(id) { model.playlistItems(id) }.collectAsStateWithLifecycle(emptyList())
    val playlists by model.playlists.collectAsStateWithLifecycle(emptyList())
    val songs by model.songs.collectAsStateWithLifecycle()
    val known = songs.orEmpty().associateBy { it.node.key }
    var renaming by remember { mutableStateOf(false) }
    val title = playlists.firstOrNull { it.id == id }?.name ?: name
    val queue = items.map { i -> known[i.key]?.let { QueueItem(i.key, it.title, it.artist, it.album) } ?: QueueItem(i.key, i.title, null, null) }
    PdScaffold(
        title, onBack, subtitle = pluralStringResource(R.plurals.songs, items.size, items.size),
        actions = {
            PdIconButton(PdIcons.Rename, stringResource(R.string.action_rename), { renaming = true })
            PdIconButton(PdIcons.Trash, stringResource(R.string.playlist_delete), { model.deletePlaylist(id); onBack() })
        },
    ) { padding ->
        if (items.isEmpty()) EmptyState(PdIcons.Playlist, stringResource(R.string.playlist_empty), Modifier.padding(padding), stringResource(R.string.playlist_empty_hint))
        else LazyColumn(contentPadding = padding) {
            itemsIndexed(items, key = { _, it -> it.id }) { i, item ->
                Row(Modifier.fillMaxWidth().clickable { model.player.playItems(queue, i) }.padding(start = Space.lg, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    AlbumArt(item.key, Modifier.size(46.dp))
                    Text(queue[i].title, Modifier.weight(1f).padding(horizontal = Space.md), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    PdIconButton(PdIcons.Close, stringResource(R.string.action_remove), { model.removeFromPlaylist(item.id) })
                }
            }
        }
    }
    if (renaming) InputDialog(stringResource(R.string.action_rename), title, stringResource(R.string.action_save), { model.renamePlaylist(id, it); renaming = false }, { renaming = false }, validate = { if (it.isBlank()) stringResource(R.string.name_empty) else null })
}

val playbackSpeeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

@Composable
fun MusicPlayerScreen(model: MusicViewModel, actions: FileActionsViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val lyrics by model.lyrics.collectAsStateWithLifecycle()
    val request by actions.playRequest.collectAsStateWithLifecycle()
    var speeds by remember { mutableStateOf(false) }
    var sleep by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf(false) }
    var equalizer by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    LaunchedEffect(request) { request?.let { (node, siblings) -> model.play(node, siblings); actions.consumePlayRequest() } }

    PdScaffold(
        stringResource(R.string.player_title), onBack,
        actions = {
            PdIconButton(PdIcons.Music, stringResource(R.string.cat_music), { onOpen(Route.MusicLibrary) })
            PdIconButton(PdIcons.Playlist, stringResource(R.string.player_queue), { queue = true })
        },
    ) { padding ->
        val song = ui.current
        if (song == null) {
            if (request == null) EmptyState(PdIcons.Music, stringResource(R.string.player_empty), Modifier.padding(padding), actionLabel = stringResource(R.string.cat_music), onAction = { onOpen(Route.MusicLibrary) })
            return@PdScaffold
        }
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            val wide = maxWidth > maxHeight
            val art: @Composable (Modifier) -> Unit = { m ->
                Box(m, contentAlignment = Alignment.Center) {
                    if (showLyrics && lyrics.isNotEmpty()) LyricsView(lyrics, ui.position, model.player::seekTo)
                    else AlbumArt(song.key, Modifier.widthIn(max = 340.dp).fillMaxWidth(0.82f).aspectRatio(1f).clip(MaterialTheme.shapes.large), icon = 96.dp)
                }
            }
            val controls: @Composable (Modifier) -> Unit = { m ->
                PlayerControls(ui, model, lyrics.isNotEmpty(), showLyrics, { showLyrics = !showLyrics }, { speeds = true }, { sleep = true }, { equalizer = true }, actions, m)
            }
            if (wide) Row { art(Modifier.weight(1f)); controls(Modifier.weight(1f)) } else Column { art(Modifier.weight(1f).fillMaxWidth()); controls(Modifier.fillMaxWidth()) }
        }
    }
    if (speeds) ChoiceDialog(stringResource(R.string.player_speed), playbackSpeeds.map { it to "${it}x" }, ui.speed, model.player::setSpeed) { speeds = false }
    if (sleep) SleepDialog(ui.sleepAt != null, model.player::sleepIn) { sleep = false }
    if (equalizer) EqualizerSheet(model) { equalizer = false }
    if (queue) PdSheet({ queue = false }) {
        SheetTitle(stringResource(R.string.player_queue), pluralStringResource(R.plurals.songs, ui.queue.size, ui.queue.size))
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
            itemsIndexed(ui.queue) { i, item ->
                ActionRow(item.title, { model.player.skipTo(i) }, icon = if (i == ui.index) PdIcons.Play else PdIcons.Music, summary = item.artist) { PdIconButton(PdIcons.Close, stringResource(R.string.action_remove), { model.player.removeAt(i) }) }
            }
        }
    }
}

@Composable
fun SleepDialog(active: Boolean, onSet: (Int?) -> Unit, onDismiss: () -> Unit) {
    val options = listOf(15, 30, 45, 60, 90).map { (it as Int?) to pluralStringResource(R.plurals.minutes, it, it) }
    ChoiceDialog(stringResource(R.string.player_sleep), listOf<Pair<Int?, String>>(null to stringResource(R.string.player_sleep_off)) + options, if (active) -1 else null, onSet, onDismiss)
}

@Composable
private fun PlayerControls(
    ui: PlayerUi, model: MusicViewModel, hasLyrics: Boolean, lyricsShown: Boolean, onLyrics: () -> Unit, onSpeed: () -> Unit, onSleep: () -> Unit, onEqualizer: () -> Unit,
    actions: FileActionsViewModel, modifier: Modifier,
) = Column(modifier.padding(horizontal = Space.xxl, vertical = Space.lg), horizontalAlignment = Alignment.CenterHorizontally) {
    val song = ui.current ?: return@Column
    val player = model.player
    val favorite = song.key in LocalFavoriteKeys.current
    val node = FileNode(StorageRef.parse(song.key), song.key.substringAfterLast('/'), false)
    Text(song.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    Text(listOfNotNull(song.artist, song.album).joinToString(" — "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (ui.unsupported) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.player_unsupported), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        TextButton({ actions.openWith(node) }) { Text(stringResource(R.string.action_open_with)) }
    }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = ui.duration.coerceAtLeast(1)
    Slider(
        dragging ?: ui.position.toFloat().coerceAtMost(duration.toFloat()), { dragging = it }, valueRange = 0f..duration.toFloat(),
        onValueChangeFinished = { dragging?.let { player.seekTo(it.toLong()) }; dragging = null },
    )
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(Formats.duration(dragging?.toLong() ?: ui.position), style = MaterialTheme.typography.labelSmall)
        Text(Formats.duration(ui.duration), style = MaterialTheme.typography.labelSmall)
    }
    val accent = MaterialTheme.colorScheme.primary
    val normal = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        PdIconButton(PdIcons.Shuffle, stringResource(R.string.player_shuffle), { player.setShuffle(!ui.shuffle) }, tint = if (ui.shuffle) accent else normal)
        PdIconButton(PdIcons.Previous, stringResource(R.string.player_previous), player::previous, Modifier.size(56.dp))
        FilledIconButton(player::toggle, Modifier.size(68.dp)) { Icon(if (ui.playing) PdIcons.Pause else PdIcons.Play, stringResource(if (ui.playing) R.string.action_pause else R.string.action_play), Modifier.size(32.dp)) }
        PdIconButton(PdIcons.Next, stringResource(R.string.player_next), player::next, Modifier.size(56.dp))
        PdIconButton(if (ui.repeat == Player.REPEAT_MODE_ONE) PdIcons.RepeatOne else PdIcons.Repeat, stringResource(R.string.player_repeat), player::cycleRepeat, tint = if (ui.repeat != Player.REPEAT_MODE_OFF) accent else normal)
    }
    Spacer(Modifier.height(Space.sm))
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        PdIconButton(if (favorite) PdIcons.StarFilled else PdIcons.Star, stringResource(if (favorite) R.string.action_favorite_remove else R.string.action_favorite_add), { model.toggleFavorite(node, !favorite) }, tint = if (favorite) TypeColors.gold else normal)
        PdIconButton(PdIcons.Speed, stringResource(R.string.player_speed), onSpeed, tint = if (ui.speed != 1f) accent else normal)
        PdIconButton(PdIcons.Timer, stringResource(R.string.player_sleep), onSleep, tint = if (ui.sleepAt != null) accent else normal)
        PdIconButton(PdIcons.Equalizer, stringResource(R.string.player_equalizer), onEqualizer, tint = normal)
        PdIconButton(PdIcons.Lyrics, stringResource(R.string.player_lyrics), onLyrics, enabled = hasLyrics, tint = if (lyricsShown) accent else normal)
    }
}

@Composable
private fun LyricsView(lines: List<LyricLine>, position: Long, onSeek: (Long) -> Unit) {
    val current = lines.indexOfLast { it.timeMs != null && it.timeMs <= position }
    val state = rememberLazyListState()
    LaunchedEffect(current) { if (current >= 0) state.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = Space.xxl), state) {
        itemsIndexed(lines) { i, line ->
            Text(
                line.text, Modifier.fillMaxWidth().then(if (line.timeMs != null) Modifier.clickable { onSeek(line.timeMs) } else Modifier).padding(vertical = 6.dp),
                style = if (i == current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                color = if (i == current || line.timeMs == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EqualizerSheet(model: MusicViewModel, onDismiss: () -> Unit) {
    val eq by model.equalizer.state.collectAsStateWithLifecycle()
    var presets by remember { mutableStateOf(false) }
    val context = LocalContext.current
    PdSheet(onDismiss) {
        SheetTitle(stringResource(R.string.player_equalizer))
        if (!eq.available) {
            Text(stringResource(R.string.equalizer_unavailable), Modifier.padding(horizontal = Space.xl), style = MaterialTheme.typography.bodyMedium)
            return@PdSheet
        }
        SwitchRow(stringResource(R.string.equalizer_on), eq.enabled, model.equalizer::setEnabled)
        eq.bands.forEachIndexed { i, hz ->
            Row(Modifier.padding(horizontal = Space.xl), verticalAlignment = Alignment.CenterVertically) {
                Text(if (hz >= 1000) "${Formats.number(context, hz / 1000.0)} kHz" else "$hz Hz", Modifier.weight(0.28f), style = MaterialTheme.typography.bodySmall)
                Slider(eq.levels[i].toFloat(), { model.equalizer.setLevel(i, it.toInt()) }, Modifier.weight(0.72f), enabled = eq.enabled, valueRange = eq.range.first.toFloat()..eq.range.last.toFloat())
            }
        }
        if (eq.presets.isNotEmpty()) ActionRow(stringResource(R.string.equalizer_presets), { presets = true }, icon = PdIcons.Equalizer, enabled = eq.enabled)
    }
    if (presets) ChoiceDialog(stringResource(R.string.equalizer_presets), eq.presets.mapIndexed { i, name -> i to name }, -1, model.equalizer::usePreset) { presets = false }
}
