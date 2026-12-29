package com.abhishek.phonedrawer

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.filesystem.FileFilter
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.domain.automation.RuleAction
import com.abhishek.phonedrawer.domain.automation.RuleGrouping
import com.abhishek.phonedrawer.domain.automation.RulePlanner
import com.abhishek.phonedrawer.domain.automation.RuleProblem
import com.abhishek.phonedrawer.domain.automation.RuleSchedule
import com.abhishek.phonedrawer.domain.automation.RuleSpec
import com.abhishek.phonedrawer.domain.cleanup.DuplicateFinder
import com.abhishek.phonedrawer.domain.cleanup.ImageSimilarity
import com.abhishek.phonedrawer.domain.rename.BatchRenamer
import com.abhishek.phonedrawer.domain.rename.LetterCase
import com.abhishek.phonedrawer.domain.rename.RenameIssue
import com.abhishek.phonedrawer.domain.rename.RenameProposal
import com.abhishek.phonedrawer.domain.rename.RenameRules
import com.abhishek.phonedrawer.domain.tools.FileTools
import com.abhishek.phonedrawer.domain.tools.FolderDifference
import com.abhishek.phonedrawer.domain.tools.HashAlgorithm
import com.abhishek.phonedrawer.features.storage.Treemap
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.ZoneOffset

class OrganizeTest {
    private lateinit var root: File
    private val disk = FaultyProvider()
    private val gateway = StorageGateway(listOf(disk))
    private val tools = FileTools(gateway)

    @Before fun setUp() { root = tempDir() }
    @After fun tearDown() { root.deleteRecursively() }

    private fun node(name: String, modified: Long = 0, parent: String = "/s", size: Long = 1) = FileNode(StorageRef.Local("$parent/$name"), name, false, size, modified, parentPath = parent)

    // --- batch rename ---

    private fun names(rules: RenameRules, vararg files: String, occupied: Set<String> = emptySet()) =
        BatchRenamer.propose(files.map { node(it, 1_700_000_000_000) }, rules, occupied + files.map { it.lowercase() }, ZoneOffset.UTC)

    @Test fun `rename rules`() {
        assertThat(names(RenameRules(prefix = "a_", suffix = "_z"), "x.tar.gz").single().newName).isEqualTo("a_x_z.tar.gz")
        assertThat(names(RenameRules(numbering = true, start = 9, padding = 3, separator = "-", pattern = "Trip"), "b.jpg", "a.jpg").map { it.newName }).containsExactly("Trip-009.jpg", "Trip-010.jpg").inOrder()
        assertThat(names(RenameRules(find = "(\\d+)-(\\d+)", replacement = "$2_$1", regex = true), "10-20.txt").single().newName).isEqualTo("20_10.txt")
        assertThat(names(RenameRules(find = "img", replacement = "Photo"), "IMG 1.png").single().newName).isEqualTo("Photo 1.png")
        assertThat(names(RenameRules(letterCase = LetterCase.TITLE), "my holiday.JPG").single().newName).isEqualTo("My Holiday.JPG")
        assertThat(names(RenameRules(pattern = "{date} {name}", extension = "bak"), "a.txt").single().newName).isEqualTo("2023-11-14 a.bak")
    }

    @Test fun `rename problems are found before anything happens`() {
        assertThat(names(RenameRules(pattern = "same"), "a.txt", "b.txt").map { it.issue }.toSet()).containsExactly(RenameIssue.DUPLICATE)
        assertThat(names(RenameRules(find = "a", replacement = "taken"), "a.txt", occupied = setOf("taken.txt")).single().issue).isEqualTo(RenameIssue.TAKEN)
        assertThat(names(RenameRules(find = "a", replacement = "x/y"), "a.txt").single().issue).isEqualTo(RenameIssue.INVALID)
        assertThat(names(RenameRules(find = "([", regex = true), "a.txt").single().issue).isEqualTo(RenameIssue.PATTERN)
        assertThat(names(RenameRules(find = "(a)", replacement = "$9", regex = true), "a.txt").single().issue).isEqualTo(RenameIssue.PATTERN)
        assertThat(names(RenameRules(), "a.txt").single().changed).isFalse()
    }

    @Test fun `cyclic and chained renames never overwrite`() {
        val names = listOf("a", "b", "c", "d", "e", "f")
        names.forEach { File(root, it).writeText(it) }
        // a→b→c→a is a cycle, d→e→f2 a chain, F changes only its case.
        val target = mapOf("a" to "b", "b" to "c", "c" to "a", "d" to "e", "e" to "f2", "f" to "F")
        val proposals = names.map { RenameProposal(gateway.requireNode(File(root, it).ref), target.getValue(it)) }
        for (step in BatchRenamer.plan(proposals)) gateway.rename(File(root, step.from).ref, step.to)
        assertThat(root.names()).containsExactly("a", "b", "c", "e", "f2", "F")
        for ((from, to) in target) assertThat(File(root, to).readText()).isEqualTo(from)
    }

