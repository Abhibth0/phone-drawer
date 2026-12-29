package com.abhishek.phonedrawer

import com.abhishek.phonedrawer.core.common.Diagnostics
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.FileNotFoundException

class DiagnosticsTest {
    @Test fun `log lines never contain file names`() {
        val error = StorageException(ErrorKind.NOT_FOUND, cause = FileNotFoundException("/storage/emulated/0/Private/salary 2026.pdf (ENOENT)"))
        val dir = tempDir()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        try {
            Diagnostics.start(dir)
            Diagnostics.record("test", error)
            repeat(3_000) { Diagnostics.record("test", ErrorKind.IO) }
            val text = java.io.File(dir, "diagnostics.log").readText()
            assertThat(Diagnostics.describe(error)).contains("StorageException[DiagnosticsTest")
            assertThat(text + Diagnostics.describe(error)).doesNotContain("salary")
            assertThat(text.length).isLessThan(70 * 1024)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
            dir.deleteRecursively()
        }
    }
}
