package com.abhishek.phonedrawer

import com.abhishek.phonedrawer.core.common.DateGroup
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.common.dateGroupOf
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.filesystem.FileFilter
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileSorting
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.LocalStorageProvider
import com.abhishek.phonedrawer.core.filesystem.SortKey
import com.abhishek.phonedrawer.core.filesystem.SortOrder
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.data.trash.TrashStore
import com.abhishek.phonedrawer.domain.search.NameMatcher
import com.abhishek.phonedrawer.domain.search.SearchSpec
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset

class FileRulesTest {
    private fun node(name: String, size: Long = 0, modified: Long = 0, dir: Boolean = false) =
        FileNode(StorageRef.Local("/s/$name"), name, dir, size, modified, parentPath = "/s")

    @Test fun `extensions and names`() {
        assertThat(FileNames.extensionOf("a.JPG")).isEqualTo("jpg")
        assertThat(FileNames.extensionOf(".nomedia")).isEmpty()
        assertThat(FileNames.extensionOf("dot.")).isEmpty()
        assertThat(FileNames.split("backup.tar.gz")).isEqualTo("backup" to ".tar.gz")
        assertThat(FileNames.split("README")).isEqualTo("README" to "")
        val taken = mutableSetOf("Video.mp4")
        repeat(3) { taken += FileNames.nextAvailable("Video.mp4") { it in taken } }
        assertThat(taken).containsExactly("Video.mp4", "Video (1).mp4", "Video (2).mp4", "Video (3).mp4")
        assertThat(FileNames.nextAvailable("a (4).txt") { it == "a (4).txt" }).isEqualTo("a (5).txt")
        val long = "é".repeat(120) + ".txt"
        assertThat(FileNames.nextAvailable(long) { it == long }.toByteArray().size).isAtMost(255)
    }

    @Test fun `name validation`() {
        assertThat(FileNames.validate("Résumé – final.pdf")).isNull()
        assertThat(FileNames.validate("हिंदी फ़ाइल")).isNull()
        assertThat(FileNames.validate("  ")).isEqualTo(FileNames.Problem.EMPTY)
        assertThat(FileNames.validate("..")).isEqualTo(FileNames.Problem.RESERVED)
        assertThat(FileNames.validate("a/b")).isEqualTo(FileNames.Problem.ILLEGAL_CHARACTER)
        assertThat(FileNames.validate("a\nb")).isEqualTo(FileNames.Problem.ILLEGAL_CHARACTER)
        assertThat(FileNames.validate("name.")).isEqualTo(FileNames.Problem.TRAILING)
        assertThat(FileNames.validate("ह".repeat(100))).isEqualTo(FileNames.Problem.TOO_LONG)
    }

    @Test fun sorting() {
        val list = listOf(node("IMG 10.jpg", 5, 3), node("img 2.jpg", 9, 1), node("Zed", dir = true), node("a.txt", 1, 2))
        fun names(order: SortOrder) = FileSorting.sort(list, order).map { it.name }
        assertThat(names(SortOrder())).containsExactly("Zed", "a.txt", "img 2.jpg", "IMG 10.jpg").inOrder()
        assertThat(names(SortOrder(SortKey.SIZE, true, false))).containsExactly("img 2.jpg", "IMG 10.jpg", "a.txt", "Zed").inOrder()
        assertThat(names(SortOrder(SortKey.DATE, true))).containsExactly("Zed", "IMG 10.jpg", "a.txt", "img 2.jpg").inOrder()
        val many = List(5_000) { node("f${(it * 7919) % 5000}") }
        FileSorting.sort(many, SortOrder())
    }

    @Test fun filters() {
        val f = FileFilter(types = setOf(FileType.IMAGE), minSize = 100, modifiedAfter = 10)
        assertThat(f.matches(node("a.png", 200, 20))).isTrue()
        assertThat(f.matches(node("a.png", 50, 20))).isFalse()
        assertThat(f.matches(node("a.txt", 200, 20))).isFalse()
        assertThat(FileFilter().matches(node(".hidden"))).isFalse()
        assertThat(FileFilter(includeHidden = true).matches(node(".hidden"))).isTrue()
        assertThat(FileFilter(foldersOnly = true).matches(node("x", dir = true))).isTrue()
    }

