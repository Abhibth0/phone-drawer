package com.abhishek.phonedrawer.core.common

import android.os.Build
import com.abhishek.phonedrawer.BuildConfig
import java.io.File
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Small local log for troubleshooting. It records what kind of problem happened and where in the
 * code, never exception messages, because those contain file names. It leaves the phone only if
 * the user copies it.
 */
object Diagnostics {
    private const val LIMIT = 64 * 1024
    private var file: File? = null

    fun start(directory: File) {
        file = File(directory, "diagnostics.log")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record("crash", error)
            previous?.uncaughtException(thread, error)
        }
    }

    fun record(area: String, error: Throwable) = write("$area ${error.toErrorKind()} ${describe(error)}")
    fun record(area: String, detail: Enum<*>) = write("$area ${detail.name}")

    /** Class names and code positions of this app only. */
    internal fun describe(error: Throwable): String = generateSequence(error) { it.cause?.takeIf { c -> c !== it } }.take(4).joinToString(" < ") { e ->
        val at = e.stackTrace.filter { it.className.startsWith("com.abhishek.phonedrawer") }.take(4).joinToString(",") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        e.javaClass.simpleName + if (at.isEmpty()) "" else "[$at]"
    }

    @Synchronized
    private fun write(line: String) {
        val target = file ?: return
        runCatching {
            // Old entries go first; half of the file is kept so that this happens rarely.
            if (target.length() > LIMIT) target.writeText(target.readText().takeLast(LIMIT / 2).substringAfter('\n'))
            target.appendText("${LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)} $line\n")
        }
    }

    fun read(): String = "Phone Drawer ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}\n" +
        (file?.takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }.orEmpty())

    fun clear() {
        file?.delete()
    }
}
