package com.abhishek.phonedrawer.core.designsystem

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abhishek.phonedrawer.core.datastore.AppSettings
import com.abhishek.phonedrawer.core.datastore.ThemeMode

/** Roles Material 3 has no slot for. */
@Immutable
data class ExtraColors(
    val success: Color,
    val warning: Color,
    val isDark: Boolean,
)

private val LocalExtraColors = staticCompositionLocalOf { ExtraColors(Color(0xFF16834B), Color(0xFFA65C00), false) }

/** Settings that influence drawing everywhere, provided once at the root. */
val LocalAppSettings = staticCompositionLocalOf { AppSettings() }

/** False when the user or the system asked for reduced motion. */
val LocalMotion = staticCompositionLocalOf { true }

object PdTheme {
    val extra: ExtraColors @Composable @ReadOnlyComposable get() = LocalExtraColors.current
}

object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val huge = 32.dp
}

object Motion {
    const val MICRO = 140
    const val STANDARD = 220
    const val LARGE = 300
}

// #1677F2 reaches only 4.1:1 on the light background, so text and controls use a slightly deeper tone.
private val LightPrimary = Color(0xFF1069DC)

private val Light = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFD),
    onPrimaryContainer = Color(0xFF0A3F86),
    secondary = Color(0xFF55B9F3),
    onSecondary = Color(0xFF00263B),
    secondaryContainer = Color(0xFFDFF1FC),
    onSecondaryContainer = Color(0xFF0B4263),
    tertiary = Color(0xFF16834B),
    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF151A23),
    surface = Color(0xFFF7F9FC),
    onSurface = Color(0xFF151A23),
    surfaceVariant = Color(0xFFEFF3F8),
    onSurfaceVariant = Color(0xFF5E687C),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFEFF3F8),
    surfaceContainerHighest = Color(0xFFE8EDF4),
    outline = Color(0xFFB4BDCB),
    outlineVariant = Color(0xFFE5EAF1),
    error = Color(0xFFC83232),
    onError = Color.White,
    errorContainer = Color(0xFFFBE4E4),
    onErrorContainer = Color(0xFF7D1717),
    inverseSurface = Color(0xFF252A34),
    inverseOnSurface = Color(0xFFF1F4F9),
    inversePrimary = Color(0xFF74B9FF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF74B9FF),
    onPrimary = Color(0xFF00274A),
    primaryContainer = Color(0xFF17385B),
    onPrimaryContainer = Color(0xFFD3E8FF),
    secondary = Color(0xFF7CCBF7),
    onSecondary = Color(0xFF00263B),
    secondaryContainer = Color(0xFF1C3A4D),
    onSecondaryContainer = Color(0xFFCDEBFB),
    tertiary = Color(0xFF4ADE80),
    background = Color(0xFF101216),
    onBackground = Color(0xFFF1F4F9),
    surface = Color(0xFF101216),
    onSurface = Color(0xFFF1F4F9),
    surfaceVariant = Color(0xFF22262E),
    onSurfaceVariant = Color(0xFFA3ADBC),
    surfaceContainerLowest = Color(0xFF0C0E11),
    surfaceContainerLow = Color(0xFF191C22),
    surfaceContainer = Color(0xFF191C22),
    surfaceContainerHigh = Color(0xFF22262E),
    surfaceContainerHighest = Color(0xFF2A2F39),
    outline = Color(0xFF5A6373),
    outlineVariant = Color(0xFF2D333D),
    error = Color(0xFFFB7185),
    onError = Color(0xFF4A0713),
    errorContainer = Color(0xFF52202A),
    onErrorContainer = Color(0xFFFFD9DE),
    inverseSurface = Color(0xFFE6EAF1),
    inverseOnSurface = Color(0xFF191C22),
    inversePrimary = LightPrimary,
)

private fun ColorScheme.amoled() = copy(
    primary = Color(0xFF64B5FF),
    background = Color.Black,
    surface = Color.Black,
    onBackground = Color.White,
    onSurface = Color.White,
    onSurfaceVariant = Color(0xFFA6A6AC),
    surfaceVariant = Color(0xFF151518),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0C0C0E),
    surfaceContainer = Color(0xFF0C0C0E),
    surfaceContainerHigh = Color(0xFF151518),
    surfaceContainerHighest = Color(0xFF1D1D21),
    outlineVariant = Color(0xFF242428),
)

