package com.abhishek.phonedrawer

import com.abhishek.phonedrawer.core.archive.ArchiveEngine
import com.abhishek.phonedrawer.core.archive.ArchiveFormat
import com.abhishek.phonedrawer.core.archive.ArchiveSafety
import com.abhishek.phonedrawer.core.archive.Placement
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.google.common.truth.Truth.assertThat
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveEngineTest {
    private lateinit var root: File
    private lateinit var out: File
    private val gateway = StorageGateway(listOf(FaultyProvider()))
    private val engine = ArchiveEngine(gateway)

    @Before fun setUp() {
        root = tempDir()
        out = File(root, "out").apply { mkdirs() }
        root.randomFile("src/one.txt", 5_000)
        root.randomFile("src/nested/हिंदी.bin", 120_000)
        File(root, "src/empty").mkdirs()
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun create(format: ArchiveFormat, password: String? = null, source: File = File(root, "src")): File {
        val ref = engine.create(listOf(gateway.requireNode(source.ref)), root.ref, "a.${format.extension}", format, 5, password?.toCharArray())
        return File(ref.key)
    }

    private fun extract(archive: File, password: String? = null, selection: Set<String> = emptySet()) =
        engine.extract(archive, out.ref, password?.toCharArray(), selection) { _, _, _ -> error("unexpected conflict") }

    @Test fun `round trip for every format that can be created`() {
        for (format in listOf(ArchiveFormat.ZIP, ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.SEVEN_Z)) {
            val archive = create(format)
            assertThat(engine.list(archive).fileCount).isEqualTo(2)
            assertThat(extract(archive)).isEqualTo(2)
            assertThat(File(out, "src/nested/हिंदी.bin").readBytes()).isEqualTo(File(root, "src/nested/हिंदी.bin").readBytes())
            assertThat(File(out, "src/empty").isDirectory).isTrue()
            engine.test(archive, null)
            out.deleteRecursively()
            out.mkdirs()
        }
    }

    @Test fun `single file gzip`() {
        val archive = create(ArchiveFormat.GZIP, source = File(root, "src/one.txt"))
        extract(archive)
        assertThat(out.listFiles()!!.single().readBytes()).isEqualTo(File(root, "src/one.txt").readBytes())
    }

    @Test fun `aes zip needs the right password`() {
        val archive = create(ArchiveFormat.ZIP, "s3cret")
        assertThat(engine.list(archive).encrypted).isTrue()
        assertThat(kindOf { extract(archive) }).isEqualTo(ErrorKind.PASSWORD_REQUIRED)
        assertThat(kindOf { extract(archive, "wrong") }).isEqualTo(ErrorKind.WRONG_PASSWORD)
        assertThat(extract(archive, "s3cret")).isEqualTo(2)
    }

    @Test fun `extracts only the selection`() {
        assertThat(extract(create(ArchiveFormat.ZIP), selection = setOf("src/nested"))).isEqualTo(1)
        assertThat(File(out, "src").names()).containsExactly("nested")
    }

    @Test fun `entries that point outside the target are rejected`() {
        val archive = File(root, "evil.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            for (name in listOf("../escape.txt", "/abs.txt", "a/../../b.txt", "C:\\win.txt", "ok/fine.txt")) {
                zip.putNextEntry(ZipEntry(name))
                zip.write("x".toByteArray())
                zip.closeEntry()
            }
        }
        val listing = engine.list(archive)
        assertThat(listing.unsafeEntries).isEqualTo(4)
        assertThat(extract(archive)).isEqualTo(1)
        assertThat(out.walk().filter { it.isFile }.map { it.name }.toList()).containsExactly("fine.txt")
        assertThat(root.names()).containsNoneOf("escape.txt", "b.txt", "abs.txt")
    }

    @Test fun `symbolic links in archives are ignored`() {
        val archive = File(root, "link.tar")
        TarArchiveOutputStream(archive.outputStream()).use { tar ->
            tar.putArchiveEntry(TarArchiveEntry("link", '2'.code.toByte()).apply { linkName = "/etc" })
            tar.closeArchiveEntry()
            tar.putArchiveEntry(TarArchiveEntry("link/passwd").apply { size = 1 })
            tar.write(1)
            tar.closeArchiveEntry()
        }
        extract(archive)
        assertThat(File(out, "link").canonicalPath).isEqualTo(File(out, "link").path)
        assertThat(File(out, "link/passwd").length()).isEqualTo(1)
    }

    @Test fun `decompression bomb is stopped`() {
        val archive = File(root, "bomb.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            zip.setLevel(9)
            zip.putNextEntry(ZipEntry("zeros"))
            val block = ByteArray(1 shl 20)
            repeat(300) { zip.write(block) }
            zip.closeEntry()
        }
        // 300 MB of zeros compress roughly 1000:1, right at the limit; a tighter archive size makes it a bomb.
        assertThat(archive.length()).isLessThan(400_000)
        assertThat(assertThrows(StorageException::class.java) { ArchiveSafety.requirePlausible(300L shl 20, 200_000) }.kind).isEqualTo(ErrorKind.UNSAFE_ARCHIVE)
        ArchiveSafety.requirePlausible(300L shl 20, 100L shl 20)
    }

    @Test fun `damaged archives are reported as damaged`() {
        val zip = create(ArchiveFormat.ZIP)
        val bytes = zip.readBytes()
        zip.writeBytes(bytes.copyOf(bytes.size / 2))
        assertThat(kindOf { extract(zip) }).isEqualTo(ErrorKind.CORRUPTED)
        val gz = create(ArchiveFormat.TAR_GZ)
        gz.writeBytes(gz.readBytes().let { it.copyOf(it.size - 20_000) })
        assertThat(kindOf { engine.test(gz, null) }).isEqualTo(ErrorKind.CORRUPTED)
        assertThat(root.walk().map { it.name }.filter { it.endsWith(".part") }.toList()).isEmpty()
    }

    @Test fun `existing files are only replaced on request`() {
        val archive = create(ArchiveFormat.ZIP)
        out.randomFile("src/one.txt", 7, seed = 1)
        engine.extract(archive, out.ref, null, emptySet()) { _, _, _ -> null }
        assertThat(File(out, "src/one.txt").length()).isEqualTo(7)
        engine.extract(archive, out.ref, null, setOf("src/one.txt")) { _, _, _ -> Placement("copy.txt", false) }
        assertThat(File(out, "src/copy.txt").length()).isEqualTo(5_000)
        engine.extract(archive, out.ref, null, setOf("src/one.txt")) { existing, _, _ -> Placement(existing.name, true) }
        assertThat(File(out, "src/one.txt").length()).isEqualTo(5_000)
    }

    private fun kindOf(block: () -> Unit) = assertThrows(StorageException::class.java) { block() }.kind
}
