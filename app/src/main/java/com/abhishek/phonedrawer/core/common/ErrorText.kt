package com.abhishek.phonedrawer.core.common

import android.content.Context
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.filesystem.FileNames

/** Turns failures into something a person can act on. */
object ErrorText {
    fun of(context: Context, error: Throwable): String =
        of(context, error.toErrorKind(), (error as? StorageException)?.amount ?: 0)

    fun of(context: Context, kind: ErrorKind, amount: Long = 0): String {
        if (kind == ErrorKind.STORAGE_FULL && amount > 0) {
            return context.getString(R.string.error_full_amount, Formats.size(context, amount))
        }
        return context.getString(
            when (kind) {
                ErrorKind.PERMISSION_DENIED -> R.string.error_permission
                ErrorKind.RESTRICTED_LOCATION -> R.string.error_restricted
                ErrorKind.NOT_FOUND -> R.string.error_not_found
                ErrorKind.ALREADY_EXISTS -> R.string.error_exists
                ErrorKind.STORAGE_FULL -> R.string.error_full
                ErrorKind.STORAGE_DISCONNECTED -> R.string.error_disconnected
                ErrorKind.READ_ONLY -> R.string.error_read_only
                ErrorKind.INVALID_NAME -> R.string.error_invalid_name
                ErrorKind.INVALID_DESTINATION -> R.string.error_invalid_destination
                ErrorKind.SOURCE_CHANGED -> R.string.error_source_changed
                ErrorKind.VERIFICATION_FAILED -> R.string.error_verification
                ErrorKind.UNSUPPORTED -> R.string.error_unsupported
                ErrorKind.CORRUPTED -> R.string.error_corrupted
                ErrorKind.WRONG_PASSWORD -> R.string.error_wrong_password
                ErrorKind.PASSWORD_REQUIRED -> R.string.error_password_required
                ErrorKind.UNSAFE_ARCHIVE -> R.string.error_unsafe_archive
                ErrorKind.TOO_LARGE -> R.string.error_too_large
                ErrorKind.OUT_OF_MEMORY -> R.string.error_memory
                ErrorKind.IO -> R.string.error_io
            },
        )
    }

    fun nameProblem(problem: FileNames.Problem): Int = when (problem) {
        FileNames.Problem.EMPTY -> R.string.name_empty
        FileNames.Problem.RESERVED -> R.string.name_reserved
        FileNames.Problem.ILLEGAL_CHARACTER -> R.string.name_illegal
        FileNames.Problem.TOO_LONG -> R.string.name_too_long
        FileNames.Problem.TRAILING -> R.string.name_trailing
    }
}
