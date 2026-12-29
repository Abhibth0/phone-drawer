package com.abhishek.phonedrawer.domain.documents

import java.io.DataInputStream
import java.io.File
import java.io.InputStream

data class LyricLine(val timeMs: Long?, val text: String)

/** Lyrics from an .lrc file next to the song or from an ID3 USLT tag. Nothing is looked up online. */
object Lyrics {
    private val stamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]""")

    fun find(song: File): List<LyricLine> {
        val sidecar = File(song.parentFile, song.nameWithoutExtension + ".lrc")
        if (sidecar.canRead()) return parse(sidecar.readText())
        if (!song.name.endsWith(".mp3", ignoreCase = true)) return emptyList()
        return runCatching { song.inputStream().buffered().use(::readId3) }.getOrNull()?.let(::parse).orEmpty()
    }

    fun parse(text: String): List<LyricLine> {
        val timed = ArrayList<LyricLine>()
        val plain = ArrayList<LyricLine>()
        for (line in text.lines()) {
            val stamps = stamp.findAll(line).toList()
            val words = line.replace(stamp, "").trim()
            if (stamps.isEmpty()) {
                // Header tags such as [ar:...] are metadata, not lyrics.
                if (!Regex("""^\[[a-z]+:.*\]$""", RegexOption.IGNORE_CASE).matches(words)) plain += LyricLine(null, words)
            } else {
                for (s in stamps) {
                    val (m, sec, fraction) = s.destructured
                    val millis = if (fraction.isEmpty()) 0 else fraction.padEnd(3, '0').toLong()
                    timed += LyricLine(m.toLong() * 60_000 + sec.toLong() * 1000 + millis, words)
                }
            }
        }
        return if (timed.isNotEmpty()) timed.sortedBy { it.timeMs } else plain.dropWhile { it.text.isEmpty() }.dropLastWhile { it.text.isEmpty() }
    }

    /** Minimal ID3v2.3/2.4 reader that looks only for the unsynchronised lyrics frame. */
    internal fun readId3(stream: InputStream): String? {
        val input = DataInputStream(stream)
        val header = ByteArray(10).also { input.readFully(it) }
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return null
        val version = header[3].toInt()
        if (version < 3) return null
        var remaining = syncSafe(header, 6)
        while (remaining > 10) {
            val frame = ByteArray(10).also { input.readFully(it) }
            val id = String(frame, 0, 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') return null
            val size = if (version == 4) syncSafe(frame, 4) else ((frame[4].toInt() and 0xff) shl 24) or ((frame[5].toInt() and 0xff) shl 16) or ((frame[6].toInt() and 0xff) shl 8) or (frame[7].toInt() and 0xff)
            remaining -= 10 + size
            if (size <= 0 || remaining < 0) return null
            if (id == "USLT" && size < 1_000_000) {
                val body = ByteArray(size).also { input.readFully(it) }
                return lyricsOf(body)
            }
            var skip = size.toLong()
            while (skip > 0) skip -= input.skip(skip).also { if (it <= 0) return null }
        }
        return null
    }

    private fun syncSafe(b: ByteArray, at: Int) = (0..3).fold(0) { acc, i -> (acc shl 7) or (b[at + i].toInt() and 0x7f) }

    private fun lyricsOf(body: ByteArray): String? {
        val wide = body[0].toInt() == 1 || body[0].toInt() == 2
        val charset = when (body[0].toInt()) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        // encoding (1), language (3), description up to its terminator, then the text
        var i = 4
        if (wide) {
            while (i + 1 < body.size && (body[i].toInt() != 0 || body[i + 1].toInt() != 0)) i += 2
            i += 2
        } else {
            while (i < body.size && body[i].toInt() != 0) i++
            i++
        }
        return if (i >= body.size) null else String(body, i, body.size - i, charset).trimEnd('\u0000')
    }
}
