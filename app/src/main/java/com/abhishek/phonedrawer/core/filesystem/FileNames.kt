package com.abhishek.phonedrawer.core.filesystem

/** Pure name handling: extensions, validation and the "Keep both" numbering. */
object FileNames {
    private const val MAX_BYTES = 255
    private val illegal = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
    private val compound = listOf("tar.gz", "tar.bz2", "tar.xz")
    private val numbered = Regex("""^(.*) \((\d{1,6})\)$""")

    /** Lower-case extension without the dot. A leading dot alone (".nomedia") is not an extension. */
    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.lastIndex) "" else name.substring(dot + 1).lowercase()
    }

    /** Splits into base name and extension including the dot, keeping "tar.gz" together. */
    fun split(name: String): Pair<String, String> {
        val lower = name.lowercase()
        compound.firstOrNull { lower.endsWith(".$it") && lower.length > it.length + 1 }?.let {
            val cut = name.length - it.length - 1
            return name.substring(0, cut) to name.substring(cut)
        }
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.lastIndex) name to "" else name.substring(0, dot) to name.substring(dot)
    }

    enum class Problem { EMPTY, RESERVED, ILLEGAL_CHARACTER, TOO_LONG, TRAILING }

    fun validate(name: String): Problem? = when {
        name.isBlank() -> Problem.EMPTY
        name == "." || name == ".." -> Problem.RESERVED
        name.any { it in illegal || it.code < 0x20 || it.code == 0x7f } -> Problem.ILLEGAL_CHARACTER
        name.toByteArray(Charsets.UTF_8).size > MAX_BYTES -> Problem.TOO_LONG
        // FAT/exFAT volumes silently strip these, which would make the file unreachable by its name.
        name.endsWith(' ') || name.endsWith('.') -> Problem.TRAILING
        else -> null
    }

    /** "Video.mp4" -> "Video (1).mp4" -> "Video (2).mp4". */
    fun nextAvailable(name: String, isDirectory: Boolean = false, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val (base, ext) = if (isDirectory) name to "" else split(name)
        val match = numbered.matchEntire(base)
        val stem = match?.groupValues?.get(1) ?: base
        var number = match?.groupValues?.get(2)?.toInt()?.plus(1) ?: 1
        while (true) {
            val candidate = fit(stem, " ($number)$ext")
            if (!exists(candidate)) return candidate
            number++
        }
    }

    /** Shortens [stem] so that the full name stays within the filesystem limit. */
    private fun fit(stem: String, suffix: String): String {
        var s = stem
        while ((s + suffix).toByteArray(Charsets.UTF_8).size > MAX_BYTES && s.isNotEmpty()) {
            s = s.dropLast(if (s.length > 1 && s.last().isLowSurrogate()) 2 else 1)
        }
        return s + suffix
    }

    /** Replaces what [validate] would reject; used for names that come from archives or metadata. */
    fun sanitize(name: String): String {
        val cleaned = name.map { if (it in illegal || it.code < 0x20 || it.code == 0x7f) '_' else it }
            .joinToString("").trimEnd(' ', '.')
        return if (cleaned.isBlank()) "file" else cleaned
    }
}
