package com.abhishek.phonedrawer

import com.abhishek.phonedrawer.core.archive.ArchiveEntryInfo
import com.abhishek.phonedrawer.core.archive.ArchiveFormat
import com.abhishek.phonedrawer.core.archive.ArchiveListing
import com.abhishek.phonedrawer.core.datastore.AppSettings
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.datastore.ThemeMode
import com.abhishek.phonedrawer.data.files.BackupRepository
import com.abhishek.phonedrawer.data.files.BackupRepository.Companion.merge
import com.abhishek.phonedrawer.domain.documents.Csv
import com.abhishek.phonedrawer.domain.documents.DocBlock
import com.abhishek.phonedrawer.domain.documents.HtmlText
import com.abhishek.phonedrawer.domain.documents.JsonFormatter
import com.abhishek.phonedrawer.domain.documents.LyricLine
import com.abhishek.phonedrawer.domain.documents.Lyrics
import com.abhishek.phonedrawer.domain.documents.Markdown
import com.abhishek.phonedrawer.domain.documents.SyntaxHighlighter
import com.abhishek.phonedrawer.domain.documents.TextEncoding
import com.abhishek.phonedrawer.domain.documents.TokenKind
import com.abhishek.phonedrawer.features.archives.ArchiveTree
import com.abhishek.phonedrawer.features.texteditor.LargeText
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class DocumentTest {
    @Test fun csv() {
        assertThat(Csv.parse("a,b\n\"x, \"\"y\"\"\",\"two\nlines\"\r\n1,2")).containsExactly(listOf("a", "b"), listOf("x, \"y\"", "two\nlines"), listOf("1", "2")).inOrder()
        assertThat(Csv.parse("a;b;c\n1;2;3").first()).hasSize(3)
        assertThat(Csv.parse("")).isEmpty()
    }

    @Test fun json() {
        assertThat(JsonFormatter.format("""{"a":[1,2.50,{}],"b":"x:{\"y\"}","c":[]}""")).isEqualTo("{\n  \"a\": [\n    1,\n    2.50,\n    {}\n  ],\n  \"b\": \"x:{\\\"y\\\"}\",\n  \"c\": []\n}")
        assertThat(JsonFormatter.format("{broken")).isNull()
    }

    @Test fun markdown() {
        val blocks = Markdown.parse("# Title\n\nSome **bold** [link](http://x.y).\n\n- one\n- two\n\n```\ncode *x*\n```\n| a | b |\n|---|---|\n| 1 | 2 |")
        assertThat(blocks).containsExactly(
            DocBlock.Heading("Title", 1), DocBlock.Paragraph("Some bold link (http://x.y)."), DocBlock.Paragraph("•  one"), DocBlock.Paragraph("•  two"),
            DocBlock.Code("code *x*"), DocBlock.Table(listOf(listOf("a", "b"), listOf("1", "2"))),
        ).inOrder()
    }

    @Test fun `html drops scripts`() {
        val blocks = HtmlText.blocks("<html><head><title>t</title></head><body><script>alert(1)</script><h1>Hi &amp; bye</h1><p>One<br>Two &#8364;</p></body></html>")
        assertThat(blocks).containsExactly(DocBlock.Heading("Hi & bye", 1), DocBlock.Paragraph("One"), DocBlock.Paragraph("Two €")).inOrder()
    }

    @Test fun `encodings round trip`() {
        val text = "Zoë – हिंदी €"
        for (encoding in listOf(TextEncoding.UTF_8, TextEncoding.UTF_8_BOM, TextEncoding.UTF_16_LE, TextEncoding.UTF_16_BE)) {
            val bytes = encoding.encode(text)
            assertThat(TextEncoding.detect(bytes)).isEqualTo(encoding)
            assertThat(encoding.decode(bytes)).isEqualTo(text)
        }
        assertThat(TextEncoding.detect("café".toByteArray(Charsets.ISO_8859_1))).isEqualTo(TextEncoding.WINDOWS_1252)
        assertThat(TextEncoding.WINDOWS_1252.canEncode(text)).isFalse()
    }

    @Test fun `syntax tokens never overlap`() {
        val code = "// note\nval url = \"http://x // y\" /* open\nfun f(a: Int) = 0xFF"
        val tokens = SyntaxHighlighter.tokens(code, "kt")
        tokens.zipWithNext().forEach { (a, b) -> assertThat(a.end).isAtMost(b.start) }
        fun kindOf(text: String) = tokens.firstOrNull { code.substring(it.start, it.end) == text }?.kind
        assertThat(kindOf("// note")).isEqualTo(TokenKind.COMMENT)
        assertThat(kindOf("\"http://x // y\"")).isEqualTo(TokenKind.STRING)
        assertThat(kindOf("val")).isEqualTo(TokenKind.KEYWORD)
        // An unfinished comment swallows the rest instead of failing.
        assertThat(tokens.last().end).isEqualTo(code.length)
        val large = "val x = \"a\" // c\n".repeat(20_000)
        val started = System.nanoTime()
        SyntaxHighlighter.tokens(large, "kt")
        assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(3_000)
        for (extension in listOf("java", "py", "js", "ts", "html", "css", "php", "json", "xml", "sql", "c", "cpp", "md", "sh", "yaml", "log")) {
            assertThat(SyntaxHighlighter.supports(extension)).isTrue()
            SyntaxHighlighter.tokens(code, extension)
        }
    }

    @Test fun lyrics() {
        assertThat(Lyrics.parse("[ar:Someone]\n[00:12.50][01:02]Line\n[00:05]First")).containsExactly(LyricLine(5_000, "First"), LyricLine(12_500, "Line"), LyricLine(62_000, "Line")).inOrder()
        assertThat(Lyrics.parse("plain\ntext")).containsExactly(LyricLine(null, "plain"), LyricLine(null, "text")).inOrder()
        val body = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "Hello".toByteArray()
        val frame = "USLT".toByteArray() + byteArrayOf(0, 0, 0, body.size.toByte(), 0, 0) + body
        val tag = "ID3".toByteArray() + byteArrayOf(3, 0, 0, 0, 0, 0, frame.size.toByte()) + frame
        assertThat(Lyrics.readId3(tag.inputStream())).isEqualTo("Hello")
        assertThat(Lyrics.readId3("no tag at all".byteInputStream())).isNull()
    }

    @Test fun `large text is paged without losing lines`() {
        val file = File.createTempFile("large", ".log")
        try {
            val lines = List(20_000) { "line $it ${"x".repeat(it % 50)}" }
            file.writeText(lines.joinToString("\n"))
            val text = LargeText(file, TextEncoding.UTF_8).apply { index() }
            assertThat(text.pages).isGreaterThan(50)
            assertThat((0 until text.pages).flatMap { text.page(it).split("\n") }).isEqualTo(lines)
        } finally {
            file.delete()
        }
    }

    @Test fun `archive folders are derived from paths`() {
        fun entry(path: String, dir: Boolean = false) = ArchiveEntryInfo(path, dir, if (dir) 0 else 10, 5, 0, false)
        val listing = ArchiveListing(ArchiveFormat.ZIP, listOf(entry("a/b/one"), entry("a/two"), entry("three"), entry("empty", true)), false, 0, 100)
        assertThat(ArchiveTree.children(listing, "").map { it.name to it.isDirectory }).containsExactly("a" to true, "empty" to true, "three" to false).inOrder()
        assertThat(ArchiveTree.children(listing, "a").map { it.path }).containsExactly("a/b", "a/two").inOrder()
        assertThat(ArchiveTree.children(listing, "").first().size).isEqualTo(20)
    }

    @Test fun `settings survive unknown and damaged data`() {
        val json = SettingsRepository.json
        val settings = AppSettings(theme = ThemeMode.AMOLED, quickAccess = listOf(QuickCategory.PDF), folderColor = 0x123456)
        assertThat(SettingsRepository.decode(json.encodeToString(settings))).isEqualTo(settings)
        assertThat(SettingsRepository.decode("""{"theme":"DARK","removedSetting":1}""").theme).isEqualTo(ThemeMode.DARK)
        assertThat(SettingsRepository.decode("""{"theme":"NEON"}""").theme).isEqualTo(ThemeMode.SYSTEM)
        assertThat(SettingsRepository.decode("garbage")).isEqualTo(AppSettings())
        assertThat(AppSettings().quickAccess).hasSize(12)
    }

    @Test fun `imported settings cannot weaken the locks`() {
        val current = AppSettings(onboardingDone = true, appLock = true, vaultTimeout = 1)
        val merged = current.merge(AppSettings(appLock = false, vaultTimeout = 60, vaultLockOnLeave = false, gridColumns = 5))
        assertThat(merged.appLock).isTrue()
        assertThat(merged.vaultTimeout).isEqualTo(1)
        assertThat(merged.vaultLockOnLeave).isTrue()
        assertThat(merged.gridColumns).isEqualTo(5)
        assertThat(BackupRepository.decode("""{"foo":1}""")).isNull()
        assertThat(BackupRepository.decode("""{"app":"PhoneDrawer","version":1}""")).isNotNull()
    }
}
