package com.abhishek.phonedrawer.core.designsystem

import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily
import java.io.File

/**
 * Fixed-width font for code and hex views. Some manufacturers replace every named system family,
 * "monospace" included, with the user's chosen font; loading the file itself avoids that.
 */
object MonoFont {
    val typeface: Typeface by lazy {
        listOf("/system/fonts/DroidSansMono.ttf", "/system/fonts/RobotoMono-Regular.ttf").firstOrNull { File(it).canRead() }
            ?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() } ?: Typeface.MONOSPACE
    }
    val family: FontFamily by lazy { FontFamily(typeface) }
}
