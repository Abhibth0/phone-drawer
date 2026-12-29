package com.abhishek.phonedrawer.features.videoplayer

import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.util.TypedValue
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.navigation.toRoute
import com.abhishek.phonedrawer.MainActivity
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.database.MediaDao
import com.abhishek.phonedrawer.core.database.PlaybackEntity
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.ChoiceDialog
import com.abhishek.phonedrawer.core.designsystem.LightSystemBarIcons
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.media.PlaybackService
import com.abhishek.phonedrawer.data.music.PlayerConnection
import com.abhishek.phonedrawer.features.audioplayer.SleepDialog
import com.abhishek.phonedrawer.features.audioplayer.playbackSpeeds
import com.abhishek.phonedrawer.features.common.ActionDialog
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.FileItemCallbacks
import com.abhishek.phonedrawer.features.common.FileRow
import com.abhishek.phonedrawer.features.common.HandoffStore
import com.abhishek.phonedrawer.features.common.PickerDialog
import com.abhishek.phonedrawer.features.common.SheetTitle
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject

data class VideoState(
    val node: FileNode? = null,
    val index: Int = 0,
    val count: Int = 1,
    val playing: Boolean = false,
    val buffering: Boolean = true,
    val position: Long = 0,
    val duration: Long = 0,
    val speed: Float = 1f,
    val aspect: Rational? = null,
    val tracks: Tracks = Tracks.EMPTY,
    val failed: Boolean = false,
    val sleepAt: Long? = null,
)

