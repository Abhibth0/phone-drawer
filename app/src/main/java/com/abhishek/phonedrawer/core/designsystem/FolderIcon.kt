package com.abhishek.phonedrawer.core.designsystem

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.datastore.FolderShape

/** Five tones derived from one colour; the default matches the Phone Drawer sky blue exactly. */
@Immutable
data class FolderPalette(val highlight: Color, val back: Color, val front: Color, val edge: Color, val outline: Color) {
    companion object {
        val SkyBlue = FolderPalette(
            Color(0xFFA7E4FF), Color(0xFF78D4FF), Color(0xFF51B9F5), Color(0xFF319CE5), Color(0xFF248BCB),
        )
        val SKY_BLUE_ARGB = 0xFF51B9F5.toInt()

        fun from(color: Int): FolderPalette {
            if (color == SKY_BLUE_ARGB) return SkyBlue
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(color, hsv)
            fun tone(saturation: Float, value: Float) = Color(
                android.graphics.Color.HSVToColor(
                    floatArrayOf(hsv[0], (hsv[1] * saturation).coerceIn(0f, 1f), value.coerceIn(0f, 1f)),
                ),
            )
            val v = hsv[2]
            return FolderPalette(
                highlight = tone(0.5f, v + (1 - v) * 0.8f + 0.02f),
                back = tone(0.72f, v + (1 - v) * 0.5f),
                front = Color(color),
                edge = tone(1.12f, v * 0.86f),
                outline = tone(1.15f, v * 0.74f),
            )
        }
    }
}

/** Colours offered in the picker, in display order. */
object FolderColors {
    val presets: List<Pair<String, Int>> = listOf(
        "sky" to FolderPalette.SKY_BLUE_ARGB,
        "ocean" to 0xFF2F7DE1.toInt(),
        "yellow" to 0xFFF6C945.toInt(),
        "orange" to 0xFFF59345.toInt(),
        "red" to 0xFFE85D5D.toInt(),
        "pink" to 0xFFF07FB4.toInt(),
        "purple" to 0xFF9B7BEA.toInt(),
        "green" to 0xFF56B870.toInt(),
        "mint" to 0xFF6FD6BC.toInt(),
        "teal" to 0xFF2FA7A8.toInt(),
        "brown" to 0xFFB08462.toInt(),
        "graphite" to 0xFF565E6B.toInt(),
        "gray" to 0xFFA4ACB8.toInt(),
    )
}

/** Symbols that can be embossed on a folder; the name is what gets stored. */
enum class FolderSymbol(val icon: ImageVector) {
    STAR(PdIcons.Star), HEART(PdIcons.Heart), LOCK(PdIcons.Lock), CAMERA(PdIcons.Camera), MUSIC(PdIcons.Music),
    VIDEO(PdIcons.Video), CODE(PdIcons.Code), WORK(PdIcons.Work), DOCUMENTS(PdIcons.Document),
    DOWNLOADS(PdIcons.Download), PERSONAL(PdIcons.Person);

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name }
    }
}

/** Layered folder, drawn as vectors so that it stays sharp at any size. */
@Composable
fun FolderIcon(
    modifier: Modifier = Modifier,
    color: Int = LocalAppSettings.current.folderColor ?: FolderPalette.SKY_BLUE_ARGB,
    symbol: FolderSymbol? = null,
    shape: FolderShape = LocalAppSettings.current.folderShape,
) {
    val palette = remember(color) { FolderPalette.from(color) }
    val painter = symbol?.let { rememberVectorPainter(it.icon) }
    // Dark symbols on light folders and the other way round, always in the folder's own hue.
    val symbolTint = remember(color) {
        ColorFilter.tint(if (palette.front.luminance() > 0.62f) palette.outline.darker() else Color.White.copy(alpha = 0.92f))
    }
    Spacer(
        modifier.aspectRatio(1.18f).drawWithCache {
            val w = size.width
            val h = size.height
            val r = w * when (shape) {
                FolderShape.CLASSIC -> 0.085f
                FolderShape.FLAT -> 0.12f
                FolderShape.SHARP -> 0.035f
            }
            val top = h * 0.07f
            val shoulder = h * 0.19f
            val bottom = h * 0.95f
            val left = w * 0.03f
            val right = w * 0.97f

            val back = Path().apply {
                moveTo(left, top + r)
                quadraticTo(left, top, left + r, top)
                lineTo(w * 0.36f, top)
                cubicTo(w * 0.41f, top, w * 0.42f, shoulder, w * 0.48f, shoulder)
                lineTo(right - r, shoulder)
                quadraticTo(right, shoulder, right, shoulder + r)
                lineTo(right, bottom - r)
                quadraticTo(right, bottom, right - r, bottom)
                lineTo(left + r, bottom)
                quadraticTo(left, bottom, left, bottom - r)
                close()
            }
            val frontTop = h * 0.31f
            val front = Path().apply {
                addRoundRect(RoundRect(Rect(left, frontTop, right, bottom), CornerRadius(r)))
            }
            val backBrush = if (shape == FolderShape.FLAT) {
                Brush.verticalGradient(listOf(palette.back, palette.back))
            } else {
                Brush.verticalGradient(listOf(palette.highlight, palette.back), top, frontTop + h * 0.1f)
            }
            val frontBrush = if (shape == FolderShape.FLAT) {
                Brush.verticalGradient(listOf(palette.front, palette.front))
            } else {
                Brush.verticalGradient(
                    0f to palette.back, 0.35f to palette.front, 1f to palette.edge, startY = frontTop, endY = bottom,
                )
            }
            val shadow = Brush.verticalGradient(
                listOf(Color.Transparent, palette.outline.copy(alpha = 0.35f)), frontTop - h * 0.07f, frontTop + h * 0.01f,
            )
            val symbolSize = Size(h * 0.36f, h * 0.36f)
            val symbolAt = Offset((w - symbolSize.width) / 2, frontTop + (bottom - frontTop - symbolSize.height) / 2)
            val line = (w * 0.012f).coerceAtLeast(0.6f)

            onDrawBehind {
                drawPath(back, backBrush)
                if (shape != FolderShape.FLAT) {
                    // Soft contact shadow of the front panel on the back panel.
                    drawRect(shadow, Offset(left, frontTop - h * 0.07f), Size(right - left, h * 0.09f))
                }
                drawPath(front, frontBrush)
                if (shape != FolderShape.FLAT) {
                    drawLine(
                        Color.White.copy(alpha = 0.55f), Offset(left + r, frontTop + line), Offset(right - r, frontTop + line),
                        strokeWidth = line * 1.4f, cap = StrokeCap.Round,
                    )
                    drawPath(front, palette.outline.copy(alpha = 0.28f), style = Stroke(line))
                }
                if (painter != null) {
                    translate(symbolAt.x, symbolAt.y) { with(painter) { draw(symbolSize, colorFilter = symbolTint) } }
                }
            }
        },
    )
}

private fun Color.darker(): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(toArgb(), hsv)
    hsv[2] *= 0.6f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** Logo used inside the app: the launcher icon's drawer without its background. */
@Composable
fun BrandMark(modifier: Modifier = Modifier) {
    val painter = painterResource(R.drawable.ic_launcher_foreground)
    Spacer(
        modifier.drawWithCache {
            // The launcher artwork keeps a wide safe margin; crop to the drawer itself.
            val zoom = 1.75f
            val full = Size(size.width * zoom, size.height * zoom)
            onDrawBehind {
                translate((size.width - full.width) / 2, (size.height - full.height) / 2) { with(painter) { draw(full) } }
            }
        },
    )
}
