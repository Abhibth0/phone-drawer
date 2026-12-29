package com.abhishek.phonedrawer.core.common

import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.NoSuchFileException
import java.nio.file.ReadOnlyFileSystemException

/** Every failure a file operation can surface. The UI maps each kind to a readable message. */
enum class ErrorKind {
    PERMISSION_DENIED,
    RESTRICTED_LOCATION,
    NOT_FOUND,
    ALREADY_EXISTS,
    STORAGE_FULL,
    STORAGE_DISCONNECTED,
    READ_ONLY,
    INVALID_NAME,
    INVALID_DESTINATION,
    SOURCE_CHANGED,
    VERIFICATION_FAILED,
    UNSUPPORTED,
    CORRUPTED,
    WRONG_PASSWORD,
    PASSWORD_REQUIRED,
    UNSAFE_ARCHIVE,
    TOO_LARGE,
    OUT_OF_MEMORY,
    IO,
}

class StorageException(
    val kind: ErrorKind,
    /** Extra detail for the message, for example the number of bytes that are missing. */
    val amount: Long = 0,
    cause: Throwable? = null,
) : IOException(kind.name, cause)

/** Kinds after which continuing with the next file of a job makes no sense. */
val ErrorKind.stopsJob: Boolean
    get() = this == ErrorKind.STORAGE_FULL ||
        this == ErrorKind.STORAGE_DISCONNECTED ||
        this == ErrorKind.READ_ONLY ||
        this == ErrorKind.OUT_OF_MEMORY

fun Throwable.toErrorKind(): ErrorKind = when (this) {
    is StorageException -> kind
    is AccessDeniedException, is SecurityException -> ErrorKind.PERMISSION_DENIED
    is NoSuchFileException -> ErrorKind.NOT_FOUND
    is FileAlreadyExistsException -> ErrorKind.ALREADY_EXISTS
    is ReadOnlyFileSystemException -> ErrorKind.READ_ONLY
    is OutOfMemoryError -> ErrorKind.OUT_OF_MEMORY
    else -> kindFromErrno() ?: if (this is FileNotFoundException) ErrorKind.NOT_FOUND else ErrorKind.IO
}

/** Android reports errno only inside the message ("ENOSPC (No space left on device)"). */
private fun Throwable.kindFromErrno(): ErrorKind? {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < 6) {
        val text = current.message.orEmpty()
        when {
            "ENOSPC" in text || "No space left" in text || "EDQUOT" in text -> return ErrorKind.STORAGE_FULL
            "EROFS" in text || "Read-only file system" in text -> return ErrorKind.READ_ONLY
            "EACCES" in text || "EPERM" in text || "Permission denied" in text ||
                "Operation not permitted" in text -> return ErrorKind.PERMISSION_DENIED
            "ENODEV" in text || "ENXIO" in text || "ENOTCONN" in text || "EIO" in text ||
                "Transport endpoint" in text -> return ErrorKind.STORAGE_DISCONNECTED
            "ENOENT" in text -> return ErrorKind.NOT_FOUND
            "EFBIG" in text -> return ErrorKind.TOO_LARGE
        }
        current = current.cause
        depth++
    }
    return null
}
