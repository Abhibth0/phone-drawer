package com.abhishek.phonedrawer.core.designsystem

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.view.WindowCompat

/** Light status and navigation icons for screens that are black in every theme. */
@Composable
fun LightSystemBarIcons() {
    val window = LocalActivity.current?.window ?: return
    val lightTheme = !PdTheme.extra.isDark
    DisposableEffect(window, lightTheme) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        onDispose {
            bars.isAppearanceLightStatusBars = lightTheme
            bars.isAppearanceLightNavigationBars = lightTheme
        }
    }
}
