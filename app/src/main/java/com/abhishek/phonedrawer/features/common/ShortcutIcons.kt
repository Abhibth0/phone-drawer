package com.abhishek.phonedrawer.features.common

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.IconCompat
import com.abhishek.phonedrawer.core.designsystem.FolderPalette

/** Folder drawing for launcher shortcuts, which need a bitmap instead of a composable. */
object ShortcutIcons {
    fun folder(color: Int?): IconCompat {
        val palette = FolderPalette.from(color ?: FolderPalette.SKY_BLUE_ARGB)
        val size = 432
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val l = 112f
        val r = 320f
        val t = 128f
        val b = 302f
        val corner = 18f
        val back = Path().apply {
            addRoundRect(l, t, l + 88f, t + 60f, corner, corner, Path.Direction.CW)
            addRoundRect(l, t + 22f, r, b, corner, corner, Path.Direction.CW)
        }
        paint.shader = LinearGradient(0f, t, 0f, t + 70f, palette.highlight.toArgb(), palette.back.toArgb(), Shader.TileMode.CLAMP)
        canvas.drawPath(back, paint)
        paint.shader = LinearGradient(0f, t + 46f, 0f, b, palette.front.toArgb(), palette.edge.toArgb(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(l, t + 46f, r, b, corner, corner, paint)
        return IconCompat.createWithAdaptiveBitmap(bitmap)
    }
}