fun contrast(a: Color, b: Color): Float {
    val x = a.luminance() + 0.05f
    val y = b.luminance() + 0.05f
    return maxOf(x, y) / minOf(x, y)
}

/** Moves [color] towards black or white until it is readable on [background]. */
fun readableOn(color: Color, background: Color, target: Float = 4.5f): Color {
    val towards = if (background.luminance() > 0.4f) Color.Black else Color.White
    var result = color
    var step = 0
    while (contrast(result, background) < target && step++ < 20) {
        result = towards.copy(alpha = 0.06f).compositeOver(result)
    }
    return result
}

private fun ColorScheme.withAccent(accent: Color): ColorScheme {
    val readable = readableOn(accent, background)
    return copy(
        primary = readable,
        onPrimary = if (contrast(Color.White, readable) >= 4.5f) Color.White else Color(0xFF10141B),
        primaryContainer = readable.copy(alpha = 0.18f).compositeOver(surfaceContainer),
        onPrimaryContainer = readableOn(readable, readable.copy(alpha = 0.18f).compositeOver(surfaceContainer), 7f),
        secondaryContainer = readable.copy(alpha = 0.14f).compositeOver(surfaceContainer),
        onSecondaryContainer = onSurface,
    )
}

@Composable
private fun ColorScheme.animated(enabled: Boolean): ColorScheme {
    @Composable
    fun animate(color: Color): Color {
        val value by animateColorAsState(color, if (enabled) tween(Motion.LARGE) else snap(), label = "theme")
        return value
    }
    return copy(
        primary = animate(primary),
        background = animate(background),
        surface = animate(surface),
        onSurface = animate(onSurface),
        onSurfaceVariant = animate(onSurfaceVariant),
        surfaceContainer = animate(surfaceContainer),
        surfaceContainerLow = animate(surfaceContainerLow),
        surfaceContainerHigh = animate(surfaceContainerHigh),
        surfaceVariant = animate(surfaceVariant),
    )
}

private fun typography(scale: Float): Typography {
    fun style(size: Float, line: Float, weight: FontWeight, spacing: Float = 0f) = TextStyle(
        fontSize = (size * scale).sp, lineHeight = (line * scale).sp, fontWeight = weight, letterSpacing = spacing.sp,
        lineBreak = LineBreak.Simple,
    )
    return Typography(
        displaySmall = style(34f, 42f, FontWeight.SemiBold, -0.5f),
        headlineMedium = style(26f, 32f, FontWeight.SemiBold, -0.3f),
        headlineSmall = style(22f, 28f, FontWeight.SemiBold, -0.2f),
        titleLarge = style(22f, 28f, FontWeight.SemiBold, -0.2f),
        titleMedium = style(18f, 24f, FontWeight.SemiBold, -0.1f),
        titleSmall = style(15f, 20f, FontWeight.SemiBold),
        bodyLarge = style(16f, 22f, FontWeight.Normal),
        bodyMedium = style(14f, 20f, FontWeight.Normal),
        bodySmall = style(12.5f, 17f, FontWeight.Normal),
        labelLarge = style(14f, 20f, FontWeight.Medium),
        labelMedium = style(12.5f, 16f, FontWeight.Medium),
        labelSmall = style(12f, 15f, FontWeight.Medium),
    )
}

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.AMOLED -> true
}

@Composable
fun PhoneDrawerTheme(settings: AppSettings = AppSettings(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isDarkTheme(settings.theme)
    val amoled = settings.theme == ThemeMode.AMOLED || (dark && settings.amoledWhenDark)
    val systemMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
    val motion = settings.animations && systemMotion

    var scheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    if (amoled) scheme = if (settings.dynamicColor) scheme.amoled().copy(primary = scheme.primary) else scheme.amoled()
    val accent = settings.accentColor
    if (accent != null && !settings.dynamicColor) scheme = scheme.withAccent(Color(accent))

    val extra = if (dark) ExtraColors(Color(0xFF4ADE80), Color(0xFFFBBF24), true) else ExtraColors(Color(0xFF16834B), Color(0xFFA65C00), false)
    val type = remember(settings.textScale) { typography(settings.textScale.factor) }

    CompositionLocalProvider(
        LocalExtraColors provides extra,
        LocalAppSettings provides settings,
        LocalMotion provides motion,
    ) {
        MaterialTheme(colorScheme = scheme.animated(motion), typography = type, shapes = shapes, content = content)
    }
}
