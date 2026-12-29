package com.abhishek.phonedrawer

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.abhishek.phonedrawer.core.archive.ArchiveSafety
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.LocalStorageProvider
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.domain.automation.RuleAction
import com.abhishek.phonedrawer.domain.automation.RulePlanner
import com.abhishek.phonedrawer.domain.automation.RuleSpec
import com.abhishek.phonedrawer.domain.documents.DocBlock
import com.abhishek.phonedrawer.domain.documents.HtmlText
import com.abhishek.phonedrawer.domain.documents.LyricLine
import com.abhishek.phonedrawer.domain.documents.Lyrics
import com.abhishek.phonedrawer.domain.documents.Markdown
import com.abhishek.phonedrawer.domain.documents.OfficeText
import com.abhishek.phonedrawer.domain.documents.SyntaxHighlighter
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Android compiles regular expressions with ICU, which is stricter than the desktop JVM: an
 * unescaped '}' is an error. Everything built on patterns therefore has to run on a device too.
 */
@RunWith(AndroidJUnit4::class)
class ParsersOnDeviceTest {
    @Test fun syntaxHighlightingForEveryLanguage() {
        val code = "#!/bin/sh\n// c\n<a href=\"x\">\${HOME}</a> [k] {a:1;} `t` -- sql\n# h\n"
        for (extension in listOf("kt", "java", "py", "js", "ts", "html", "css", "php", "json", "xml", "sql", "c", "cpp", "md", "sh", "go", "yaml", "ini", "log")) {
            val tokens = SyntaxHighlighter.tokens(code, extension)
            tokens.zipWithNext().forEach { (a, b) -> assertThat(a.end).isAtMost(b.start) }
        }
    }

    @Test fun textFormats() {
        assertThat(Markdown.parse("# T\n\n![pic](a.png) **b** [l](http://x)\n\n- one\n---\n|a|\n|-|")).containsExactly(
            DocBlock.Heading("T", 1), DocBlock.Paragraph("pic b l (http://x)"), DocBlock.Paragraph("•  one"), DocBlock.Table(listOf(listOf("a"))),
        ).inOrder()
        assertThat(HtmlText.blocks("<script>x</script><p>A &amp; B</p>")).containsExactly(DocBlock.Paragraph("A & B"))
        assertThat(Lyrics.parse("[ti:x]\n[00:01.5]Hi")).containsExactly(LyricLine(1_500, "Hi"))
    }

    @Test fun fileRules() {
        assertThat(FileNames.nextAvailable("a (1).txt") { it == "a (1).txt" }).isEqualTo("a (2).txt")
        assertThat(ArchiveSafety.safePath("C:/x")).isNull()
        assertThat(ArchiveSafety.safePath("a/../b")).isNull()
        assertThat(LocalStorageProvider.isRestricted("/storage/emulated/0/Android/data")).isTrue()
        val rename = RuleSpec("/p", action = RuleAction.RENAME, renamePattern = "{date} {name}", namePattern = "IMG_*.jp?g")
        assertThat(RulePlanner.validate(rename)).isNull()
        val node = FileNode(StorageRef.Local("/p/IMG_(1).jpeg"), "IMG_(1).jpeg", false, 1, 1_700_000_000_000, parentPath = "/p")
        assertThat(RulePlanner.plan(rename, listOf(node), 1_800_000_000_000).single().newName).endsWith(" IMG_(1).jpeg")
    }

    /** Android's XML pull parser differs from desktop ones, so office files are read here. */
    @Test fun officeDocuments() {
        fun zip(name: String, vararg parts: Pair<String, String>): File {
            val file = File(DeviceSupport.context.cacheDir, name)
            ZipOutputStream(file.outputStream()).use { out -> parts.forEach { (path, text) -> out.putNextEntry(ZipEntry(path)); out.write(text.toByteArray()); out.closeEntry() } }
            return file
        }
        val docx = zip("t.docx", "word/document.xml" to """<w:document xmlns:w="w"><w:body><w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Title</w:t></w:r></w:p><w:p><w:r><w:t>Hello </w:t></w:r><w:r><w:t>world</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>a</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>b</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>""")
        assertThat(OfficeText.read(docx)).containsExactly(DocBlock.Heading("Title", 1), DocBlock.Paragraph("Hello world"), DocBlock.Table(listOf(listOf("a", "b")))).inOrder()
        val xlsx = zip(
            "t.xlsx", "xl/workbook.xml" to """<workbook><sheets><sheet name="Budget"/></sheets></workbook>""", "xl/sharedStrings.xml" to "<sst><si><t>Rent</t></si></sst>",
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row><c r="A1" t="s"><v>0</v></c><c r="C1"><v>12.5</v></c></row></sheetData></worksheet>""",
        )
        assertThat(OfficeText.read(xlsx)).containsExactly(DocBlock.Section("Budget"), DocBlock.Table(listOf(listOf("Rent", "", "12.5")))).inOrder()
        val pptx = zip("t.pptx", "ppt/slides/slide1.xml" to """<p:sld xmlns:p="p" xmlns:a="a"><a:p><a:r><a:t>Slide text</a:t></a:r></a:p></p:sld>""")
        assertThat(OfficeText.read(pptx)).containsExactly(DocBlock.Section("1"), DocBlock.Paragraph("Slide text")).inOrder()
        val odt = zip("t.odt", "content.xml" to """<office:document-content xmlns:office="o" xmlns:text="t"><text:h>Head</text:h><text:p>Body <text:span>text</text:span></text:p></office:document-content>""")
        assertThat(OfficeText.read(odt)).containsExactly(DocBlock.Heading("Head", 2), DocBlock.Paragraph("Body text")).inOrder()
        val epub = zip(
            "t.epub", "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="O/c.opf"/></rootfiles></container>""",
            "O/c.opf" to """<package><manifest><item id="i" href="a%20b.xhtml"/></manifest><spine><itemref idref="i"/></spine></package>""", "O/a b.xhtml" to "<html><body><h1>Chapter</h1><p>Once</p></body></html>",
        )
        assertThat(OfficeText.read(epub)).containsExactly(DocBlock.Heading("Chapter", 1), DocBlock.Paragraph("Once")).inOrder()
        listOf(docx, xlsx, pptx, odt, epub).forEach { it.delete() }
    }
}