@OptIn(UnstableApi::class)
@HiltViewModel
class VideoPlayerViewModel @Inject constructor(
    handle: SavedStateHandle,
    @ApplicationContext context: Context,
    handoff: HandoffStore,
    private val gateway: StorageGateway,
    private val dao: MediaDao,
    private val settings: SettingsRepository,
    private val audio: PlayerConnection,
) : ViewModel() {
    private val key = handle.toRoute<Route.VideoPlayer>().key
    val playlist: List<FileNode> = handoff.siblings.takeIf { list -> list.any { it.key == key } && list.first().type == FileType.VIDEO }
        ?: listOf(FileNode(StorageRef.parse(key), key.substringAfterLast('/'), false))

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
    private val _state = MutableStateFlow(VideoState())
    val state = _state.asStateFlow()
    private var sleeper: Job? = null
    private var handedOver = false

    init {
        audio.pause()
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                _state.update {
                    it.copy(
                        playing = p.isPlaying, buffering = p.playbackState == Player.STATE_BUFFERING, duration = p.duration.coerceAtLeast(0),
                        position = p.currentPosition, speed = p.playbackParameters.speed, tracks = p.currentTracks,
                        aspect = p.videoSize.takeIf { v -> v.width > 0 && v.height > 0 }?.let { v -> Rational(v.width, v.height) },
                    )
                }
                if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) && p.playbackState == Player.STATE_ENDED) next()
            }

            override fun onPlayerError(error: PlaybackException) = _state.update { it.copy(failed = true, buffering = false) }
        })
        open(playlist.indexOfFirst { it.key == key }.coerceAtLeast(0))
        viewModelScope.launch {
            var beats = 0
            while (true) {
                delay(500)
                if (player.isPlaying) {
                    _state.update { it.copy(position = player.currentPosition) }
                    if (++beats % 10 == 0) save()
                }
            }
        }
    }

    fun open(index: Int) {
        val node = playlist.getOrNull(index) ?: return
        save()
        _state.update { VideoState(node, index, playlist.size, sleepAt = it.sleepAt, speed = it.speed) }
        viewModelScope.launch {
            val s = settings.current()
            val saved = dao.position(node.key)?.takeIf { s.resumePlayback && it.durationMs > 0 && it.positionMs < it.durationMs - 5_000 }?.positionMs ?: 0
            player.setMediaItem(item(node, subtitlesNextTo(node)), saved)
            player.prepare()
            player.playWhenReady = true
        }
    }

    private fun item(node: FileNode, subtitles: List<MediaItem.SubtitleConfiguration>) =
        MediaItem.Builder().setUri(PlaybackService.uriOf(node.key)).setMediaId(node.key).setSubtitleConfigurations(subtitles).build()

    /** movie.mkv picks up movie.srt, movie.en.srt and movie.vtt automatically. */
    private suspend fun subtitlesNextTo(node: FileNode) = withContext(Dispatchers.IO) {
        val parent = node.parentPath ?: return@withContext emptyList()
        val stem = node.name.substringBeforeLast('.')
        runCatching {
            File(parent).listFiles { f -> f.name.startsWith(stem) && f.extension.lowercase() in subtitleTypes }.orEmpty().map { subtitle(Uri.fromFile(it), it.name) }
        }.getOrDefault(emptyList())
    }

    private fun subtitle(uri: Uri, name: String) = MediaItem.SubtitleConfiguration.Builder(uri)
        .setMimeType(subtitleTypes[name.substringAfterLast('.').lowercase()] ?: MimeTypes.APPLICATION_SUBRIP).setLabel(name).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()

    fun addSubtitle(ref: StorageRef, name: String) {
        val node = _state.value.node ?: return
        val position = player.currentPosition
        player.setMediaItem(item(node, listOf(subtitle(PlaybackService.uriOf(ref.key), name))), position)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        player.prepare()
    }

    fun next() {
        if (_state.value.index < playlist.lastIndex) open(_state.value.index + 1)
    }

    fun previous() {
        if (player.currentPosition > 5_000 || _state.value.index == 0) player.seekTo(0) else open(_state.value.index - 1)
    }

    fun toggle() {
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }

    fun setSpeed(speed: Float) = player.setPlaybackSpeed(speed)

    fun selectTrack(group: Tracks.Group?, type: Int) {
        val builder = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type, group == null)
        if (group != null) builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
        player.trackSelectionParameters = builder.build()
    }

    fun sleepIn(minutes: Int?) {
        sleeper?.cancel()
        _state.update { it.copy(sleepAt = minutes?.let { m -> System.currentTimeMillis() + m * 60_000L }) }
        if (minutes != null) sleeper = viewModelScope.launch {
            delay(minutes * 60_000L)
            player.pause()
            _state.update { it.copy(sleepAt = null) }
        }
    }

    private fun save() {
        val node = _state.value.node ?: return
        val duration = player.duration
        val position = player.currentPosition
        if (duration <= 0 || player.currentMediaItem?.mediaId != node.key) return
        viewModelScope.launch {
            if (settings.current().playbackHistory) dao.savePosition(PlaybackEntity(node.key, node.name, position, duration, System.currentTimeMillis(), true))
        }
    }

    /** Leaving the app: continue as audio in the playback service if the user wants that, else pause. */
    fun onBackground(inPip: Boolean) {
        save()
        if (inPip || !player.isPlaying) return
        val node = _state.value.node
        if (settings.settings.value.backgroundVideoAudio && node != null) {
            handedOver = true
            audio.playFiles(listOf(node), 0, player.currentPosition)
        }
        player.pause()
    }

    fun onForeground() {
        if (!handedOver) return
        handedOver = false
        val position = audio.ui.value.takeIf { it.current?.key == _state.value.node?.key }?.position
        audio.stop()
        position?.let(player::seekTo)
        player.play()
    }

    fun fileInfo(onReady: (FileNode) -> Unit) {
        val node = _state.value.node ?: return
        viewModelScope.launch { withContext(Dispatchers.IO) { gateway.stat(node.ref) }?.let(onReady) }
    }

    override fun onCleared() {
        player.release()
    }

    companion object {
        val subtitleTypes = mapOf("srt" to MimeTypes.APPLICATION_SUBRIP, "vtt" to MimeTypes.TEXT_VTT, "ass" to MimeTypes.TEXT_SSA, "ssa" to MimeTypes.TEXT_SSA, "ttml" to MimeTypes.APPLICATION_TTML)
    }
}

