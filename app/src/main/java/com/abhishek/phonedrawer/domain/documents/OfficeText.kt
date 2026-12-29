package com.abhishek.phonedrawer.domain.documents

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/** Structure recovered from a document. Formatting, images and formulas are intentionally not claimed. */
sealed interface DocBlock {
    data class Heading(val text: String, val level: Int) : DocBlock
    data class Paragraph(val text: String) : DocBlock
    data class Table(val rows: List<List<String>>) : DocBlock
    data class Section(val title: String) : DocBlock
    data class Code(val text: String) : DocBlock
}

/** Text-level reader for ZIP-based office formats. Macros, scripts and external links are never evaluated. */
object OfficeText {
    val supported = setOf("docx", "xlsx", "pptx", "odt", "ods", "odp", "epub")
    private const val MAX_BLOCKS = 20_000
    private const val MAX_PART_BYTES = 64L * 1024 * 1024

    fun read(file: File): List<DocBlock> = ZipFile(file).use { zip ->
        when (file.extension.lowercase()) {
            "docx" -> zip.part("word/document.xml") { word(it) }
            "xlsx" -> sheets(zip)
            "pptx" -> slides(zip)
            "odt", "ods", "odp" -> zip.part("content.xml") { openDocument(it) }
            "epub" -> epub(zip)
            else -> emptyList()
        }
    }

    private fun <T> ZipFile.part(name: String, block: (XmlPullParser) -> T): T {
        val entry = getEntry(name) ?: throw java.io.IOException("Missing part")
        if (entry.size > MAX_PART_BYTES) throw java.io.IOException("Part too large")
        return getInputStream(entry).use { block(parser(it)) }
    }

    /** Namespace-unaware pull parser; it does not resolve external entities. */
    private fun parser(input: InputStream): XmlPullParser =
        XmlPullParserFactory.newInstance().newPullParser().apply { setInput(input, null) }

    private fun XmlPullParser.attribute(name: String): String? =
        (0 until attributeCount).firstOrNull { getAttributeName(it) == name }?.let(::getAttributeValue)

    private fun word(xml: XmlPullParser): List<DocBlock> {
        val blocks = ArrayList<DocBlock>()
        val text = StringBuilder()
        var level = 0
        var list = false
        var rows: ArrayList<List<String>>? = null
        var cells = ArrayList<String>()
        val cell = StringBuilder()
        var tableDepth = 0
        while (xml.next() != XmlPullParser.END_DOCUMENT && blocks.size < MAX_BLOCKS) {
            when (xml.eventType) {
                XmlPullParser.START_TAG -> when (xml.name) {
                    "w:tbl" -> if (tableDepth++ == 0) rows = ArrayList()
                    "w:tr" -> if (tableDepth == 1) cells = ArrayList()
                    "w:tc" -> if (tableDepth == 1) cell.clear()
                    "w:p" -> {
                        text.clear()
                        level = 0
                        list = false
                    }
                    "w:pStyle" -> {
                        val style = xml.attribute("w:val").orEmpty()
                        level = when {
                            style.equals("Title", true) -> 1
                            style.startsWith("Heading", true) -> style.filter(Char::isDigit).toIntOrNull() ?: 2
                            else -> 0
                        }
                    }
                    "w:numPr" -> list = true
                    "w:t" -> text.append(xml.nextText())
                    "w:tab" -> text.append('\t')
                    "w:br" -> text.append('\n')
                }
                XmlPullParser.END_TAG -> when (xml.name) {
                    "w:p" -> {
                        val value = text.toString().trimEnd()
                        when {
                            tableDepth > 0 -> cell.append(if (cell.isEmpty()) value else "\n$value")
                            value.isBlank() -> Unit
                            level > 0 -> blocks += DocBlock.Heading(value, level.coerceIn(1, 6))
                            else -> blocks += DocBlock.Paragraph(if (list) "•  $value" else value)
                        }
                    }
                    "w:tc" -> if (tableDepth == 1) cells += cell.toString()
                    "w:tr" -> if (tableDepth == 1) rows?.add(cells)
                    "w:tbl" -> if (--tableDepth == 0) {
                        rows?.takeIf { it.isNotEmpty() }?.let { blocks += DocBlock.Table(it) }
                        rows = null
                    }
                }
            }
        }
        return blocks
    }

