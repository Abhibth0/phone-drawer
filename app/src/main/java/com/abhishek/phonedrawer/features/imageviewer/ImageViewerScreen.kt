package com.abhishek.phonedrawer.features.imageviewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.exifinterface.media.ExifInterface
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.designsystem.LightSystemBarIcons
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.LocalMotion
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.core.media.ThumbnailRequest
import com.abhishek.phonedrawer.core.transfer.FileChange
import com.abhishek.phonedrawer.data.files.FileEvents
import com.abhishek.phonedrawer.features.common.ActionDialog
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.HandoffStore
import com.abhishek.phonedrawer.features.common.LocalFavoriteKeys
import com.abhishek.phonedrawer.features.common.TypeColors
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class ImageViewerViewModel @Inject constructor(
    handle: SavedStateHandle,
    handoff: HandoffStore,
    events: FileEvents,
    private val gateway: StorageGateway,
    private val dispatchers: AppDispatchers,
) : ViewModel() {
    private val key = handle.toRoute<Route.ImageViewer>().key
    private val _images = MutableStateFlow(
        handoff.siblings.takeIf { list -> list.any { it.key == key } } ?: listOf(FileNode(StorageRef.parse(key), key.substringAfterLast('/'), false)),
    )
    val images = _images.asStateFlow()
    val start = _images.value.indexOfFirst { it.key == key }.coerceAtLeast(0)

    init {
        viewModelScope.launch {
            events.changes.collect { change ->
                when (change) {
                    is FileChange.Removed -> _images.update { list -> list.filter { it.key != change.ref.key } }
                    is FileChange.Relocated -> gateway.stat(change.to)?.let { moved -> _images.update { list -> list.map { if (it.key == change.from.key) moved else it } } }
                    is FileChange.Created -> Unit
                }
            }
        }
    }

    /** Pixel size without decoding; null when Android can't read the format. */
    suspend fun dimensions(node: FileNode): IntSize? = withContext(dispatchers.io) {
        runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            gateway.openInput(node.ref).use { BitmapFactory.decodeStream(it, null, o) }
            if (o.outWidth > 0) IntSize(o.outWidth, o.outHeight) else null
        }.getOrNull()
    }

    suspend fun regionDecoder(node: FileNode): BitmapRegionDecoder? = withContext(dispatchers.io) {
        runCatching {
            // Rotated photos would need the region mapped back; they stay with the sampled image.
            val rotated = gateway.openInput(node.ref).use { ExifInterface(it).rotationDegrees != 0 }
            if (rotated) return@runCatching null
            @Suppress("DEPRECATION")
            gateway.openInput(node.ref).use { if (Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(it) else BitmapRegionDecoder.newInstance(it, false) }
        }.getOrNull()
    }

    suspend fun region(decoder: BitmapRegionDecoder, rect: Rect, sample: Int): Bitmap? = withContext(dispatchers.io) {
        runCatching { synchronized(decoder) { if (decoder.isRecycled) null else decoder.decodeRegion(rect, BitmapFactory.Options().apply { inSampleSize = sample }) } }.getOrNull()
    }
}

