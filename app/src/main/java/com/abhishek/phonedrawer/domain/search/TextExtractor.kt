package com.abhishek.phonedrawer.domain.search

import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.domain.documents.DocBlock
import com.abhishek.phonedrawer.domain.documents.OfficeText
import java.io.File

/** Plain text of a file for the optional content index. */
object TextExtractor {
    const val MAX_BYTES = 5L * 1024 * 1024
    private const val MAX_CHARS = 400_000

    fun extract(file: File): String? {
        if (file.length() > MAX_BYTES) return null
        val type = FileType.of(file.name)
        if (file.extension.lowercase() in OfficeText.supported) {
            return OfficeText.read(file).joinToString("\n") {
                when (it) {
                    is DocBlock.Heading -> it.text
                    is DocBlock.Paragraph -> it.text
                    is DocBlock.Section -> it.title
                    is DocBlock.Code -> it.text
                    is DocBlock.Table -> it.rows.joinToString("\n") { row -> row.joinToString(" ") }
                }
            }.take(MAX_CHARS)
        }
        if (!type.isTextual && file.extension.lowercase() !in setOf("csv", "tsv")) return null
        val bytes = file.readBytes()
        if (bytes.take(1024).any { it == 0.toByte() }) return null
        return bytes.decodeToString().take(MAX_CHARS)
    }
}