    private fun sheets(zip: ZipFile): List<DocBlock> {
        val shared = ArrayList<String>()
        if (zip.getEntry("xl/sharedStrings.xml") != null) {
            zip.part("xl/sharedStrings.xml") { xml ->
                val text = StringBuilder()
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType == XmlPullParser.START_TAG && xml.name == "si") text.clear()
                    if (xml.eventType == XmlPullParser.START_TAG && xml.name == "t") text.append(xml.nextText())
                    if (xml.eventType == XmlPullParser.END_TAG && xml.name == "si") shared += text.toString()
                }
            }
        }
        val names = zip.part("xl/workbook.xml") { xml ->
            buildList {
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType == XmlPullParser.START_TAG && xml.name == "sheet") add(xml.attribute("name").orEmpty())
                }
            }
        }
        val parts = zip.entries().asSequence().map { it.name }
            .filter { it.matches(Regex("xl/worksheets/sheet\\d+\\.xml")) }
            .sortedBy { it.filter(Char::isDigit).toInt() }.toList()
        return buildList {
            parts.forEachIndexed { i, part ->
                add(DocBlock.Section(names.getOrNull(i)?.ifBlank { null } ?: "${i + 1}"))
                val rows = zip.part(part) { sheet(it, shared) }
                if (rows.isNotEmpty()) add(DocBlock.Table(rows))
            }
        }
    }

    private fun sheet(xml: XmlPullParser, shared: List<String>): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        var type = ""
        var column = 0
        while (xml.next() != XmlPullParser.END_DOCUMENT && rows.size < 5_000) {
            when (xml.eventType) {
                XmlPullParser.START_TAG -> when (xml.name) {
                    "row" -> row = ArrayList()
                    "c" -> {
                        type = xml.attribute("t").orEmpty()
                        column = xml.attribute("r")?.takeWhile(Char::isLetter)
                            ?.fold(0) { acc, c -> acc * 26 + (c.uppercaseChar() - 'A' + 1) }?.minus(1) ?: row.size
                    }
                    "v", "t" -> {
                        val raw = xml.nextText()
                        val value = if (type == "s") raw.toIntOrNull()?.let(shared::getOrNull).orEmpty() else raw
                        while (row.size < column.coerceAtMost(200)) row += ""
                        if (row.size <= 200) row += value
                    }
                }
                XmlPullParser.END_TAG -> if (xml.name == "row" && row.isNotEmpty()) rows += row
            }
        }
        return rows
    }

    private fun slides(zip: ZipFile): List<DocBlock> {
        val parts = zip.entries().asSequence().map { it.name }
            .filter { it.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
            .sortedBy { it.filter(Char::isDigit).toInt() }.toList()
        return buildList {
            parts.forEachIndexed { i, part ->
                add(DocBlock.Section("${i + 1}"))
                zip.part(part) { xml ->
                    val text = StringBuilder()
                    while (xml.next() != XmlPullParser.END_DOCUMENT) {
                        if (xml.eventType == XmlPullParser.START_TAG && xml.name == "a:t") text.append(xml.nextText())
                        if (xml.eventType == XmlPullParser.END_TAG && xml.name == "a:p") {
                            if (text.isNotBlank()) add(DocBlock.Paragraph(text.toString()))
                            text.clear()
                        }
                    }
                }
            }
        }
    }

    private fun openDocument(xml: XmlPullParser): List<DocBlock> {
        val blocks = ArrayList<DocBlock>()
        val text = StringBuilder()
        var rows: ArrayList<List<String>>? = null
        var cells = ArrayList<String>()
        var repeat = 1
        while (xml.next() != XmlPullParser.END_DOCUMENT && blocks.size < MAX_BLOCKS) {
            when (xml.eventType) {
                XmlPullParser.START_TAG -> when (xml.name) {
                    "text:p", "text:h" -> if (rows == null) text.clear()
                    "table:table" -> {
                        xml.attribute("table:name")?.let { blocks += DocBlock.Section(it) }
                        rows = ArrayList()
                    }
                    "table:table-row" -> cells = ArrayList()
                    "table:table-cell" -> {
                        text.clear()
                        repeat = xml.attribute("table:number-columns-repeated")?.toIntOrNull() ?: 1
                    }
                    "draw:page" -> blocks += DocBlock.Section(xml.attribute("draw:name").orEmpty())
                    "text:tab" -> text.append('\t')
                    "text:s" -> text.append(' ')
                    "text:line-break" -> text.append('\n')
                }
                XmlPullParser.TEXT -> text.append(xml.text)
                XmlPullParser.END_TAG -> when (xml.name) {
                    "text:h" -> if (rows == null && text.isNotBlank()) blocks += DocBlock.Heading(text.toString().trim(), 2)
                    "text:p" -> if (rows == null && text.isNotBlank()) blocks += DocBlock.Paragraph(text.toString().trim())
                    "table:table-cell" -> repeat(repeat.coerceAtMost(if (text.isBlank()) 1 else 50)) { cells += text.toString().trim() }
                    "table:table-row" -> if (cells.any { it.isNotEmpty() } && (rows?.size ?: 0) < 5_000) rows?.add(cells)
                    "table:table" -> {
                        rows?.takeIf { it.isNotEmpty() }?.let { blocks += DocBlock.Table(it) }
                        rows = null
                    }
                }
            }
        }
        return blocks
    }

    private fun epub(zip: ZipFile): List<DocBlock> {
        val opf = zip.part("META-INF/container.xml") { xml ->
            var path = ""
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG && xml.name == "rootfile") path = xml.attribute("full-path").orEmpty()
            }
            path
        }
        val base = opf.substringBeforeLast('/', "")
        val manifest = HashMap<String, String>()
        val spine = ArrayList<String>()
        zip.part(opf) { xml ->
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != XmlPullParser.START_TAG) continue
                when (xml.name.substringAfter(':')) {
                    "item" -> manifest[xml.attribute("id").orEmpty()] = xml.attribute("href").orEmpty()
                    "itemref" -> spine += xml.attribute("idref").orEmpty()
                }
            }
        }
        return buildList {
            for (id in spine) {
                val href = java.net.URLDecoder.decode(manifest[id] ?: continue, "UTF-8")
                val entry = zip.getEntry(if (base.isEmpty()) href else "$base/$href") ?: continue
                if (entry.size > MAX_PART_BYTES) continue
                addAll(HtmlText.blocks(zip.getInputStream(entry).use { it.readBytes().decodeToString() }))
                if (size > MAX_BLOCKS) break
            }
        }
    }
}

