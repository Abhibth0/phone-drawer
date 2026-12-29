package com.abhishek.phonedrawer.core.di

import android.content.Context
import com.abhishek.phonedrawer.core.archive.ArchiveEngine
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.AppScope
import com.abhishek.phonedrawer.core.common.appScope
import com.abhishek.phonedrawer.core.filesystem.DocumentStorageProvider
import com.abhishek.phonedrawer.core.filesystem.LocalStorageProvider
import com.abhishek.phonedrawer.core.filesystem.MediaStorageProvider
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.core.media.ThumbnailCache
import com.abhishek.phonedrawer.data.trash.TrashStore
import com.abhishek.phonedrawer.domain.tools.FileTools
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun dispatchers() = AppDispatchers()

    @Provides @Singleton @AppScope
    fun scope(dispatchers: AppDispatchers): CoroutineScope = appScope(dispatchers)

    @Provides @Singleton
    fun gateway(@ApplicationContext context: Context) = StorageGateway(
        listOf(LocalStorageProvider(), DocumentStorageProvider(context), MediaStorageProvider(context)),
    )

    @Provides @Singleton
    fun archives(gateway: StorageGateway) = ArchiveEngine(gateway)

    @Provides @Singleton
    fun tools(gateway: StorageGateway) = FileTools(gateway)

    @Provides @Singleton
    fun thumbnails(@ApplicationContext context: Context) = ThumbnailCache(File(context.cacheDir, "thumbnails"))

    @Provides @Singleton
    fun trashStore(gateway: StorageGateway, volumes: VolumeRepository) = TrashStore(gateway, volumes::rootOf)
}