@Composable
fun ImageViewerScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: ImageViewerViewModel = hiltViewModel()) {
    val images by model.images.collectAsStateWithLifecycle()
    if (images.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    LightSystemBarIcons()
    val activity = LocalActivity.current
    val settings = LocalAppSettings.current
    val pager = rememberPagerState(model.start) { images.size }
    val scope = rememberCoroutineScope()
    var chrome by remember { mutableStateOf(true) }
    var slideshow by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    val rotations = remember { mutableStateMapOf<String, Int>() }
    val node = images[pager.currentPage.coerceIn(images.indices)]

    DisposableEffect(chrome) {
        val window = activity?.window
        if (window != null) WindowCompat.getInsetsController(window, window.decorView).let { if (chrome) it.show(WindowInsetsCompat.Type.systemBars()) else it.hide(WindowInsetsCompat.Type.systemBars()) }
        onDispose { if (window != null) WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars()) }
    }
    LaunchedEffect(slideshow, pager.currentPage) {
        if (slideshow) {
            delay(settings.slideshowSeconds * 1000L)
            pager.animateScrollToPage((pager.currentPage + 1) % images.size)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { images[it].key }, userScrollEnabled = !zoomed, beyondViewportPageCount = 1) { page ->
            ZoomableImage(
                images[page], model, rotations[images[page].key] ?: 0, active = page == pager.currentPage, onTap = { chrome = !chrome; slideshow = false },
                onZoomed = { if (page == pager.currentPage) zoomed = it }, onOpenWith = { actions.openWith(images[page]) },
            )
        }
        val shade = Color.Black.copy(alpha = 0.5f)
        AnimatedVisibility(chrome, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().background(shade).statusBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                PdIconButton(PdIcons.Back, stringResource(R.string.action_back), onBack, tint = Color.White)
                Column(Modifier.weight(1f)) {
                    Text(node.name, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    if (images.size > 1) Text("${pager.currentPage + 1} / ${images.size}", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
                }
                val favorite = node.key in LocalFavoriteKeys.current
                PdIconButton(if (favorite) PdIcons.StarFilled else PdIcons.Star, stringResource(if (favorite) R.string.action_favorite_remove else R.string.action_favorite_add), { actions.toggleFavorite(listOf(node)) }, tint = if (favorite) TypeColors.gold else Color.White)
                Box {
                    PdIconButton(PdIcons.More, stringResource(R.string.action_more), { menu = true }, tint = Color.White)
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.image_slideshow)) }, { menu = false; chrome = false; slideshow = true }, leadingIcon = { Icon(PdIcons.Slideshow, null, Modifier.size(20.dp)) }, enabled = images.size > 1)
                        DropdownMenuItem({ Text(stringResource(R.string.image_wallpaper)) }, { menu = false; actions.setWallpaper(node) }, leadingIcon = { Icon(PdIcons.Wallpaper, null, Modifier.size(20.dp)) })
                        DropdownMenuItem({ Text(stringResource(R.string.action_rename)) }, { menu = false; actions.show(ActionDialog.Rename(node)) }, leadingIcon = { Icon(PdIcons.Rename, null, Modifier.size(20.dp)) }, enabled = node.canWrite)
                        DropdownMenuItem({ Text(stringResource(R.string.action_open_with)) }, { menu = false; actions.openWith(node) }, leadingIcon = { Icon(PdIcons.OpenWith, null, Modifier.size(20.dp)) })
                        DropdownMenuItem({ Text(stringResource(R.string.action_show_in_folder)) }, { menu = false; actions.showInFolder(node) }, leadingIcon = { Icon(PdIcons.Folder, null, Modifier.size(20.dp)) })
                    }
                }
            }
        }
        AnimatedVisibility(chrome, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.fillMaxWidth().background(shade).navigationBarsPadding()) {
                if (images.size > 1) ThumbnailStrip(images, pager.currentPage) { scope.launch { pager.scrollToPage(it) } }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                    PdIconButton(PdIcons.Share, stringResource(R.string.action_share), { actions.share(listOf(node)) }, tint = Color.White)
                    PdIconButton(PdIcons.Rotate, stringResource(R.string.action_rotate), { rotations[node.key] = ((rotations[node.key] ?: 0) + 90) % 360 }, tint = Color.White)
                    PdIconButton(PdIcons.Info, stringResource(R.string.action_properties), { actions.show(ActionDialog.Properties(listOf(node))) }, tint = Color.White)
                    PdIconButton(PdIcons.Trash, stringResource(R.string.action_delete), { actions.delete(listOf(node)) }, tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun ThumbnailStrip(images: List<FileNode>, current: Int, onSelect: (Int) -> Unit) {
    val state = rememberLazyListState(current)
    LaunchedEffect(current) { state.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    LazyRow(Modifier.fillMaxWidth().height(60.dp), state, PaddingValues(horizontal = Space.sm, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(images, key = { _, n -> n.key }) { i, node ->
            AsyncImage(
                ThumbnailRequest.modelFor(node), node.name, contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).then(if (i == current) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier).clickable { onSelect(i) },
            )
        }
    }
}

/**
 * Shows a screen-sized version and, once zoomed in, sharpens only the visible part from the
 * original file. A 100-megapixel photo therefore never has to fit into memory.
 */
@Composable
private fun ZoomableImage(node: FileNode, model: ImageViewerViewModel, rotation: Int, active: Boolean, onTap: () -> Unit, onZoomed: (Boolean) -> Unit, onOpenWith: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val motion = LocalMotion.current
    var scale by remember(node.key) { mutableFloatStateOf(1f) }
    var offset by remember(node.key) { mutableStateOf(Offset.Zero) }
    var failed by remember(node.key) { mutableStateOf(false) }
    var loading by remember(node.key) { mutableStateOf(true) }
    var source by remember(node.key) { mutableStateOf<IntSize?>(null) }
    var detail by remember(node.key) { mutableStateOf<Pair<Rect, Bitmap>?>(null) }
    LaunchedEffect(node.key) { source = model.dimensions(node) }
    LaunchedEffect(active) { if (!active) { scale = 1f; offset = Offset.Zero; detail = null } }
    LaunchedEffect(scale > 1.01f) { onZoomed(scale > 1.01f) }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val width = with(density) { maxWidth.toPx() }
        val height = with(density) { maxHeight.toPx() }
        val size = source
        /** Size of the fitted image on screen at scale 1. */
        val fitted = if (size == null) Size(width, height) else (minOf(width / size.width, height / size.height)).let { Size(size.width * it, size.height * it) }
        val maxScale = if (size == null) 5f else maxOf(4f, size.width / fitted.width * 2)

        fun bounded(o: Offset, s: Float): Offset {
            val x = ((fitted.width * s - width) / 2).coerceAtLeast(0f)
            val y = ((fitted.height * s - height) / 2).coerceAtLeast(0f)
            return Offset(o.x.coerceIn(-x, x), o.y.coerceIn(-y, y))
        }

        LaunchedEffect(scale, offset, size, rotation) {
            detail = detail?.takeIf { scale > 1.5f }
            if (size == null || scale <= 1.5f || rotation != 0 || size.width <= fitted.width * 1.5f) return@LaunchedEffect
            delay(140)
            val decoder = model.regionDecoder(node) ?: return@LaunchedEffect
            try {
                val perPixel = size.width / (fitted.width * scale)
                val centerX = size.width / 2f - offset.x * perPixel
                val centerY = size.height / 2f - offset.y * perPixel
                val rect = Rect(
                    (centerX - width / 2 * perPixel).roundToInt().coerceAtLeast(0), (centerY - height / 2 * perPixel).roundToInt().coerceAtLeast(0),
                    (centerX + width / 2 * perPixel).roundToInt().coerceAtMost(size.width), (centerY + height / 2 * perPixel).roundToInt().coerceAtMost(size.height),
                )
                if (rect.width() > 0 && rect.height() > 0) {
                    model.region(decoder, rect, Integer.highestOneBit(perPixel.toInt().coerceAtLeast(1)))?.let { detail = rect to it }
                }
            } finally {
                synchronized(decoder) { decoder.recycle() }
            }
        }

        Box(
            Modifier.fillMaxSize()
                .pointerInput(node.key, size) {
                    detectTapGestures(
                        onTap = { onTap() },
                        onDoubleTap = { at ->
                            val target = if (scale > 1.05f) 1f else 2.8f.coerceAtMost(maxScale)
                            val center = Offset(width / 2, height / 2)
                            val from = scale
                            val fromOffset = offset
                            val toOffset = if (target == 1f) Offset.Zero else bounded((center - at) * (target - 1), target)
                            scope.launch {
                                Animatable(0f).animateTo(1f, tween(if (motion) 220 else 0)) {
                                    scale = from + (target - from) * value
                                    offset = fromOffset + (toOffset - fromOffset) * value
                                }
                            }
                        },
                    )
                }
                .pointerInput(node.key, size) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val zoom = event.calculateZoom()
                            // A single finger on an unzoomed image belongs to the pager.
                            if (scale > 1f || event.changes.count { it.pressed } > 1) {
                                val next = (scale * zoom).coerceIn(1f, maxScale)
                                val centroid = event.calculateCentroid(useCurrent = false)
                                if (centroid != Offset.Unspecified) {
                                    val fromCenter = centroid - Offset(width / 2, height / 2)
                                    offset = bounded((offset - fromCenter) * (next / scale) + fromCenter + event.calculatePan(), next)
                                }
                                scale = next
                                event.changes.forEach { if (it.pressed) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
        )
        AsyncImage(
            ImageRequest.Builder(context).data(node.ref.localPath?.let(::File) ?: Uri.parse(node.key)).precision(Precision.INEXACT).size((width * 1.2f).toInt().coerceAtLeast(1), (height * 1.2f).toInt().coerceAtLeast(1)).build(),
            node.name, contentScale = ContentScale.Fit, onSuccess = { loading = false }, onError = { loading = false; failed = true },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
                rotationZ = rotation.toFloat()
            },
        )
        val sharp = detail
        if (sharp != null && size != null && rotation == 0) {
            Canvas(Modifier.fillMaxSize()) {
                val perPixel = fitted.width * scale / size.width
                val left = width / 2 + offset.x - fitted.width * scale / 2 + sharp.first.left * perPixel
                val top = height / 2 + offset.y - fitted.height * scale / 2 + sharp.first.top * perPixel
                drawImage(sharp.second.asImageBitmap(), dstOffset = IntOffset(left.roundToInt(), top.roundToInt()), dstSize = IntSize((sharp.first.width() * perPixel).roundToInt(), (sharp.first.height() * perPixel).roundToInt()))
            }
        }
        if (loading) CircularProgressIndicator(color = Color.White)
        if (failed) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.lg)) {
            Icon(PdIcons.Image, null, Modifier.size(56.dp), tint = Color.White)
            Text(stringResource(R.string.image_failed), color = Color.White)
            Button(onOpenWith) { Text(stringResource(R.string.action_open_with)) }
        }
    }
}