/** Reduces HTML to headings and paragraphs. Scripts and styles are dropped, never executed. */
object HtmlText {
    private val ignored = Regex("<(script|style|head)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val block = Regex("<(h[1-6]|p|li|blockquote|div|tr|br|section)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val tag = Regex("<[^>]+>")
    private val space = Regex("\\s+")
    private val entity = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);")
    private val named = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "mdash" to "—",
        "ndash" to "–", "hellip" to "…", "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“", "copy" to "©",
    )

    fun blocks(html: String): List<DocBlock> {
        val clean = html.replace(ignored, "")
        val starts = block.findAll(clean).toList()
        return buildList {
            fun emit(kind: String, raw: String) {
                val text = decode(raw.replace(tag, "")).replace(space, " ").trim()
                if (text.isEmpty()) return
                when {
                    kind.length == 2 && kind[0] == 'h' && kind[1].isDigit() -> add(DocBlock.Heading(text, kind[1].digitToInt()))
                    kind == "li" -> add(DocBlock.Paragraph("•  $text"))
                    else -> add(DocBlock.Paragraph(text))
                }
            }
            if (starts.isEmpty()) emit("p", clean)
            starts.forEachIndexed { i, match ->
                val end = starts.getOrNull(i + 1)?.range?.first ?: clean.length
                emit(match.groupValues[1].lowercase(), clean.substring(match.range.last + 1, end))
            }
        }
    }

    fun decode(text: String) = text.replace(entity) { m ->
        val code = m.groupValues[1]
        when {
            code.startsWith("#x", true) -> code.drop(2).toIntOrNull(16)?.let(::codePoint)
            code.startsWith("#") -> code.drop(1).toIntOrNull()?.let(::codePoint)
            else -> named[code]
        } ?: m.value
    }

    private fun codePoint(value: Int) = if (Character.isValidCodePoint(value)) String(Character.toChars(value)) else null
}
