package com.abhishek.phonedrawer

import com.abhishek.phonedrawer.core.archive.ArchiveEngine
import com.abhishek.phonedrawer.core.database.LibraryDao
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.core.permissions.StorageAccess
import com.abhishek.phonedrawer.data.files.FileOperations
import com.abhishek.phonedrawer.data.files.LibraryRepository
import com.abhishek.phonedrawer.data.media.MediaRepository
import com.abhishek.phonedrawer.data.search.IndexRepository
import com.abhishek.phonedrawer.data.transfer.TransferManager
import com.abhishek.phonedrawer.data.trash.TrashRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Debug builds only: lets instrumented tests reach the app's real singletons. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TestAccess {
    fun transfers(): TransferManager
    fun trash(): TrashRepository
    fun operations(): FileOperations
    fun library(): LibraryRepository
    fun libraryDao(): LibraryDao
    fun gateway(): StorageGateway
    fun archives(): ArchiveEngine
    fun volumes(): VolumeRepository
    fun media(): MediaRepository
    fun index(): IndexRepository
    fun settings(): SettingsRepository
    fun access(): StorageAccess
}
