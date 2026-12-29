package com.abhishek.phonedrawer.core.filesystem

/**
 * Identifies a file or folder without assuming it has a filesystem path.
 * [key] is stable and is what the database stores.
 */
sealed interface StorageRef {
    val key: String

    /** A file reachable through java.io, e.g. shared storage, SD card or USB volume. */
    data class Local(val path: String) : StorageRef {
        override val key get() = path
    }

    /** A document inside a tree the user granted through the Storage Access Framework. */
    data class Document(val uri: String) : StorageRef {
        override val key get() = uri
    }

    /** A MediaStore row, or a content URI handed over by another app. */
    data class Media(val uri: String) : StorageRef {
        override val key get() = uri
    }

    companion object {
        fun parse(key: String): StorageRef = when {
            key.startsWith("content://") && "/tree/" in key -> Document(key)
            key.startsWith("content://") -> Media(key)
            else -> Local(key)
        }
    }
}

val StorageRef.localPath: String? get() = (this as? StorageRef.Local)?.path

data class FileNode(
    val ref: StorageRef,
    val name: String,
    val isDirectory: Boolean,
    /** Bytes; 0 for directories, whose size is only known after a scan. */
    val size: Long = 0,
    /** Epoch millis, 0 when the provider does not report one. */
    val lastModified: Long = 0,
    val mimeType: String? = null,
    val isHidden: Boolean = name.startsWith("."),
    val canWrite: Boolean = true,
    /** Human-readable parent location when known. */
    val parentPath: String? = null,
    /** When the item appeared in shared storage (MediaStore DATE_ADDED); null when unknown. */
    val addedAt: Long? = null,
    val durationMs: Long? = null,
    val childCount: Int? = null,
) {
    val key: String get() = ref.key
    val extension: String get() = if (isDirectory) "" else FileNames.extensionOf(name)
    val type: FileType get() = if (isDirectory) FileType.FOLDER else FileType.of(name, mimeType)
}
