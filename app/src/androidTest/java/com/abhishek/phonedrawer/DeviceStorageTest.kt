package com.abhishek.phonedrawer

import android.graphics.Color
import android.os.Build
import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.core.security.KeystoreDeviceKey
import com.abhishek.phonedrawer.core.security.VaultCrypto
import com.abhishek.phonedrawer.core.transfer.ArchiveOptions
import com.abhishek.phonedrawer.core.transfer.ConflictAction
import com.abhishek.phonedrawer.core.transfer.ConflictDecision
import com.abhishek.phonedrawer.core.transfer.ConflictPolicy
import com.abhishek.phonedrawer.core.transfer.JobState
import com.abhishek.phonedrawer.core.transfer.TransferType
import com.abhishek.phonedrawer.data.vault.VaultStore
import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random

/** The same operations a user performs, on the phone's real shared storage. */
@RunWith(AndroidJUnit4::class)
class DeviceStorageTest {
    private val app get() = DeviceSupport.app
    private lateinit var root: File

    @Before fun setUp() {
        DeviceSupport.grantStorage()
        root = DeviceSupport.freshFolder()
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun file(path: String, size: Int = 1_000, seed: Int = size) = File(root, path).apply { parentFile!!.mkdirs(); writeBytes(Random(seed).nextBytes(size)) }
    private fun node(file: File): FileNode = app.gateway().requireNode(StorageRef.Local(file.path))
    private fun ref(file: File) = StorageRef.Local(file.path)

    private suspend fun transfer(type: TransferType, sources: List<File>, target: File?, policy: ConflictPolicy = ConflictPolicy.KEEP_BOTH, archive: ArchiveOptions? = null, password: String? = null): JobState {
        val id = app.transfers().enqueue(type, sources.map(::node), target?.let(::ref), policy, archive, password?.toCharArray())
        return withTimeout(60_000) { JobState.valueOf(app.transfers().await(id)!!.state) }
    }

    @Test fun copyMoveAndDelete() = runBlocking {
        val a = file("from/a.bin", 3_000_000)
        val bytes = a.readBytes()
        val target = File(root, "to").apply { mkdirs() }
        assertThat(transfer(TransferType.COPY, listOf(a), target)).isEqualTo(JobState.COMPLETED)
        assertThat(File(target, "a.bin").readBytes()).isEqualTo(bytes)
        assertThat(transfer(TransferType.MOVE, listOf(a), target)).isEqualTo(JobState.COMPLETED)
        assertThat(a.exists()).isFalse()
        assertThat(target.list()!!.sorted()).containsExactly("a (1).bin", "a.bin")
        assertThat(transfer(TransferType.DELETE, listOf(target), null)).isEqualTo(JobState.COMPLETED)
        assertThat(target.exists()).isFalse()
    }

    @Test fun customizedFolderKeepsItsLookWhenRenamedAndMoved() = runBlocking {
        val folder = File(root, "Holiday_%_2026").apply { mkdirs() }
        val sub = File(folder, "Day 1").apply { mkdirs() }
        app.library().setFolderStyle(listOf(ref(folder), ref(sub)), Color.RED, "STAR")
        app.operations().rename(node(folder), "Goa")
        val styles = app.libraryDao().folderStylesNow().associateBy { it.key }
        assertThat(styles[File(root, "Goa").path]?.symbol).isEqualTo("STAR")
        assertThat(styles[File(root, "Goa/Day 1").path]?.color).isEqualTo(Color.RED)
        assertThat(styles).doesNotContainKey(folder.path)
        val target = File(root, "archive").apply { mkdirs() }
        transfer(TransferType.MOVE, listOf(File(root, "Goa")), target)
        assertThat(app.libraryDao().folderStylesNow().map { it.key }).contains(File(target, "Goa/Day 1").path)
        app.library().setFolderStyle(listOf(ref(File(target, "Goa")), ref(File(target, "Goa/Day 1"))), null, null)
    }

    @Test fun styleIsFoundAgainAfterAnotherAppRenamedTheFolder() = runBlocking {
        val folder = File(root, "before").apply { mkdirs() }
        app.library().setFolderStyle(listOf(ref(folder)), Color.GREEN, null)
        assertThat(folder.renameTo(File(root, "after"))).isTrue()
        app.library().reconcileStyles(app.gateway().listAll(ref(root)))
        val keys = app.libraryDao().folderStylesNow().map { it.key }
        app.library().setFolderStyle(listOf(ref(folder), ref(File(root, "after"))), null, null)
        assertThat(keys).contains(File(root, "after").path)
    }

    @Test fun trashRestoresAndDetectsConflicts() = runBlocking {
        val original = file("doc.txt", 500, seed = 1)
        val bytes = original.readBytes()
        assertThat(transfer(TransferType.TRASH, listOf(original), null)).isEqualTo(JobState.COMPLETED)
        assertThat(original.exists()).isFalse()
        val entry = app.trash().entries.first().first { it.originalPath == original.path }
        assertThat(app.trash().conflictFor(entry)).isNull()
        original.writeText("something new")
        assertThat(app.trash().conflictFor(entry)?.name).isEqualTo("doc.txt")
        // Without a decision nothing is overwritten.
        assertThat(app.trash().restore(entry, null, null)).isNull()
        val restored = app.trash().restore(entry, null, ConflictDecision(ConflictAction.KEEP_BOTH))
        assertThat(File(restored!!.key).readBytes()).isEqualTo(bytes)
        assertThat(original.readText()).isEqualTo("something new")
    }

    @Test fun zipRoundTripWithPassword() = runBlocking {
        val folder = File(root, "src")
        file("src/one.txt", 5_000)
        file("src/हिंदी/two.bin", 200_000)
        assertThat(transfer(TransferType.COMPRESS, listOf(folder), root, archive = ArchiveOptions(name = "a.zip"), password = "pass word")).isEqualTo(JobState.COMPLETED)
        val zip = File(root, "a.zip")
        val out = File(root, "out").apply { mkdirs() }
        assertThat(transfer(TransferType.EXTRACT, listOf(zip), out, archive = ArchiveOptions(), password = "wrong")).isEqualTo(JobState.FAILED)
        assertThat(transfer(TransferType.EXTRACT, listOf(zip), out, archive = ArchiveOptions(), password = "pass word")).isEqualTo(JobState.COMPLETED)
        assertThat(File(out, "src/हिंदी/two.bin").readBytes()).isEqualTo(File(root, "src/हिंदी/two.bin").readBytes())
    }

    @Test fun restrictedFoldersAreExplained() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        val data = File(Environment.getExternalStorageDirectory(), "Android/data")
        val result = runCatching { app.gateway().listAll(ref(data)) }
        // Some manufacturers return an empty list instead of an error; neither may crash.
        result.exceptionOrNull()?.let { assertThat((it as StorageException).kind).isAnyOf(ErrorKind.RESTRICTED_LOCATION, ErrorKind.PERMISSION_DENIED) }
    }

