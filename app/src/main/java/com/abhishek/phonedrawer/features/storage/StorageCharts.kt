package com.abhishek.phonedrawer.features.storage

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abhishek.phonedrawer.core.designsystem.LocalMotion
import com.abhishek.phonedrawer.core.designsystem.PdTheme
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Fixed colour per kind of data, in an order whose neighbours stay distinguishable with colour
 * vision deficiency. Light and dark steps were validated separately against the app's surfaces.
 */
object ChartColors {
    private val light = listOf(0xFF257DE0, 0xFFF47230, 0xFF00B894, 0xFFF2A600, 0xFFEE7FAC, 0xFF008A17, 0xFF6A4CE2).map { Color(it) }
    private val dark = listOf(0xFF338CED, 0xFFE76624, 0xFF00A888, 0xFFD28E05, 0xFFE24D8B, 0xFF0AAC23, 0xFF9887EF).map { Color(it) }

    @Composable
    fun series(slot: Int): Color = (if (PdTheme.extra.isDark) dark else light)[slot]

    /** For space that is not a category: system files and what the app cannot see. */
    val neutral: Color @Composable get() = if (PdTheme.extra.isDark) Color(0xFF6B7484) else Color(0xFFA5AEBC)
}

data class Slice(val id: String, val label: String, val value: Long, val color: Color)

/** Ring with a gap between segments. Tapping a segment selects it; the centre shows [center]. */
@Composable
fun Donut(slices: List<Slice>, selected: String?, onSelect: (String?) -> Unit, description: String, modifier: Modifier = Modifier, center: @Composable () -> Unit) {
    val total = slices.sumOf { it.value }.coerceAtLeast(1)
    val motion = LocalMotion.current
    var started by remember { mutableStateOf(!motion) }
    LaunchedEffect(Unit) { started = true }
    val sweep by animateFloatAsState(if (started) 1f else 0f, tween(if (motion) 600 else 0), label = "donut")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(modifier.size(208.dp).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(slices) {
                detectTapGestures { tap ->
                    val dx = tap.x - size.width / 2f
                    val dy = tap.y - size.height / 2f
                    val distance = hypot(dx, dy) / (size.width / 2f)
                    if (distance < 0.55f || distance > 1.05f) {
                        onSelect(null)
                        return@detectTapGestures
                    }
                    var angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat() + 90f
                    if (angle < 0) angle += 360f
                    var start = 0f
                    val hit = slices.firstOrNull { s -> start += s.value * 360f / total; angle <= start }
                    onSelect(hit?.id.takeIf { it != selected })
                }
            },
        ) {
            val width = 24.dp.toPx()
            val inset = width / 2 + 3.dp.toPx()
            val arc = Size(size.width - inset * 2, size.height - inset * 2)
            val gap = Math.toDegrees((2.dp.toPx() / (arc.width / 2)).toDouble()).toFloat()
            if (slices.isEmpty()) drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(width))
            var start = -90f
            for (slice in slices) {
                val angle = slice.value * 360f / total * sweep
                val visible = (angle - gap).coerceAtLeast(0.6f)
                val active = selected == null || selected == slice.id
                drawArc(
                    slice.color.copy(alpha = if (active) 1f else 0.3f), start + gap / 2, visible, false, Offset(inset, inset), arc,
                    style = Stroke(if (selected == slice.id) width + 5.dp.toPx() else width),
                )
                start += angle
            }
        }
        center()
    }
}

