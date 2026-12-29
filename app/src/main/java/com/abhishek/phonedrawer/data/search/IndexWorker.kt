package com.abhishek.phonedrawer.data.search

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.abhishek.phonedrawer.core.database.LibraryDao
import com.abhishek.phonedrawer.core.database.StorageSnapshotEntity
import com.abhishek.phonedrawer.core.datastore.AppSettings
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.core.filesystem.VolumeType
import com.abhishek.phonedrawer.data.trash.TrashRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Twice a day at most: reconcile the index, record storage use, empty expired trash. */
@HiltWorker
class IndexWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val index: IndexRepository,
    private val volumes: VolumeRepository,
    private val library: LibraryDao,
    private val trash: TrashRepository,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        saveSnapshot(volumes, library)
        runCatching { trash.purgeExpired() }
        index.rebuild()
        return Result.success()
    }

    companion object {
        private const val NAME = "maintenance"

        fun schedule(context: Context, settings: AppSettings) {
            val manager = WorkManager.getInstance(context)
            if (!settings.backgroundScans) {
                manager.cancelUniqueWork(NAME)
                return
            }
            val constraints = Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresCharging(settings.scanOnlyWhenCharging).build()
            val request = PeriodicWorkRequestBuilder<IndexWorker>(12, TimeUnit.HOURS).setInitialDelay(1, TimeUnit.HOURS).setConstraints(constraints).build()
            manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        suspend fun saveSnapshot(volumes: VolumeRepository, library: LibraryDao) {
            val internal = volumes.load().firstOrNull { it.type == VolumeType.INTERNAL } ?: return
            library.saveSnapshot(StorageSnapshotEntity(LocalDate.now().toEpochDay(), internal.usedBytes ?: return, internal.totalBytes ?: return))
        }
    }
}
