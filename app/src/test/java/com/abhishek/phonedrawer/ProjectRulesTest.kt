package com.abhishek.phonedrawer

import androidx.compose.ui.graphics.Color
import com.abhishek.phonedrawer.core.designsystem.contrast
import com.abhishek.phonedrawer.core.designsystem.readableOn
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Promises that are easy to break by accident: both languages complete, colours readable, no network. */
class ProjectRulesTest {
    private val main = File("src/main")

    private fun strings(folder: String): Map<String, String> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(main, "res/$folder/strings.xml"))
        val result = HashMap<String, String>()
        for (tag in listOf("string", "plurals")) {
            val nodes = document.getElementsByTagName(tag)
            for (i in 0 until nodes.length) (nodes.item(i) as Element).let { if (it.getAttribute("translatable") != "false") result[it.getAttribute("name")] = it.textContent }
        }
        return result
    }

    @Test fun `Hindi has every text with the same placeholders`() {
        val english = strings("values")
        val hindi = strings("values-hi")
        assertThat(hindi.keys).isEqualTo(english.keys)
        val placeholder = Regex("%(?:\\d\\$)?[sd]")
        for ((key, text) in english) {
            assertWithMessage(key).that(placeholder.findAll(hindi.getValue(key)).map { it.value }.sorted().toList()).isEqualTo(placeholder.findAll(text).map { it.value }.sorted().toList())
        }
    }

    @Test fun `theme colours are readable`() {
        val source = File(main, "java/com/abhishek/phonedrawer/core/designsystem/Theme.kt").readText()
        fun scheme(name: String): Map<String, Color> {
            val body = source.substringAfter(name).substringBefore("\n)")
            return Regex("(\\w+) = Color\\(0x([0-9A-F]{8})\\)").findAll(body).associate { it.groupValues[1] to Color(it.groupValues[2].toLong(16)) }
        }
        val light = scheme("private val Light = ") + ("primary" to Color(0xFF1069DC))
        val dark = scheme("private val Dark = ")
        for (s in listOf(light, dark)) {
            val surfaces = listOfNotNull(s["background"], s["surfaceContainerHigh"])
            for (role in listOf("onSurface", "onSurfaceVariant", "primary", "error")) for (surface in surfaces) {
                assertWithMessage("$role on $surface").that(contrast(s.getValue(role), surface)).isAtLeast(4.4f)
            }
            assertThat(contrast(s.getValue("onPrimaryContainer"), s.getValue("primaryContainer"))).isAtLeast(4.5f)
        }
    }

    @Test fun `any accent colour becomes readable`() {
        for (accent in listOf(Color.Yellow, Color.White, Color.Black, Color.Cyan, Color(0xFF777777))) for (background in listOf(Color(0xFFF7F9FC), Color(0xFF101216), Color.Black)) {
            assertThat(contrast(readableOn(accent, background), background)).isAtLeast(4.4f)
        }
    }

    @Test fun `sources contain no network, tracking or file scheme code`() {
        val forbidden = listOf("HttpURLConnection", "OkHttp", "Firebase", "WebView(", "android.permission.INTERNET\" />", "\"file://")
        val files = main.walk().filter { it.extension == "kt" || it.name == "AndroidManifest.xml" }
        for (file in files) for (word in forbidden) assertWithMessage("$word in ${file.name}").that(file.readText()).doesNotContain(word)
        assertThat(File(main, "AndroidManifest.xml").readText()).contains("android.permission.INTERNET\" tools:node=\"remove\"")
    }
}
