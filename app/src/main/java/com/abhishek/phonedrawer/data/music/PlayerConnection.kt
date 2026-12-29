package com.abhishek.phonedrawer.data.music

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.abhishek.phonedrawer.core.common.AppScope
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.database.MediaDao
import com.abhishek.phonedrawer.core.database.PlaybackEntity
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.media.PlaybackService
import com.abhishek.phonedrawer.data.media.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class QueueItem(val key: String, val title: String, val artist: String?, val album: String?)

data class PlayerUi(
    val current: QueueItem? = null,
    val queue: List<QueueItem> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    /** Epoch millis at which playback stops, or null. */
    val sleepAt: Long? = null,
    val unsupported: Boolean = false,
)

/** The app's handle on [PlaybackService]; all screens and the mini player share it. */
@Singleton
class PlayerConnection @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: MediaDao,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
    @AppScope private val scope: CoroutineScope,
) {
    private val _ui = MutableStateFlow(PlayerUi())
    val ui = _ui.asStateFlow()
    private var controller: MediaController? = null
    private var ticker: Job? = null
    private var sleeper: Job? = null

    private suspend fun connect(): MediaController = withContext(dispatchers.main) {
        controller?.takeIf { it.isConnected } ?: MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java)))
            .buildAsync().await().also {
                controller = it
                it.addListener(listener)
                publish(it)
            }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            mediaItem?.let { remember(it.mediaId, it.mediaMetadata.title?.toString().orEmpty(), 0, 0) }
        }

        override fun onPlayerError(error: PlaybackException) = _ui.update { it.copy(unsupported = true, playing = false) }
    }

    private fun publish(player: Player) {
        val queue = List(player.mediaItemCount) { player.getMediaItemAt(it).toQueueItem() }
        _ui.update {
            it.copy(
                current = queue.getOrNull(player.currentMediaItemIndex), queue = queue, index = player.currentMediaItemIndex, playing = player.isPlaying,
                position = player.currentPosition.coerceAtLeast(0), duration = player.duration.coerceAtLeast(0), shuffle = player.shuffleModeEnabled,
                repeat = player.repeatMode, speed = player.playbackParameters.speed, unsupported = player.playerError != null,
            )
        }
        ticker?.cancel()
        if (player.isPlaying) {
            ticker = scope.launch(dispatchers.main) {
                var beats = 0
                while (true) {
                    delay(500)
                    _ui.update { it.copy(position = player.currentPosition.coerceAtLeast(0)) }
                    if (++beats % 20 == 0) savePosition()
                }
            }
        } else {
            savePosition()
        }
    }

    private fun savePosition() {
        val s = _ui.value
        val item = s.current ?: return
        if (s.duration > 0) remember(item.key, item.title, s.position, s.duration)
    }

    private fun remember(key: String, title: String, position: Long, duration: Long) {
        scope.launch {
            if (!settings.current().playbackHistory) return@launch
            val old = dao.position(key)
            dao.savePosition(PlaybackEntity(key, title, if (duration > 0) position else old?.positionMs ?: 0, if (duration > 0) duration else old?.durationMs ?: 0, System.currentTimeMillis(), false))
        }
    }

    private fun MediaItem.toQueueItem() = QueueItem(mediaId, mediaMetadata.title?.toString().orEmpty(), mediaMetadata.artist?.toString(), mediaMetadata.albumTitle?.toString())

    private fun item(key: String, title: String, artist: String?, album: String?) = MediaItem.Builder().setMediaId(key).setUri(PlaybackService.uriOf(key))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build()).build()

    fun playSongs(songs: List<Song>, start: Int, shuffle: Boolean = false) =
        play(songs.map { item(it.node.key, it.title, it.artist, it.album) }, start, shuffle = shuffle)

    fun playFiles(files: List<FileNode>, start: Int, positionMs: Long? = null) =
        play(files.map { item(it.key, FileNames.split(it.name).first, null, null) }, start, positionMs)

    fun playItems(items: List<QueueItem>, start: Int) = play(items.map { item(it.key, it.title, it.artist, it.album) }, start)

    private fun play(items: List<MediaItem>, start: Int, positionMs: Long? = null, shuffle: Boolean = false) {
        if (items.isEmpty()) return
        scope.launch {
            val s = settings.current()
            val index = start.coerceIn(items.indices)
            val saved = positionMs ?: dao.position(items[index].mediaId)?.takeIf {
                // Only long recordings resume; a song is expected to start from the beginning.
                s.resumePlayback && it.durationMs > 10 * 60_000 && it.positionMs < it.durationMs - 15_000
            }?.positionMs ?: 0
            val c = connect()
            withContext(dispatchers.main) {
                c.shuffleModeEnabled = shuffle
                c.setMediaItems(items, index, saved)
                c.prepare()
                c.play()
            }
        }
    }

    private fun command(action: (MediaController) -> Unit) {
        scope.launch { connect().let { withContext(dispatchers.main) { action(it) } } }
    }

    fun toggle() = command { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() } }
    fun pause() = command { it.pause() }
    fun next() = command { it.seekToNext() }
    fun previous() = command { it.seekToPrevious() }
    fun seekTo(position: Long) = command { it.seekTo(position) }
    fun skipTo(index: Int) = command { it.seekTo(index, 0); it.play() }
    fun removeAt(index: Int) = command { it.removeMediaItem(index) }
    fun setShuffle(on: Boolean) = command { it.shuffleModeEnabled = on }
    fun setSpeed(speed: Float) = command { it.setPlaybackSpeed(speed) }
    fun cycleRepeat() = command {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun append(songs: List<Song>) = command { it.addMediaItems(songs.map { s -> item(s.node.key, s.title, s.artist, s.album) }) }

    fun stop() = command {
        it.stop()
        it.clearMediaItems()
    }

    fun sleepIn(minutes: Int?) {
        sleeper?.cancel()
        val at = minutes?.let { System.currentTimeMillis() + it * 60_000L }
        _ui.update { it.copy(sleepAt = at) }
        if (minutes != null) sleeper = scope.launch {
            delay(minutes * 60_000L)
            pause()
            _ui.update { it.copy(sleepAt = null) }
        }
    }
}
