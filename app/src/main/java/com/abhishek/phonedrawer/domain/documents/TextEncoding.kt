package com.abhishek.phonedrawer.domain.documents

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

enum class TextEncoding(val label: String, val charset: Charset, val bom: ByteArray = ByteArray(0)) {
    UTF_8("UTF-8", Charsets.UTF_8),
    UTF_8_BOM("UTF-8 (BOM)", Charsets.UTF_8, byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())),
    UTF_16_LE("UTF-16 LE", Charsets.UTF_16LE, byteArrayOf(0xFF.toByte(), 0xFE.toByte())),
    UTF_16_BE("UTF-16 BE", Charsets.UTF_16BE, byteArrayOf(0xFE.toByte(), 0xFF.toByte())),
    WINDOWS_1252("Windows-1252", Charset.forName("windows-1252")),
    ISO_8859_1("ISO-8859-1", Charsets.ISO_8859_1),
    ;

    fun decode(bytes: ByteArray): String {
        val skip = if (bom.isNotEmpty() && bytes.startsWith(bom)) bom.size else 0
        return String(bytes, skip, bytes.size - skip, charset)
    }

    fun encode(text: String): ByteArray = bom + text.toByteArray(charset)

    /** False when saving in this encoding would turn characters into question marks. */
    fun canEncode(text: String) = charset.newEncoder().canEncode(text)

    companion object {
        fun detect(bytes: ByteArray): TextEncoding {
            listOf(UTF_8_BOM, UTF_16_LE, UTF_16_BE).firstOrNull { bytes.startsWith(it.bom) }?.let { return it }
            return try {
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes))
                UTF_8
            } catch (_: CharacterCodingException) {
                WINDOWS_1252
            }
        }

        private fun ByteArray.startsWith(prefix: ByteArray) = size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
    }
}