    // --- duplicates ---

    @Test fun `only identical content counts as duplicate`() = runBlocking {
        root.randomFile("one.jpg", 100_000, seed = 1)
        root.randomFile("copy/renamed.png", 100_000, seed = 1)
        root.randomFile("copy/one.jpg", 100_000, seed = 2)
        // Same size, same first and last block, different middle.
        File(root, "tricky.jpg").writeBytes(File(root, "one.jpg").readBytes().also { it[50_000] = (it[50_000] + 1).toByte() })
        root.randomFile("alone", 77)
        val files = ArrayList<FileNode>()
        gateway.walk(gateway.requireNode(root.ref)) { files += it; true }
        val groups = DuplicateFinder(gateway).find(files)
        assertThat(groups).hasSize(1)
        assertThat(groups.single().files.map { it.name }).containsExactly("one.jpg", "renamed.png")
        assertThat(groups.single().wasted).isEqualTo(100_000)
        assertThat(DuplicateFinder.surplus(groups.single(), keepNewest = true)).hasSize(1)
        assertThat(DuplicateFinder.wouldLoseAll(groups, groups.single().files.map { it.key }.toSet())).hasSize(1)
    }

    @Test fun `similar images are grouped by distance`() {
        val base = IntArray(72) { (it * 37) % 255 }
        val noisy = base.copyOf().also { it[10] += 3 }
        val other = IntArray(72) { 255 - (it * 91) % 255 }
        val hashes = listOf("a" to base, "b" to noisy, "c" to other).map { it.first to ImageSimilarity.differenceHash(it.second) }
        assertThat(ImageSimilarity.group(hashes)).containsExactly(listOf("a", "b"))
    }

    // --- automation ---

    private val march = 1_773_100_800_000 // 2026-03-10

    @Test fun `rule matches filters and sorts by month`() {
        val spec = RuleSpec("/dl", "/docs", filter = FileFilter(types = setOf(FileType.PDF), minSize = 10), namePattern = "inv*", grouping = RuleGrouping.YEAR_MONTH)
        val files = listOf(node("invoice.pdf", march, "/dl", 50), node("invoice.txt", march, "/dl", 50), node("Invoice small.pdf", march, "/dl", 5), node("report.pdf", march, "/dl", 50))
        val plan = RulePlanner.plan(spec, files, march, ZoneOffset.UTC)
        assertThat(plan.map { it.node.name to it.subfolder }).containsExactly("invoice.pdf" to "2026/2026-03")
        assertThat(RulePlanner.plan(spec.copy(minAgeDays = 2), files, march + 86_400_000, ZoneOffset.UTC)).isEmpty()
    }

    @Test fun `rules do not process their own results again`() {
        val inside = RuleSpec("/pics", "/pics", includeSubfolders = true, grouping = RuleGrouping.YEAR)
        assertThat(RulePlanner.plan(inside, listOf(node("a.jpg", march, "/pics/2026")), march, ZoneOffset.UTC)).isEmpty()
        assertThat(RulePlanner.plan(inside, listOf(node("a.jpg", march, "/pics")), march, ZoneOffset.UTC)).hasSize(1)
        val nested = RuleSpec("/pics", "/pics/sorted", includeSubfolders = true)
        assertThat(RulePlanner.plan(nested, listOf(node("a.jpg", march, "/pics/sorted")), march)).isEmpty()
        val rename = RuleSpec("/pics", action = RuleAction.RENAME, renamePattern = "{date} {name}")
        assertThat(RulePlanner.plan(rename, listOf(node("a.jpg", march, "/pics")), march, ZoneOffset.UTC).single().newName).isEqualTo("2026-03-10 a.jpg")
        assertThat(RulePlanner.plan(rename, listOf(node("2026-03-10 a.jpg", march, "/pics")), march, ZoneOffset.UTC)).isEmpty()
    }

    @Test fun `rule validation and loops`() {
        assertThat(RulePlanner.validate(RuleSpec())).isEqualTo(RuleProblem.NO_SOURCE)
        assertThat(RulePlanner.validate(RuleSpec("/a", "/a"))).isEqualTo(RuleProblem.SAME_FOLDER)
        assertThat(RulePlanner.validate(RuleSpec("/a", action = RuleAction.RENAME, renamePattern = "fixed"))).isEqualTo(RuleProblem.NOTHING_TO_RENAME)
        val ab = RuleSpec("/a", "/b")
        val bc = RuleSpec("/b", "/c")
        val ca = RuleSpec("/c", "/a")
        assertThat(RulePlanner.wouldLoop(ab, listOf(bc))).isFalse()
        assertThat(RulePlanner.wouldLoop(ab, listOf(bc, ca))).isTrue()
        assertThat(RulePlanner.wouldLoop(ab.copy(action = RuleAction.COPY), listOf(bc, ca))).isFalse()
    }