    @Test fun newFilesReachTheMediaDatabaseAndTheIndex() = runBlocking {
        val created = file("report-${System.nanoTime()}.pdf", 4_000)
        app.index().addTree(created.path)
        android.media.MediaScannerConnection.scanFile(DeviceSupport.context, arrayOf(created.path), null, null)
        withTimeout(20_000) { while (app.media().page(QuickCategory.PDF, 0, 50).none { it.key == created.path }) delay(250) }
        assertThat(app.media().page(QuickCategory.RECENT, 0, 20).map { it.key }).contains(created.path)
    }

    @Test fun volumesReportRealNumbers() {
        val internal = app.volumes().load().first()
        assertThat(internal.totalBytes!!).isGreaterThan(1_000_000_000)
        assertThat(internal.freeBytes!!).isIn(Range.closed(0L, internal.totalBytes!!))
        assertThat(app.volumes().rootOf(root.path)).isEqualTo(Environment.getExternalStorageDirectory().path)
    }

    @Test fun keystoreProtectsTheVaultKey() {
        val key = KeystoreDeviceKey()
        val crypto = VaultCrypto(key, iterations = 5_000)
        val created = crypto.create("739164".toCharArray(), "pin")
        assertThat(crypto.unlock(created.header, "739164".toCharArray())).isEqualTo(created.masterKey)
        assertThrows(StorageException::class.java) { crypto.unlock(created.header, "739165".toCharArray()) }
        val dir = File(DeviceSupport.context.cacheDir, "vault-test")
        try {
            val store = VaultStore(dir, created.masterKey)
            val bytes = Random(8).nextBytes(2_300_000)
            val item = store.add("a.bin", 1, null, bytes.size.toLong(), bytes.inputStream())
            assertThat(VaultStore(dir, created.masterKey).open(item).use { it.readBytes() }).isEqualTo(bytes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun noNetworkPermissionIsRequested() {
        val info = DeviceSupport.context.packageManager.getPackageInfo(DeviceSupport.context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
        assertThat(info.requestedPermissions!!.toList()).containsNoneOf("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE", "android.permission.ACCESS_WIFI_STATE")
    }
}