private enum class Panel { SPEED, SLEEP, AUDIO, SUBTITLES, SUBTITLE_FILE, PLAYLIST }

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: VideoPlayerViewModel = hiltViewModel()) {
    LightSystemBarIcons()
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val activity = LocalActivity.current as MainActivity
    val inPip by activity.inPictureInPicture.collectAsStateWithLifecycle()
    val settings = LocalAppSettings.current
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var resize by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var hint by remember { mutableStateOf<Pair<ImageVector, String>?>(null) }
    var brightness by remember { mutableFloatStateOf(activity.window.attributes.screenBrightness.takeIf { it >= 0 } ?: 0.5f) }
    var orientation by remember { mutableIntStateOf(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) }
    val pipSupported = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    fun pipParams(auto: Boolean): PictureInPictureParams {
        // Android refuses extreme shapes, so the ratio is limited to what it accepts.
        val ratio = state.aspect?.takeIf { it.toFloat() in 0.42f..2.39f } ?: Rational(16, 9)
        val builder = PictureInPictureParams.Builder().setAspectRatio(ratio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(auto).setSeamlessResizeEnabled(true)
        return builder.build()
    }

    fun enterPip() {
        runCatching { activity.enterPictureInPictureMode(pipParams(false)) }
    }

    DisposableEffect(Unit) {
        val window = activity.window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val before = window.attributes.screenBrightness
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.attributes = window.attributes.apply { screenBrightness = before }
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity.onLeaveHint = null
            // Otherwise the next screen would shrink into a window when the app is left.
            if (pipSupported) runCatching { activity.setPictureInPictureParams(pipParams(false)) }
        }
    }
    LaunchedEffect(controls) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (controls) bars.show(WindowInsetsCompat.Type.systemBars()) else bars.hide(WindowInsetsCompat.Type.systemBars())
    }
    LaunchedEffect(state.playing, state.aspect, settings.backgroundVideoAudio) {
        val auto = state.playing && pipSupported && !settings.backgroundVideoAudio
        if (pipSupported) runCatching { activity.setPictureInPictureParams(pipParams(auto)) }
        if (state.playing) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        activity.onLeaveHint = if (auto && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) ::enterPip else null
    }
    LaunchedEffect(controls, state.playing, panel) {
        if (controls && state.playing && panel == null) {
            delay(3_500)
            controls = false
        }
    }
    LaunchedEffect(hint) { if (hint != null) { delay(700); hint = null } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.onBackground(activity.isInPictureInPictureMode) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { model.onForeground() }
    BackHandler(locked) { controls = true }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            { PlayerView(it).apply { useController = false; player = model.player; setShutterBackgroundColor(android.graphics.Color.BLACK) } },
            Modifier.fillMaxSize(),
            update = {
                it.resizeMode = resize
                // Relative to the text size setting, not to the view, which is very tall in portrait.
                it.subtitleView?.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, 19f * settings.subtitleScale)
                // Moves above the control bar while that is visible.
                it.subtitleView?.setBottomPaddingFraction(if (controls && !locked) 0.2f else 0.08f)
            },
        )
        if (inPip) return@Box
        val forward = stringResource(R.string.video_seconds, 10)
        Box(
            Modifier.fillMaxSize()
                .pointerInput(locked) {
                    detectTapGestures(
                        onTap = { controls = !controls },
                        onDoubleTap = { at ->
                            if (locked) return@detectTapGestures
                            when {
                                at.x < size.width * 0.35f -> { model.player.seekBack(); hint = PdIcons.Rewind to "−$forward" }
                                at.x > size.width * 0.65f -> { model.player.seekForward(); hint = PdIcons.Forward to "+$forward" }
                                else -> model.toggle()
                            }
                        },
                    )
                }
                .pointerInput(locked) {
                    if (locked) return@pointerInput
                    var left = true
                    var volume = 0f
                    detectVerticalDragGestures(
                        onDragStart = { at ->
                            left = at.x < size.width / 2
                            volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                        },
                    ) { change, delta ->
                        change.consume()
                        val step = -delta / size.height * 1.3f
                        if (left) {
                            brightness = (brightness + step).coerceIn(0.01f, 1f)
                            activity.window.attributes = activity.window.attributes.apply { screenBrightness = brightness }
                            hint = PdIcons.Brightness to Formats.percent(context, brightness)
                        } else {
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            volume = (volume + step * max).coerceIn(0f, max.toFloat())
                            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(volume), 0) }
                            hint = PdIcons.Volume to Formats.percent(context, volume / max)
                        }
                    }
                },
        )
        if (state.buffering && !state.failed) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        hint?.let { (icon, text) ->
            Row(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 72.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = Space.lg, vertical = Space.sm), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
                Text(text, Modifier.padding(start = Space.sm), color = Color.White)
            }
        }
        if (state.failed) Column(Modifier.align(Alignment.Center).padding(Space.huge), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.lg)) {
            Icon(PdIcons.Warning, null, Modifier.size(44.dp), tint = Color.White)
            Text(stringResource(R.string.video_unsupported), color = Color.White, style = MaterialTheme.typography.bodyLarge)
            Button({ state.node?.let(actions::openWith) }) { Text(stringResource(R.string.action_open_with)) }
        }
        if (locked) {
            AnimatedVisibility(controls, Modifier.align(Alignment.CenterStart).safeDrawingPadding(), enter = fadeIn(), exit = fadeOut()) {
                PdIconButton(PdIcons.Lock, stringResource(R.string.video_unlock), { locked = false }, Modifier.padding(Space.lg).background(Color.Black.copy(alpha = 0.6f), CircleShape), tint = Color.White)
            }
        } else {
            AnimatedVisibility(controls, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
                VideoControls(
                    state, model, onBack, onPanel = { panel = it }, onLock = { locked = true }, onPip = if (pipSupported) ({ enterPip() }) else null,
                    onInfo = { model.fileInfo { actions.show(ActionDialog.Properties(listOf(it))) } },
                    onAspect = {
                        resize = when (resize) {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                        hint = PdIcons.Fit to resources.getString(
                            when (resize) {
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> R.string.video_crop
                                AspectRatioFrameLayout.RESIZE_MODE_FILL -> R.string.video_stretch
                                else -> R.string.video_fit
                            },
                        )
                    },
                    onRotate = {
                        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                        orientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        activity.requestedOrientation = orientation
                    },
                )
            }
        }
    }
    when (panel) {
        null -> Unit
        Panel.SPEED -> ChoiceDialog(stringResource(R.string.player_speed), playbackSpeeds.map { it to "${it}x" }, state.speed, model::setSpeed) { panel = null }
        Panel.SLEEP -> SleepDialog(state.sleepAt != null, model::sleepIn) { panel = null }
        Panel.AUDIO -> TrackSheet(stringResource(R.string.video_audio_track), state.tracks, C.TRACK_TYPE_AUDIO, model, { panel = null })
        Panel.SUBTITLES -> TrackSheet(stringResource(R.string.video_subtitles), state.tracks, C.TRACK_TYPE_TEXT, model, { panel = null }) { panel = Panel.SUBTITLE_FILE }
        Panel.SUBTITLE_FILE -> PickerDialog(
            stringResource(R.string.video_subtitle_file), pickFolder = false, onPick = { ref, name -> panel = null; model.addSubtitle(ref, name) }, onDismiss = { panel = null },
            accepts = { it.extension in VideoPlayerViewModel.subtitleTypes },
        )
        Panel.PLAYLIST -> PdSheet({ panel = null }) {
            SheetTitle(stringResource(R.string.video_playlist))
            model.playlist.take(300).forEachIndexed { i, node -> FileRow(node, FileItemCallbacks({ model.open(i); panel = null }, {}, null), highlighted = i == state.index) }
        }
    }
}

