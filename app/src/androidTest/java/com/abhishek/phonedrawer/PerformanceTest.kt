package com.abhishek.phonedrawer

import android.app.Instrumentation
import android.os.Bundle
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.abhishek.phonedrawer.core.database.AppDatabase
import com.abhishek.phonedrawer.core.database.IndexedFileEntity
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.core.transfer.JobState
import com.abhishek.phonedrawer.core.transfer.TransferType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random
import kotlin.system.measureTimeMillis

/** Prints measured times with the prefix PDPERF; limits are generous and only catch regressions. */
@RunWith(AndroidJUnit4::class)
class PerformanceTest {
    private lateinit var root: File

    /** Shown in the instrumentation output; some phones drop log lines. */
    private fun report(text: String) = InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply { putString(Instrumentation.REPORT_KEY_STREAMRESULT, "\nPDPERF $text\n") })

    @Before fun setUp() {
        DeviceSupport.grantStorage()
        root = DeviceSupport.freshFolder()
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    @Test fun searchIn100kFiles() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(DeviceSupport.context, AppDatabase::class.java).build()
        val insert = measureTimeMillis {
            (0 until 100_000).chunked(1_000).forEach { chunk ->
                db.search().putFiles(chunk.map { IndexedFileEntity("/s/d${it % 500}/file number $it.jpg", "/s/d${it % 500}", "file number $it.jpg", "jpg", "IMAGE", it.toLong(), it.toLong(), false, false, 1) })
            }
        }
        var hits = 0
        val times = List(10) { i -> measureTimeMillis { hits = db.search().query(androidx.sqlite.db.SimpleSQLiteQuery("SELECT * FROM indexed_files WHERE name LIKE ? AND hidden = 0 ORDER BY modified DESC LIMIT 2000", arrayOf("%er 77$i%"))).size } }
        db.close()
        report("index insert 100k rows: $insert ms; name search median: ${times.sorted()[5]} ms, max ${times.max()} ms, last hits $hits")
        assertThat(times.sorted()[5]).isLessThan(500)
    }

    /** Android itself needs about 15 ms to create each file, hence the moderate number. */
    @Test fun listLargeFolder() {
        val create = measureTimeMillis { repeat(FILES) { File(root, "file_$it.txt").createNewFile() } }
        var first = 0L
        val start = System.nanoTime()
        DeviceSupport.app.gateway().list(StorageRef.Local(root.path)) { if (first == 0L) first = System.nanoTime() - start }
        val all = (System.nanoTime() - start) / 1_000_000
        report("list $FILES files: first batch after ${first / 1_000_000} ms, complete after $all ms (creating them took $create ms)")
        assertThat(all).isLessThan(10_000)
    }

    @Test fun rebuildTheIndexOfThisPhone() = runBlocking<Unit> {
        val time = measureTimeMillis { assertThat(DeviceSupport.app.index().rebuild()).isTrue() }
        report("full index of this phone: ${DeviceSupport.app.index().status.value.scanned} items in $time ms")
    }

    @Test fun verifiedCopyOf512Megabytes() = runBlocking<Unit> {
        val source = File(root, "large.bin")
        val block = Random(1).nextBytes(1 shl 20)
        val write = measureTimeMillis { source.outputStream().use { out -> repeat(512) { block[0] = it.toByte(); out.write(block) } } }
        val target = File(root, "target").apply { mkdirs() }
        val runtime = Runtime.getRuntime()
        System.gc()
        val before = runtime.totalMemory() - runtime.freeMemory()
        val time = measureTimeMillis {
            val id = DeviceSupport.app.transfers().enqueue(TransferType.COPY, listOf(DeviceSupport.app.gateway().requireNode(StorageRef.Local(source.path))), StorageRef.Local(target.path))
            assertThat(JobState.valueOf(DeviceSupport.app.transfers().await(id)!!.state)).isEqualTo(JobState.COMPLETED)
        }
        val after = runtime.totalMemory() - runtime.freeMemory()
        report("copy 512 MiB with SHA-256 verification: $time ms (${512 * 1000L / time} MiB/s), heap change ${(after - before) / 1_048_576} MiB; plain write of the source took $write ms")
        assertThat(File(target, "large.bin").length()).isEqualTo(512L shl 20)
        assertThat(DeviceSupport.app.gateway().listAll(StorageRef.Local(target.path))).hasSize(1)
    }

    private companion object {
        const val FILES = 1_500
    }
}