/** Single-series line of used space over the recorded days, with the end point marked. */
@Composable
fun TrendLine(values: List<Pair<Long, Long>>, description: String, modifier: Modifier = Modifier) {
    val color = ChartColors.series(0)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val surface = MaterialTheme.colorScheme.surfaceContainer
    Canvas(modifier.semantics { contentDescription = description }) {
        val minX = values.minOf { it.first }
        val spanX = (values.maxOf { it.first } - minX).coerceAtLeast(1)
        val low = values.minOf { it.second }
        val spanY = (values.maxOf { it.second } - low).coerceAtLeast(1)
        val pad = 8.dp.toPx()
        fun at(p: Pair<Long, Long>) = Offset(
            pad + (p.first - minX).toFloat() / spanX * (size.width - pad * 2),
            pad + (1 - (p.second - low).toFloat() / spanY) * (size.height - pad * 2),
        )
        drawLine(grid, Offset(0f, size.height - 1), Offset(size.width, size.height - 1), 1.dp.toPx())
        drawLine(grid, Offset(0f, pad), Offset(size.width, pad), 1.dp.toPx())
        val path = Path()
        values.forEachIndexed { i, v -> at(v).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val end = at(values.last())
        drawCircle(surface, 6.dp.toPx(), end)
        drawCircle(color, 4.dp.toPx(), end)
    }
}

data class TreemapItem(val key: String, val label: String, val detail: String, val value: Long, val openable: Boolean)

/** Squarified layout: rectangles whose areas match the values, kept as close to squares as possible. */
object Treemap {
    fun layout(values: List<Long>, width: Float, height: Float): List<Rect> {
        val total = values.sum().toFloat()
        if (total <= 0 || width <= 0 || height <= 0) return values.map { Rect.Zero }
        val areas = values.map { it / total * width * height }
        val result = ArrayList<Rect>(values.size)
        var x = 0f
        var y = 0f
        var w = width
        var h = height
        var i = 0
        while (i < areas.size) {
            val side = minOf(w, h)
            var end = i + 1
            var sum = areas[i]
            var worst = ratio(areas, i, end, sum, side)
            while (end < areas.size) {
                val next = ratio(areas, i, end + 1, sum + areas[end], side)
                if (next > worst) break
                sum += areas[end]
                worst = next
                end++
            }
            val thickness = if (side > 0) sum / side else 0f
            var along = 0f
            for (k in i until end) {
                val length = if (thickness > 0) areas[k] / thickness else 0f
                result += if (w >= h) Rect(x, y + along, x + thickness, y + along + length) else Rect(x + along, y, x + along + length, y + thickness)
                along += length
            }
            if (w >= h) {
                x += thickness
                w -= thickness
            } else {
                y += thickness
                h -= thickness
            }
            i = end
        }
        return result
    }

    private fun ratio(areas: List<Float>, from: Int, to: Int, sum: Float, side: Float): Float {
        var max = 0f
        var min = Float.MAX_VALUE
        for (k in from until to) {
            max = maxOf(max, areas[k])
            min = minOf(min, areas[k])
        }
        if (min <= 0f || sum <= 0f) return Float.MAX_VALUE
        val s = side * side
        return maxOf(s * max / (sum * sum), sum * sum / (s * min))
    }
}

/** One hue, deeper for larger folders; every block that fits its text is labelled directly. */
@Composable
fun TreemapView(items: List<TreemapItem>, onOpen: (TreemapItem) -> Unit, modifier: Modifier = Modifier) {
    val base = ChartColors.series(0)
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val width = with(density) { maxWidth.toPx() }
        val height = with(density) { maxHeight.toPx() }
        val rects = remember(items, width, height) { Treemap.layout(items.map { it.value }, width, height) }
        val largest = items.maxOfOrNull { it.value } ?: 1
        items.forEachIndexed { i, item ->
            val r = rects[i]
            if (r.width < 4 || r.height < 4) return@forEachIndexed
            with(density) {
                val strength = 0.28f + 0.72f * kotlin.math.sqrt(item.value.toFloat() / largest)
                val fill = base.copy(alpha = strength).compositeOver(surface)
                val text = if (strength > 0.62f) Color.White else MaterialTheme.colorScheme.onSurface
                Surface(
                    onClick = { onOpen(item) }, enabled = item.openable,
                    modifier = Modifier.offset(r.left.toDp(), r.top.toDp()).size(r.width.toDp(), r.height.toDp()).padding(1.dp)
                        .semantics { contentDescription = "${item.label}, ${item.detail}" },
                    shape = MaterialTheme.shapes.extraSmall, color = fill, contentColor = text,
                ) {
                    if (r.width.toDp() > 54.dp && r.height.toDp() > 34.dp) {
                        Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                            Text(item.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.detail, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