@Composable
private fun VideoControls(
    state: VideoState, model: VideoPlayerViewModel, onBack: () -> Unit, onPanel: (Panel) -> Unit, onLock: () -> Unit, onPip: (() -> Unit)?, onInfo: () -> Unit, onAspect: () -> Unit, onRotate: () -> Unit,
) {
    val white = Color.White
    val shade = Color.Black.copy(alpha = 0.45f)
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(shade).safeDrawingPadding(), verticalAlignment = Alignment.CenterVertically) {
            PdIconButton(PdIcons.Back, stringResource(R.string.action_back), onBack, tint = white)
            Text(state.node?.name.orEmpty(), Modifier.weight(1f), color = white, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            PdIconButton(PdIcons.Subtitles, stringResource(R.string.video_subtitles), { onPanel(Panel.SUBTITLES) }, tint = white)
            PdIconButton(PdIcons.Audio, stringResource(R.string.video_audio_track), { onPanel(Panel.AUDIO) }, tint = white)
            PdIconButton(PdIcons.Info, stringResource(R.string.action_properties), onInfo, tint = white)
        }
        Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(Space.xxl), Alignment.CenterVertically) {
            PdIconButton(PdIcons.Previous, stringResource(R.string.player_previous), model::previous, Modifier.background(shade, CircleShape), tint = white)
            PdIconButton(if (state.playing) PdIcons.Pause else PdIcons.Play, stringResource(if (state.playing) R.string.action_pause else R.string.action_play), model::toggle, Modifier.size(68.dp).background(shade, CircleShape), tint = white)
            PdIconButton(PdIcons.Next, stringResource(R.string.player_next), model::next, Modifier.background(shade, CircleShape), enabled = state.index < state.count - 1, tint = white)
        }
        Column(Modifier.align(Alignment.BottomCenter).background(shade).safeDrawingPadding().padding(horizontal = Space.md)) {
            var dragging by remember { mutableStateOf<Float?>(null) }
            val duration = state.duration.coerceAtLeast(1).toFloat()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Formats.duration(dragging?.toLong() ?: state.position), color = white, style = MaterialTheme.typography.labelSmall)
                Slider(
                    dragging ?: state.position.toFloat().coerceIn(0f, duration), { dragging = it }, Modifier.weight(1f).padding(horizontal = Space.sm), valueRange = 0f..duration,
                    onValueChangeFinished = { dragging?.let { model.player.seekTo(it.toLong()) }; dragging = null },
                    colors = SliderDefaults.colors(thumbColor = white, activeTrackColor = white, inactiveTrackColor = white.copy(alpha = 0.35f)),
                )
                Text(Formats.duration(state.duration), color = white, style = MaterialTheme.typography.labelSmall)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                PdIconButton(PdIcons.Lock, stringResource(R.string.video_lock), onLock, tint = white)
                PdIconButton(PdIcons.Speed, stringResource(R.string.player_speed), { onPanel(Panel.SPEED) }, tint = white)
                PdIconButton(PdIcons.Timer, stringResource(R.string.player_sleep), { onPanel(Panel.SLEEP) }, tint = white)
                if (state.count > 1) PdIconButton(PdIcons.Playlist, stringResource(R.string.video_playlist), { onPanel(Panel.PLAYLIST) }, tint = white)
                PdIconButton(PdIcons.Fit, stringResource(R.string.video_aspect), onAspect, tint = white)
                PdIconButton(PdIcons.Rotate, stringResource(R.string.action_rotate), onRotate, tint = white)
                if (onPip != null) PdIconButton(PdIcons.Pip, stringResource(R.string.video_pip), onPip, tint = white)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TrackSheet(title: String, tracks: Tracks, type: Int, model: VideoPlayerViewModel, onDismiss: () -> Unit, onLoadFile: (() -> Unit)? = null) = PdSheet(onDismiss) {
    SheetTitle(title)
    val groups = tracks.groups.filter { it.type == type }
    if (type == C.TRACK_TYPE_TEXT) ActionRow(stringResource(R.string.video_no_subtitles), { model.selectTrack(null, type); onDismiss() }, icon = if (groups.none { it.isSelected }) PdIcons.Check else PdIcons.Close)
    if (groups.isEmpty() && type == C.TRACK_TYPE_AUDIO) Text(stringResource(R.string.video_no_audio), Modifier.padding(horizontal = Space.xl), style = MaterialTheme.typography.bodyMedium)
    groups.forEachIndexed { i, group ->
        val format = group.getTrackFormat(0)
        val language = format.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).displayLanguage }
        val name = listOfNotNull(format.label, language).joinToString(" · ").ifEmpty { stringResource(R.string.video_track, i + 1) }
        ActionRow(name, { model.selectTrack(group, type); onDismiss() }, icon = if (group.isSelected) PdIcons.Check else if (type == C.TRACK_TYPE_AUDIO) PdIcons.Audio else PdIcons.Subtitles, enabled = group.isTrackSupported(0), summary = if (group.isTrackSupported(0)) null else stringResource(R.string.player_unsupported))
    }
    if (onLoadFile != null) ActionRow(stringResource(R.string.video_subtitle_file), onLoadFile, icon = PdIcons.Folder)
}
