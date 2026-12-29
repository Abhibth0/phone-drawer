package com.abhishek.phonedrawer.core.filesystem

/** Coarse type used for icons, filters and choosing a built-in viewer. */
enum class FileType {
    FOLDER, IMAGE, VIDEO, AUDIO, PDF, DOCUMENT, SPREADSHEET, PRESENTATION, EBOOK, TEXT, CODE, APK, ARCHIVE, OTHER;

    val isTextual get() = this == TEXT || this == CODE
    val isDocumentLike get() = this in documentTypes

    companion object {
        val documentTypes = setOf(PDF, DOCUMENT, SPREADSHEET, PRESENTATION, EBOOK, TEXT)

        fun of(name: String, mimeType: String? = null): FileType {
            byExtension[FileNames.extensionOf(name)]?.let { return it }
            return when {
                mimeType == null -> OTHER
                mimeType.startsWith("image/") -> IMAGE
                mimeType.startsWith("video/") -> VIDEO
                mimeType.startsWith("audio/") -> AUDIO
                mimeType == "application/pdf" -> PDF
                mimeType == "application/vnd.android.package-archive" -> APK
                mimeType == "application/zip" -> ARCHIVE
                mimeType == "application/json" -> CODE
                mimeType.startsWith("text/") -> TEXT
                else -> OTHER
            }
        }

        fun extensionsOf(vararg types: FileType): List<String> =
            byExtension.entries.filter { it.value in types }.map { it.key }

        private val byExtension: Map<String, FileType> = buildMap {
            fun add(type: FileType, extensions: String) = extensions.split(' ').forEach { put(it, type) }
            add(IMAGE, "jpg jpeg png webp gif bmp heif heic avif svg dng tif tiff ico")
            add(VIDEO, "mp4 mkv webm avi mov 3gp 3g2 m4v ts mts m2ts flv wmv mpg mpeg ogv vob")
            add(AUDIO, "mp3 wav aac flac ogg oga m4a opus amr mid midi wma aiff ape mka awb")
            add(PDF, "pdf")
            add(DOCUMENT, "doc docx odt rtf pages")
            add(SPREADSHEET, "xls xlsx ods csv tsv numbers")
            add(PRESENTATION, "ppt pptx odp key")
            add(EBOOK, "epub mobi azw3 fb2")
            add(TEXT, "txt md markdown log ini conf cfg properties srt vtt lrc nfo readme text")
            add(
                CODE,
                "kt kts java py js mjs jsx ts tsx html htm css scss php json xml sql c h cpp cc hpp cs go rs rb " +
                    "swift sh bash yaml yml toml gradle dart lua pl r bat ps1",
            )
            add(APK, "apk apks xapk apkm")
            add(ARCHIVE, "zip 7z rar tar gz tgz bz2 tbz2 xz txz jar")
        }
    }
}

object MimeTypes {
    private val extra = mapOf(
        "md" to "text/markdown", "markdown" to "text/markdown", "log" to "text/plain", "kt" to "text/x-kotlin",
        "kts" to "text/x-kotlin", "json" to "application/json", "7z" to "application/x-7z-compressed",
        "rar" to "application/vnd.rar", "tar" to "application/x-tar", "gz" to "application/gzip",
        "tgz" to "application/gzip", "epub" to "application/epub+zip", "opus" to "audio/ogg",
        "flac" to "audio/flac", "mkv" to "video/x-matroska", "heic" to "image/heic", "heif" to "image/heif",
        "avif" to "image/avif", "svg" to "image/svg+xml", "csv" to "text/csv", "srt" to "application/x-subrip",
        "apk" to "application/vnd.android.package-archive", "py" to "text/x-python", "yaml" to "text/yaml",
        "yml" to "text/yaml", "sql" to "text/plain", "ts" to "video/mp2t",
    )

    /** Set at startup to Android's own table; unit tests run without it. */
    var platformLookup: (String) -> String? = { null }

    fun of(name: String): String {
        val ext = FileNames.extensionOf(name)
        if (ext.isEmpty()) return "application/octet-stream"
        return extra[ext] ?: platformLookup(ext) ?: when (FileType.of(name)) {
            FileType.TEXT, FileType.CODE -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}