    @Test fun `search matching`() {
        fun hit(spec: SearchSpec, name: String) = NameMatcher.of(spec)!!.matches(node(name), spec)
        assertThat(hit(SearchSpec("holi pic"), "Pictures of HOLI.jpg")).isTrue()
        assertThat(hit(SearchSpec("Holi", caseSensitive = true), "holi.jpg")).isFalse()
        assertThat(hit(SearchSpec("^IMG_\\d+", regex = true), "img_22.jpg")).isTrue()
        assertThat(NameMatcher.of(SearchSpec("([", regex = true))).isNull()
        assertThat(hit(SearchSpec("a", folder = "/other", recursive = false), "a")).isFalse()
    }

    @Test fun `restricted Android folders`() {
        assertThat(LocalStorageProvider.isRestricted("/storage/emulated/0/Android/data/com.x")).isTrue()
        assertThat(LocalStorageProvider.isRestricted("/storage/1A2B-3C4D/Android/obb")).isTrue()
        assertThat(LocalStorageProvider.isRestricted("/storage/emulated/0/Android/media")).isFalse()
    }

    @Test fun `errno texts map to kinds`() {
        assertThat(IOException("write failed: ENOSPC (No space left on device)").toErrorKind()).isEqualTo(ErrorKind.STORAGE_FULL)
        assertThat(IOException("x", IOException("EROFS")).toErrorKind()).isEqualTo(ErrorKind.READ_ONLY)
        assertThat(IOException("odd").toErrorKind()).isEqualTo(ErrorKind.IO)
    }

    @Test fun `dates and sizes`() {
        val today = LocalDate.of(2026, 3, 10)
        fun group(day: LocalDate) = dateGroupOf(day.atTime(23, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), today, ZoneOffset.UTC)
        assertThat(group(today)).isEqualTo(DateGroup.TODAY)
        assertThat(group(today.minusDays(1))).isEqualTo(DateGroup.YESTERDAY)
        assertThat(group(today.minusDays(7))).isEqualTo(DateGroup.LAST_7_DAYS)
        assertThat(group(today.minusDays(8))).isEqualTo(DateGroup.EARLIER)
        assertThat(Formats.scale(1_500_000, 1000.0)).isEqualTo(1.5 to 2)
        assertThat(Formats.duration(3_725_000)).isEqualTo("1:02:05")
    }

    @Test fun `recycle bin keeps items restorable without a database`() {
        val root = tempDir()
        try {
            val gateway = StorageGateway(listOf(LocalStorageProvider()))
            val store = TrashStore(gateway) { path -> root.path.takeIf { path.startsWith(it) } }
            val file = root.randomFile("Docs/report.pdf", 1234)
            val bytes = file.readBytes()
            val (record, trashed) = store.trash(gateway.requireNode(file.ref), 1234, 1_000)
            assertThat(file.exists()).isFalse()
            // A new installation only has the files on disk.
            val found = TrashStore(gateway) { root.path }.scan(root.path).single()
            assertThat(found).isEqualTo(record to trashed)
            File(root, "Docs").deleteRecursively()
            val folder = store.ensureFolder(File(record.originalPath).parent!!)
            assertThat(File(store.restore(trashed, folder, record.name).key).readBytes()).isEqualTo(bytes)
            assertThat(store.scan(root.path)).isEmpty()
            assertThat(store.canTrash(StorageRef.Document("content://a/tree/x/document/x"))).isFalse()
            assertThat(store.canTrash(StorageRef.Local(root.path + "/.PhoneDrawerTrash/a"))).isFalse()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `recycle bin retention`() {
        val day = 86_400_000L
        assertThat(TrashStore.isExpired(0, 7, 7 * day)).isTrue()
        assertThat(TrashStore.isExpired(0, 7, 7 * day - 1)).isFalse()
        assertThat(TrashStore.isExpired(0, 0, 9_999 * day)).isFalse()
        assertThat(TrashStore.daysLeft(0, 30, 10 * day)).isEqualTo(20)
        assertThat(TrashStore.daysLeft(0, 0, day)).isNull()
    }
}
