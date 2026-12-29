package com.abhishek.phonedrawer.features.vault

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.designsystem.MonoFont
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.data.vault.VaultItem
import com.abhishek.phonedrawer.data.vault.VaultStore
import com.abhishek.phonedrawer.domain.documents.TextEncoding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/** Lets the player read encrypted media directly; no decrypted copy ever touches the storage. */
@OptIn(UnstableApi::class)
class VaultDataSource(private val open: () -> SeekableByteChannel) : BaseDataSource(false) {
    private var channel: SeekableByteChannel? = null
    private var uri: Uri? = null
    private var left = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        val c = open().also { channel = it }
        c.position(dataSpec.position)
        left = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else c.size() - dataSpec.position
        transferStarted(dataSpec)
        return left
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left <= 0) return C.RESULT_END_OF_INPUT
        val n = channel?.read(ByteBuffer.wrap(buffer, offset, minOf(length.toLong(), left).toInt())) ?: -1
        if (n < 0) return C.RESULT_END_OF_INPUT
        left -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri
    override fun close() {
        if (channel != null) transferEnded()
        channel?.close()
        channel = null
        uri = null
    }
}

private const val MAX_TEXT = 2_000_000L

fun canPreview(item: VaultItem): Boolean = when (FileType.of(item.name)) {
    FileType.IMAGE, FileType.VIDEO, FileType.AUDIO -> true
    FileType.TEXT, FileType.CODE -> item.size <= MAX_TEXT
    else -> false
}

@Composable
fun VaultPreview(item: VaultItem, store: VaultStore, onBack: () -> Unit) = PdScaffold(item.name, onBack) { padding ->
    Box(Modifier.padding(padding).fillMaxSize()) {
        when (FileType.of(item.name)) {
            FileType.IMAGE -> VaultImage(item, store)
            FileType.VIDEO, FileType.AUDIO -> VaultPlayer(item, store)
            else -> {
                val text by produceState<String?>(null, item.id) { value = withContext(Dispatchers.IO) { runCatching { store.open(item).use { it.readBytes() }.let { b -> TextEncoding.detect(b).decode(b) } }.getOrDefault("") } }
                text?.let { Text(it, Modifier.verticalScroll(rememberScrollState()).padding(Space.lg), fontFamily = MonoFont.family, style = MaterialTheme.typography.bodyMedium) } ?: LoadingState()
            }
        }
    }
}

@Composable
private fun VaultImage(item: VaultItem, store: VaultStore) {
    var failed by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val bitmap by produceState<Bitmap?>(null, item.id) {
        value = withContext(Dispatchers.IO) { runCatching { decode(item, store, 2_560) }.getOrNull() }
        failed = value == null
    }
    val gestures = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        offset = if (scale == 1f) Offset.Zero else offset + pan
    }
    when {
        failed -> EmptyState(PdIcons.Image, stringResource(R.string.image_failed))
        bitmap == null -> LoadingState()
        else -> Image(
            bitmap!!.asImageBitmap(), item.name, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().background(Color.Black).transformable(gestures).graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
        )
    }
}

/** Sampled in memory; vault images never enter the thumbnail cache. */
internal fun decode(item: VaultItem, store: VaultStore, edge: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    store.open(item).use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0) return null
    val options = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit(maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / edge)) }
    return store.open(item).use { BitmapFactory.decodeStream(it, null, options) }
}

@OptIn(UnstableApi::class)
@Composable
private fun VaultPlayer(item: VaultItem, store: VaultStore) {
    val context = LocalContext.current
    val player = remember(item.id) {
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { VaultDataSource { store.channel(item) } })).build().apply {
            setMediaItem(MediaItem.fromUri("vault://item"))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView({ PlayerView(it).apply { this.player = player } }, Modifier.fillMaxSize().background(Color.Black))
}