    @Test fun `schedules`() {
        val hour = 3_600_000L
        assertThat(RulePlanner.isDue(RuleSchedule.MANUAL, null, 0)).isFalse()
        assertThat(RulePlanner.isDue(RuleSchedule.DAILY, null, 0)).isTrue()
        assertThat(RulePlanner.isDue(RuleSchedule.DAILY, 0, 12 * hour)).isFalse()
        assertThat(RulePlanner.isDue(RuleSchedule.DAILY, 0, 24 * hour)).isTrue()
    }

    // --- tools ---

    @Test fun checksums() = runBlocking {
        val file = gateway.requireNode(File(root, "abc").apply { writeText("abc") }.ref)
        assertThat(tools.hash(file, HashAlgorithm.SHA_256)).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        assertThat(tools.hash(file, HashAlgorithm.SHA_512)).startsWith("ddaf35a193617abacc417349ae204131")
        assertThat(HashAlgorithm.ofChecksum("a".repeat(64))).isEqualTo(HashAlgorithm.SHA_256)
    }

    @Test fun `split and merge round trip`() = runBlocking {
        val source = gateway.requireNode(root.randomFile("movie.mkv", 2_500_001).ref)
        val bytes = File(root, "movie.mkv").readBytes()
        val parts = tools.split(source, 1_000_000, root.ref)
        assertThat(root.names()).containsExactly("movie.mkv", "movie.mkv.001", "movie.mkv.002", "movie.mkv.003", "movie.mkv.sha256")
        val merged = tools.merge(gateway.requireNode(parts[1]))
        assertThat(merged.verified).isTrue()
        assertThat(File(merged.file.key).name).isEqualTo("movie (1).mkv")
        assertThat(File(merged.file.key).readBytes()).isEqualTo(bytes)
        File(root, "movie.mkv.002").writeBytes(ByteArray(1_000_000))
        val e = assertThrows(StorageException::class.java) { runBlocking { tools.merge(gateway.requireNode(parts[0])) } }
        assertThat(e.kind).isEqualTo(ErrorKind.VERIFICATION_FAILED)
        File(root, "movie.mkv.002").delete()
        assertThat(tools.partsOf(gateway.requireNode(parts[0]))).isEmpty()
    }

    @Test fun `failed split removes its parts`() {
        val source = gateway.requireNode(root.randomFile("s/big", 2_000_000).ref)
        val out = File(root, "out").apply { mkdirs() }
        disk.failWritesUnder = File(out, "big.002")
        disk.failAfterBytes = 100
        assertThrows(StorageException::class.java) { runBlocking { tools.split(source, 900_000, out.ref) } }
        assertThat(out.names()).isEmpty()
    }

    @Test fun `comparing files and folders`() = runBlocking {
        root.randomFile("l/same", 600_000, seed = 1)
        root.randomFile("r/same", 600_000, seed = 1)
        root.randomFile("l/diff", 300, seed = 1)
        root.randomFile("r/diff", 300, seed = 2)
        root.randomFile("l/sub/only", 3)
        root.randomFile("r/extra", 3)
        val result = tools.compareFolders(File(root, "l").ref, File(root, "r").ref, byContent = true).associate { it.path to it.difference }
        assertThat(result).containsExactly("same", FolderDifference.SAME, "diff", FolderDifference.CHANGED, "sub", FolderDifference.ONLY_LEFT, "sub/only", FolderDifference.ONLY_LEFT, "extra", FolderDifference.ONLY_RIGHT)
        File(root, "r/same").appendBytes(byteArrayOf(1))
        val files = tools.compareFiles(gateway.requireNode(File(root, "l/same").ref), gateway.requireNode(File(root, "r/same").ref))
        assertThat(files.firstDifference).isEqualTo(600_000)
    }

    @Test fun `treemap areas match the values`() {
        val values = listOf(600L, 300L, 60L, 40L)
        val rects = Treemap.layout(values, 100f, 50f)
        values.zip(rects).forEach { (v, r) -> assertThat(r.width * r.height).isWithin(1f).of(v * 5f) }
        rects.forEach { assertThat(it.left >= -0.01f && it.top >= -0.01f && it.right <= 100.01f && it.bottom <= 50.01f).isTrue() }
    }
}
