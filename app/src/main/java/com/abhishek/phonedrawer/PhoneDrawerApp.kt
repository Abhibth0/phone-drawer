package com.abhishek.phonedrawer

import android.app.Application
import android.os.Build
import android.webkit.MimeTypeMap
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.abhishek.phonedrawer.core.common.AppScope
import com.abhishek.phonedrawer.core.common.Diagnostics
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.MimeTypes
import com.abhishek.phonedrawer.core.media.ThumbnailCache
import com.abhishek.phonedrawer.core.media.ThumbnailFetcher
import com.abhishek.phonedrawer.data.automation.AutomationRepository
import com.abhishek.phonedrawer.data.search.IndexWorker
import com.abhishek.phonedrawer.data.trash.TrashRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class PhoneDrawerApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    @Inject lateinit var workers: HiltWorkerFactory
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var thumbnails: ThumbnailCache
    @Inject lateinit var trash: TrashRepository
    @Inject lateinit var automation: AutomationRepository
    @Inject @AppScope lateinit var scope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workers).build()

    override fun onCreate() {
        super.onCreate()
        Diagnostics.start(noBackupFilesDir)
        MimeTypes.platformLookup = { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
        scope.launch {
            settings.settings.map { it.sizeUnits to it.thumbnailCacheMb }.distinctUntilChanged().collect { (units, cacheMb) ->
                Formats.units = units
                thumbnails.maxBytes = cacheMb * 1024L * 1024
            }
        }
        scope.launch {
            settings.loaded.filterNotNull().distinctUntilChanged { a, b -> a.backgroundScans == b.backgroundScans && a.scanOnlyWhenCharging == b.scanOnlyWhenCharging }
                .collect { IndexWorker.schedule(this@PhoneDrawerApp, it) }
        }
        scope.launch {
            settings.loaded.filterNotNull().map { it.automationPaused }.distinctUntilChanged().collect { automation.schedule() }
        }
        scope.launch {
            // Housekeeping waits until the first screen is up.
            delay(5_000)
            runCatching { trash.purgeExpired() }
            runCatching { thumbnails.trim() }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(ThumbnailFetcher.Factory(this@PhoneDrawerApp, thumbnails))
            add(ThumbnailFetcher.RequestKeyer())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) add(AnimatedImageDecoder.Factory()) else add(GifDecoder.Factory())
            add(SvgDecoder.Factory())
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
        .diskCache(null)
        .crossfade(120)
        .build()
}
