package com.abhishek.phonedrawer.features.audioplayer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.database.MediaDao
import com.abhishek.phonedrawer.core.database.PlaylistEntity
import com.abhishek.phonedrawer.core.database.PlaylistItemEntity
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.core.media.EqualizerController
import com.abhishek.phonedrawer.data.files.LibraryRepository
import com.abhishek.phonedrawer.data.media.MediaRepository
import com.abhishek.phonedrawer.data.media.Song
import com.abhishek.phonedrawer.data.music.PlayerConnection
import com.abhishek.phonedrawer.data.music.QueueItem
import com.abhishek.phonedrawer.domain.documents.LyricLine
import com.abhishek.phonedrawer.domain.documents.Lyrics
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
class MusicViewModel @Inject constructor(
    private val media: MediaRepository,
    private val dao: MediaDao,
    private val library: LibraryRepository,
    private val dispatchers: AppDispatchers,
    val player: PlayerConnection,
    val equalizer: EqualizerController,
) : ViewModel() {
    private val _songs = MutableStateFlow<List<Song>?>(null)
    val songs = _songs.asStateFlow()
    val playlists = dao.playlists()
    val ui = player.ui

    /** Recently played songs that still exist, newest first. */
    val recent = combine(songs, dao.history(video = false)) { all, history ->
        val byKey = all.orEmpty().associateBy { it.node.key }
        history.mapNotNull { byKey[it.key] }
    }
    val favorites = combine(songs, library.favoriteKeys) { all, keys -> all.orEmpty().filter { it.node.key in keys } }

    private val _lyrics = MutableStateFlow<List<LyricLine>>(emptyList())
    val lyrics = _lyrics.asStateFlow()

    init {
        viewModelScope.launch { media.changes().debounce(1_000).onStart { emit(Unit) }.collect { _songs.value = runCatching { media.songs() }.getOrDefault(emptyList()) } }
        viewModelScope.launch {
            player.ui.map { it.current?.key }.distinctUntilChanged().collectLatest { key ->
                _lyrics.value = emptyList()
                val path = key?.let { StorageRef.parse(it).localPath } ?: return@collectLatest
                _lyrics.value = withContext(dispatchers.io) { runCatching { Lyrics.find(File(path)) }.getOrDefault(emptyList()) }
            }
        }
    }

    /** Plays opened files, using library titles for those that are known. */
    fun play(node: FileNode, siblings: List<FileNode>) {
        val list = siblings.ifEmpty { listOf(node) }
        val known = _songs.value.orEmpty().associateBy { it.node.key }
        val items = list.map { file -> known[file.key]?.let { QueueItem(file.key, it.title, it.artist, it.album) } ?: QueueItem(file.key, file.name.substringBeforeLast('.'), null, null) }
        player.playItems(items, list.indexOfFirst { it.key == node.key }.coerceAtLeast(0))
    }

    fun playlistItems(id: Long) = dao.playlistItems(id)

    fun createPlaylist(name: String, songs: List<Song> = emptyList()) {
        viewModelScope.launch {
            val id = dao.createPlaylist(PlaylistEntity(name = name.trim(), createdAt = System.currentTimeMillis()))
            if (songs.isNotEmpty()) add(id, songs)
        }
    }

    fun addToPlaylist(id: Long, songs: List<Song>) {
        viewModelScope.launch { add(id, songs) }
    }

    private suspend fun add(id: Long, songs: List<Song>) {
        val start = dao.nextPosition(id)
        dao.insertItems(songs.mapIndexed { i, s -> PlaylistItemEntity(playlistId = id, key = s.node.key, title = s.title, position = start + i) })
    }

    fun renamePlaylist(id: Long, name: String) {
        viewModelScope.launch { dao.renamePlaylist(id, name.trim()) }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch { dao.deletePlaylist(id) }
    }

    fun removeFromPlaylist(itemId: Long) {
        viewModelScope.launch { dao.removeItem(itemId) }
    }

    fun toggleFavorite(song: FileNode, favorite: Boolean) {
        viewModelScope.launch { library.setFavorite(listOf(song), favorite) }
    }
}
