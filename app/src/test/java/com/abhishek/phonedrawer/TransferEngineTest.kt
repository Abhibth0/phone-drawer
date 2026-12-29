package com.abhishek.phonedrawer

import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.transfer.ConflictAction
import com.abhishek.phonedrawer.core.transfer.ConflictDecision
import com.abhishek.phonedrawer.core.transfer.ConflictPolicy
import com.abhishek.phonedrawer.core.transfer.FileChange
import com.abhishek.phonedrawer.core.transfer.ItemState
import com.abhishek.phonedrawer.core.transfer.JobState
import com.abhishek.phonedrawer.core.transfer.TransferControl
import com.abhishek.phonedrawer.core.transfer.TransferEngine
import com.abhishek.phonedrawer.core.transfer.TransferItem
import com.abhishek.phonedrawer.core.transfer.TransferOptions
import com.abhishek.phonedrawer.core.transfer.TransferOutcome
import com.abhishek.phonedrawer.core.transfer.TransferRequest
import com.abhishek.phonedrawer.core.transfer.TransferType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class TransferEngineTest {
    private lateinit var root: File
    private lateinit var from: File
    private lateinit var to: File
    private val disk = FaultyProvider()
    private val gateway = StorageGateway(listOf(disk))
    private val journal = MemoryJournal()
    private var sameVolume = false
    private val changes = ArrayList<FileChange>()

    @Before fun setUp() {
        root = tempDir()
        from = File(root, "from").apply { mkdirs() }
        to = File(root, "to").apply { mkdirs() }
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun engine() = TransferEngine(gateway, journal) { _, _ -> sameVolume }

    private fun run(
        type: TransferType,
        vararg sources: File,
        target: File = to,
        policy: ConflictPolicy = ConflictPolicy.ASK,
        verify: Boolean = true,
        control: TransferControl = TransferControl { error("Unexpected conflict: ${it.incoming.name}") },
    ): TransferOutcome = runBlocking {
        engine().run(TransferRequest(1, type, sources.map { it.ref }, target.ref, TransferOptions(verify, policy)), control, { changes += it })
    }

    /** Nothing the user did not ask for may stay behind. */
    private fun assertNoTemporaryFiles() = assertThat(root.walk().map { it.name }.filter { it.startsWith(".phonedrawer-") }.toList()).isEmpty()

    @Test fun `copies a tree with contents and dates`() {
        from.randomFile("album/a.jpg", 700_000)
        from.randomFile("album/deep/b.jpg", 3)
        File(from, "album/empty").mkdirs()
        from.randomFile("album/zero.txt", 0)

        val outcome = run(TransferType.COPY, File(from, "album"))

        assertThat(outcome.state).isEqualTo(JobState.COMPLETED)
        assertThat(File(to, "album/a.jpg").readBytes()).isEqualTo(File(from, "album/a.jpg").readBytes())
        assertThat(File(to, "album/deep/b.jpg").length()).isEqualTo(3)
        assertThat(File(to, "album/empty").isDirectory).isTrue()
        assertThat(File(to, "album/zero.txt").exists()).isTrue()
        assertThat(File(to, "album/a.jpg").lastModified()).isEqualTo(1_700_000_000_000)
        assertThat(outcome.progress.doneBytes).isEqualTo(700_003)
        assertNoTemporaryFiles()
    }

    @Test fun `move across volumes removes the source only afterwards`() {
        val source = from.randomFile("video.mp4", 1_300_000)
        val bytes = source.readBytes()
        val outcome = run(TransferType.MOVE, source)
        assertThat(outcome.state).isEqualTo(JobState.COMPLETED)
        assertThat(source.exists()).isFalse()
        assertThat(File(to, "video.mp4").readBytes()).isEqualTo(bytes)
        assertThat(changes).contains(FileChange.Relocated(source.ref, File(to, "video.mp4").ref))
        assertNoTemporaryFiles()
    }

    @Test fun `move within a volume renames`() {
        sameVolume = true
        from.randomFile("folder/x", 10)
        assertThat(run(TransferType.MOVE, File(from, "folder")).state).isEqualTo(JobState.COMPLETED)
        assertThat(File(from, "folder").exists()).isFalse()
        assertThat(File(to, "folder/x").length()).isEqualTo(10)
    }

    @Test fun `disconnecting the destination while moving keeps the original`() {
        val source = from.randomFile("large.bin", 2_000_000)
        val bytes = source.readBytes()
        disk.failWritesUnder = to
        disk.failAfterBytes = 900_000
        disk.failure = { disk.disconnected = to; IOException("EIO (I/O error)") }

        val outcome = run(TransferType.MOVE, source)

        assertThat(outcome.state).isEqualTo(JobState.FAILED)
        assertThat(outcome.error).isEqualTo(ErrorKind.STORAGE_DISCONNECTED)
        assertThat(source.readBytes()).isEqualTo(bytes)
        assertThat(File(to, "large.bin").exists()).isFalse()
    }

    @Test fun `a copy that cannot fit fails before writing`() {
        val source = from.randomFile("big.bin", 500_000)
        disk.free = 100_000
        val outcome = run(TransferType.COPY, source)
        assertThat(outcome.state).isEqualTo(JobState.FAILED)
        assertThat(outcome.error).isEqualTo(ErrorKind.STORAGE_FULL)
        assertThat(outcome.errorAmount).isEqualTo(400_000)
        assertThat(to.names()).isEmpty()
        assertThat(source.length()).isEqualTo(500_000)
    }

    @Test fun `storage filling up midway stops the job and leaves no partial file`() {
        val a = from.randomFile("a.bin", 200_000)
        val b = from.randomFile("b.bin", 1_500_000)
        val c = from.randomFile("c.bin", 10)
        disk.failWritesUnder = to
        disk.failAfterBytes = 1_000_000
        val outcome = run(TransferType.MOVE, a, b, c)
        assertThat(outcome.error).isEqualTo(ErrorKind.STORAGE_FULL)
        assertThat(to.names()).containsExactly("a.bin")
        assertThat(from.names()).containsExactly("b.bin", "c.bin")
    }

    @Test fun `corrupted copy is detected and the original kept`() {
        val source = from.randomFile("photo.jpg", 400_000)
        disk.corruptWrites = true
        val outcome = run(TransferType.MOVE, source, verify = false)
        assertThat(outcome.error).isEqualTo(ErrorKind.VERIFICATION_FAILED)
        assertThat(outcome.state).isEqualTo(JobState.FAILED)
        assertThat(source.exists()).isTrue()
        assertThat(to.names()).isEmpty()
    }

    @Test fun `source modified during the copy is reported`() {
        val source = from.randomFile("log.txt", 1_200_000)
        disk.afterFirstRead = { source.appendBytes(byteArrayOf(1, 2, 3)) }
        val outcome = run(TransferType.MOVE, source)
        assertThat(outcome.error).isEqualTo(ErrorKind.SOURCE_CHANGED)
        assertThat(source.exists()).isTrue()
        assertThat(to.names()).isEmpty()
    }

    @Test fun `folder cannot go into itself or a descendant`() {
        from.randomFile("a/b/file", 5)
        for (target in listOf(File(from, "a"), File(from, "a/b"))) {
            for (type in listOf(TransferType.COPY, TransferType.MOVE)) {
                val outcome = run(type, File(from, "a"), target = target)
                assertThat(outcome.error).isEqualTo(ErrorKind.INVALID_DESTINATION)
            }
        }
        assertThat(File(from, "a/b").names()).containsExactly("file")
    }

    @Test fun `copying into the same folder makes a numbered duplicate`() {
        val source = from.randomFile("Video.mp4", 50)
        run(TransferType.COPY, source, target = from)
        journal.items.clear()
        run(TransferType.COPY, source, target = from)
        assertThat(from.names()).containsExactly("Video (1).mp4", "Video (2).mp4", "Video.mp4")
    }

    @Test fun `conflict actions`() {
        val source = from.randomFile("a.txt", 20, seed = 1)
        val existing = to.randomFile("a.txt", 30, seed = 2)
        val old = existing.readBytes()

        run(TransferType.COPY, source, control = TransferControl { ConflictDecision(ConflictAction.SKIP) })
        assertThat(existing.readBytes()).isEqualTo(old)

        journal.items.clear()
        run(TransferType.COPY, source, control = TransferControl { ConflictDecision(ConflictAction.KEEP_BOTH) })
        assertThat(to.names()).containsExactly("a (1).txt", "a.txt")

        journal.items.clear()
        run(TransferType.COPY, source, control = TransferControl { ConflictDecision(ConflictAction.RENAME, "new.txt") })
        assertThat(File(to, "new.txt").length()).isEqualTo(20)

        journal.items.clear()
        run(TransferType.COPY, source, control = TransferControl { ConflictDecision(ConflictAction.REPLACE) })
        assertThat(existing.readBytes()).isEqualTo(source.readBytes())
        assertNoTemporaryFiles()
    }

    @Test fun `apply to all asks once`() {
        repeat(3) {
            from.randomFile("f$it", 10, seed = it)
            to.randomFile("f$it", 11, seed = 9)
        }
        var asked = 0
        val control = TransferControl { asked++; ConflictDecision(ConflictAction.KEEP_BOTH, applyToAll = true) }
        val outcome = run(TransferType.COPY, *from.listFiles()!!.sorted().toTypedArray(), control = control)
        assertThat(asked).isEqualTo(1)
        assertThat(outcome.state).isEqualTo(JobState.COMPLETED)
        assertThat(to.names()).hasSize(6)
    }

    @Test fun `failed replace keeps the existing file`() {
        val source = from.randomFile("doc.pdf", 900_000, seed = 1)
        val existing = to.randomFile("doc.pdf", 100, seed = 2)
        val old = existing.readBytes()
        disk.failWritesUnder = to
        disk.failAfterBytes = 100_000
        val outcome = run(TransferType.COPY, source, policy = ConflictPolicy.REPLACE)
        assertThat(outcome.error).isEqualTo(ErrorKind.STORAGE_FULL)
        assertThat(existing.readBytes()).isEqualTo(old)
        assertThat(to.names()).containsExactly("doc.pdf")
    }

    @Test fun `moving a merged folder keeps skipped files at the source`() {
        from.randomFile("d/same.txt", 5, seed = 1)
        from.randomFile("d/new.txt", 6)
        to.randomFile("d/same.txt", 7, seed = 2)
        val control = TransferControl { ConflictDecision(if (it.incoming.isDirectory) ConflictAction.REPLACE else ConflictAction.SKIP) }
        run(TransferType.MOVE, File(from, "d"), control = control)
        assertThat(File(from, "d").names()).containsExactly("same.txt")
        assertThat(File(to, "d").names()).containsExactly("new.txt", "same.txt")
        assertThat(File(to, "d/same.txt").length()).isEqualTo(7)
    }

    @Test fun `cancelling removes the partial file and keeps the source`() = runBlocking {
        val source = from.randomFile("x.bin", 6_000_000)
        val control = TransferControl()
        val job = async(Dispatchers.IO) {
            engine().run(TransferRequest(1, TransferType.MOVE, listOf(source.ref), to.ref), control) { if (it.currentBytes > 0) control.pause() }
        }
        while (!control.isPaused) delay(5)
        assertThat(to.names().single()).startsWith(".phonedrawer-")
        job.cancel(CancellationException("user"))
        job.join()
        assertThat(to.names()).isEmpty()
        assertThat(source.length()).isEqualTo(6_000_000)
    }

    @Test fun `pause and resume completes`() = runBlocking {
        val source = from.randomFile("x.bin", 3_000_000)
        val control = TransferControl()
        var paused = false
        val job = async(Dispatchers.IO) {
            engine().run(TransferRequest(1, TransferType.COPY, listOf(source.ref), to.ref), control) {
                if (!paused && it.currentBytes > 0) { paused = true; control.pause() }
            }
        }
        while (!control.isPaused) delay(5)
        control.resume()
        assertThat(job.await().state).isEqualTo(JobState.COMPLETED)
        assertThat(File(to, "x.bin").readBytes()).isEqualTo(source.readBytes())
    }

    // --- process death: the journal and the files on disk are all that survives ---------------------

    private fun partialOf(source: File) = File(to, ".phonedrawer-1-${TransferEngine.id(source.path)}.part")

    @Test fun `continues a partial file after the process was killed`() {
        val source = from.randomFile("movie.mkv", 2_500_000)
        partialOf(source).writeBytes(source.readBytes().copyOf(1_111_111))
        journal.items[source.path] = TransferItem(source.path, source.name, ItemState.COPYING, to.path, source.name, null, source.length(), source.lastModified())
        assertThat(run(TransferType.COPY, source).state).isEqualTo(JobState.COMPLETED)
        assertThat(File(to, "movie.mkv").readBytes()).isEqualTo(source.readBytes())
        assertNoTemporaryFiles()
    }

    @Test fun `damaged partial file is rejected and the next attempt starts over`() {
        val source = from.randomFile("movie.mkv", 2_500_000)
        partialOf(source).writeBytes(ByteArray(1_000_000))
        journal.items[source.path] = TransferItem(source.path, source.name, ItemState.COPYING, to.path, source.name, null, source.length(), source.lastModified())
        assertThat(run(TransferType.MOVE, source, verify = false).error).isEqualTo(ErrorKind.VERIFICATION_FAILED)
        assertThat(source.exists()).isTrue()
        assertThat(run(TransferType.MOVE, source).state).isEqualTo(JobState.COMPLETED)
        assertThat(source.exists()).isFalse()
    }

    @Test fun `killed between commit and source deletion`() {
        val source = from.randomFile("a.bin", 40_000)
        val copy = File(to, "a.bin").apply { writeBytes(source.readBytes()) }
        journal.items[source.path] = TransferItem(source.path, source.name, ItemState.COMMITTED, to.path, "a.bin", copy.path, source.length(), source.lastModified())
        assertThat(run(TransferType.MOVE, source).state).isEqualTo(JobState.COMPLETED)
        assertThat(source.exists()).isFalse()
        assertThat(to.names()).containsExactly("a.bin")
    }

    @Test fun `killed while replacing brings the old file back before anything else`() {
        val source = from.randomFile("a.bin", 40_000, seed = 1)
        val old = Files.createFile(File(to, ".phonedrawer-1-${TransferEngine.id(source.path)}.bak").toPath()).toFile()
        old.writeText("previous version")
        journal.items[source.path] = TransferItem(source.path, source.name, ItemState.COPYING, to.path, "a.bin", null, source.length(), source.lastModified())
        run(TransferType.COPY, source, control = TransferControl { ConflictDecision(ConflictAction.SKIP) })
        assertThat(File(to, "a.bin").readText()).isEqualTo("previous version")
        assertNoTemporaryFiles()
    }

    @Test fun `retry copies only what is missing`() {
        val files = (1..4).map { from.randomFile("d/$it.bin", 300_000 + it) }
        disk.failWritesUnder = File(to, "d")
        disk.failAfterBytes = 300_002
        assertThat(run(TransferType.COPY, File(from, "d")).error).isEqualTo(ErrorKind.STORAGE_FULL)
        disk.failWritesUnder = null
        val outcome = run(TransferType.COPY, File(from, "d"))
        assertThat(outcome.state).isEqualTo(JobState.COMPLETED)
        assertThat(File(to, "d").names()).isEqualTo(files.map { it.name })
        assertThat(outcome.progress.doneFiles).isEqualTo(4)
    }

    @Test fun `links to folders are not followed`() {
        from.randomFile("d/file", 5)
        Files.createSymbolicLink(File(from, "d/loop").toPath(), from.toPath())
        val outcome = run(TransferType.COPY, File(from, "d"))
        assertThat(outcome.state).isEqualTo(JobState.PARTIAL)
        assertThat(File(to, "d").names()).containsExactly("file")
    }

    @Test fun `file larger than memory buffers streams through`() {
        val source = File(from, "sparse.bin")
        java.io.RandomAccessFile(source, "rw").use { it.setLength(300L * 1024 * 1024) }
        val before = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        assertThat(run(TransferType.COPY, source).state).isEqualTo(JobState.COMPLETED)
        val after = Runtime.getRuntime().let { System.gc(); it.totalMemory() - it.freeMemory() }
        assertThat(File(to, "sparse.bin").length()).isEqualTo(300L * 1024 * 1024)
        assertThat(after - before).isLessThan(64L * 1024 * 1024)
    }

    @Test fun `job state machine`() {
        assertThat(JobState.COMPLETED.canBecome(JobState.RUNNING)).isFalse()
        assertThat(JobState.QUEUED.canBecome(JobState.COMPLETED)).isFalse()
        assertThat(JobState.RUNNING.canBecome(JobState.PAUSED)).isTrue()
        assertThat(JobState.INTERRUPTED.canBecome(JobState.QUEUED)).isTrue()
        for (state in JobState.entries) assertThat(state.canRetry && !state.canBecome(JobState.QUEUED)).isFalse()
    }

    @Test fun `gateway refuses to create over existing files`() {
        from.randomFile("a", 1)
        val e = assertThrows(StorageException::class.java) { gateway.createFile(from.ref, "a") }
        assertThat(e.kind).isEqualTo(ErrorKind.ALREADY_EXISTS)
        assertThat(assertThrows(StorageException::class.java) { gateway.createFile(from.ref, "../a") }.kind).isEqualTo(ErrorKind.INVALID_NAME)
    }
}
