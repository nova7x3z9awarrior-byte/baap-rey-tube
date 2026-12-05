package com.aistudio.newtube

import android.app.Application
import android.content.ComponentCallbacks2
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.aistudio.newtube.di.AppContainer

class NewTubeApplication : Application(), ImageLoaderFactory {

    lateinit var appContainer: AppContainer
        private set

    @Volatile
    private var sharedImageLoader: ImageLoader? = null

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::appContainer.isInitialized) {
            appContainer.onTrimMemory(level)
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE) {
            sharedImageLoader?.memoryCache?.clear()
        }
    }

    override fun newImageLoader(): ImageLoader {
        sharedImageLoader?.let { return it }
        return ImageLoader.Builder(this)
            .okHttpClient(appContainer.downloader.okHttpClient)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(120L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
            .also { sharedImageLoader = it }
    }
}
