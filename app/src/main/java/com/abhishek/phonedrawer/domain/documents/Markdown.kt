package com.abhishek.phonedrawer.domain.documents

/** Block-level Markdown, enough for reading notes and READMEs. Raw HTML is shown as plain text. */
object Markdown {
    fun parse(text: String): List<DocBlock> {
        val blocks = ArrayList<DocBlock>()
        val paragraph = StringBuilder()
        var fence: StringBuilder? = null
        val table = ArrayList<List<String>>()
        fun flush() {
            if (paragraph.isNotBlank()) blocks += DocBlock.Paragraph(inline(paragraph.toString().trim()))
            paragraph.clear()
            if (table.isNotEmpty()) blocks += DocBlock.Table(table.toList())
            table.clear()
        }
        for (line in text.lines()) {
            val open = fence
            if (line.trimStart().startsWith("```")) {
                if (open == null) {
                    flush()
                    fence = StringBuilder()
                } else {
                    blocks += DocBlock.Code(open.toString().trimEnd('\n'))
                    fence = null
                }
                continue
            }
            if (open != null) {
                open.append(line).append('\n')
                continue
            }
            val trimmed = line.trim()
            val heading = Regex("^(#{1,6})\\s+(.*?)#*$").matchEntire(trimmed)
            val item = Regex("^(?:[-*+]|(\\d+)[.)])\\s+(.*)$").matchEntire(trimmed)
            when {
                trimmed.isEmpty() -> flush()
                heading != null -> {
                    flush()
                    blocks += DocBlock.Heading(inline(heading.groupValues[2].trim()), heading.groupValues[1].length)
                }
                trimmed.matches(Regex("^([-*_])(\\s*\\1){2,}$")) -> flush()
                trimmed.startsWith("|") -> {
                    val cells = trimmed.trim('|').split('|').map { inline(it.trim()) }
                    if (!cells.all { it.matches(Regex(":?-+:?")) }) table += cells
                }
                item != null -> {
                    flush()
                    val indent = line.takeWhile { it == ' ' || it == '\t' }.length / 2
                    val mark = item.groupValues[1].ifEmpty { null }?.let { "$it." } ?: "•"
                    blocks += DocBlock.Paragraph("   ".repeat(indent) + "$mark  " + inline(item.groupValues[2]))
                }
                trimmed.startsWith(">") -> {
                    flush()
                    blocks += DocBlock.Paragraph("│ " + inline(trimmed.trimStart('>', ' ')))
                }
                else -> paragraph.append(trimmed).append(if (line.endsWith("  ")) '\n' else ' ')
            }
        }
        flush()
        fence?.let { blocks += DocBlock.Code(it.toString()) }
        return blocks
    }

    /** Drops emphasis marks and shows link targets, so nothing is hidden behind a label. */
    private fun inline(text: String) = text
        .replace(Regex("!\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
        .replace(Regex("\\[([^\\]]+)\\]\\(([^)\\s]+)[^)]*\\)"), "$1 ($2)")
        .replace(Regex("(\\*\\*|__)(.+?)\\1"), "$2")
        .replace(Regex("(?<![\\w*])\\*(?!\\s)(.+?)\\*(?!\\w)"), "$1")
        .replace(Regex("`([^`]+)`"), "$1")
}

/** RFC 4180 reader that also accepts semicolon and tab separated files. */
object Csv {
    fun detectSeparator(sample: String): Char {
        val line = sample.lineSequence().firstOrNull().orEmpty()
        return listOf(',', ';', '\t', '|').maxBy { c -> line.count { it == c } }
    }

    fun parse(text: String, separator: Char = detectSeparator(text), maxRows: Int = Int.MAX_VALUE): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length && rows.size < maxRows) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    cell.append('"')
                    i++
                }
                c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
                quoted -> cell.append(c)
                c == separator -> {
                    row += cell.toString()
                    cell.clear()
                }
                c == '\n' -> {
                    row += cell.toString().trimEnd('\r')
                    cell.clear()
                    rows += row
                    row = ArrayList()
                }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) {
            row += cell.toString()
            rows += row
        }
        return rows
    }
}

object JsonFormatter {
    /** Re-indents without interpreting values, so numbers keep their exact spelling. Null when invalid. */
    fun format(text: String, indent: String = "  "): String? {
        runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text) }.getOrNull() ?: return null
        val out = StringBuilder(text.length * 2)
        var depth = 0
        var inString = false
        var i = 0
        fun newline() {
            out.append('\n')
            repeat(depth) { out.append(indent) }
        }
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                out.append(c)
                if (c == '\\') out.append(text[++i]) else if (c == '"') inString = false
            } else when (c) {
                '"' -> {
                    inString = true
                    out.append(c)
                }
                '{', '[' -> {
                    val close = if (c == '{') '}' else ']'
                    val next = (i + 1 until text.length).firstOrNull { !text[it].isWhitespace() }
                    if (next != null && text[next] == close) {
                        out.append(c).append(close)
                        i = next
                    } else {
                        depth++
                        out.append(c)
                        newline()
                    }
                }
                '}', ']' -> {
                    depth--
                    newline()
                    out.append(c)
                }
                ',' -> {
                    out.append(c)
                    newline()
                }
                ':' -> out.append(": ")
                else -> if (!c.isWhitespace()) out.append(c)
            }
            i++
        }
        return out.toString()
    }
}
