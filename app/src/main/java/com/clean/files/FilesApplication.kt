package com.clean.files

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache

import android.app.Activity
import android.os.Bundle

/**
 * FilesApplication: Optimized for mid-range (8GB RAM) devices.
 * Configured for liquid-smooth 60/90/120 FPS scrolling with zero lag:
 * - 25% memory cache pool
 * - Hardware bitmaps enabled for zero-copy GPU rendering
 * - Bounded disk cache
 * - Foreground activity tracking for background service & pause timer lifecycle
 */
class FilesApplication : Application(), ImageLoaderFactory {

    companion object {
        var appContext: Context? = null
            private set
        var isAppInForeground: Boolean = false
            private set
        private var foregroundActivityCount = 0

        interface AppForegroundListener {
            fun onAppForegroundChanged(isInForeground: Boolean)
        }

        private val listeners = mutableListOf<AppForegroundListener>()

        fun addForegroundListener(listener: AppForegroundListener) {
            if (!listeners.contains(listener)) {
                listeners.add(listener)
                listener.onAppForegroundChanged(isAppInForeground)
            }
        }

        fun removeForegroundListener(listener: AppForegroundListener) {
            listeners.remove(listener)
        }

        private fun notifyForegroundChanged(isInForeground: Boolean) {
            for (listener in listeners.toList()) {
                listener.onAppForegroundChanged(isInForeground)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            android.util.Log.e("CleanFiles", "Uncaught exception on thread ${thread.name}: ${throwable.message}", throwable)
            defaultHandler?.uncaughtException(thread, throwable)
        }

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                foregroundActivityCount++
                val wasForeground = isAppInForeground
                isAppInForeground = foregroundActivityCount > 0
                if (!wasForeground && isAppInForeground) {
                    notifyForegroundChanged(true)
                }
            }

            override fun onActivityStopped(activity: Activity) {
                foregroundActivityCount = (foregroundActivityCount - 1).coerceAtLeast(0)
                val wasForeground = isAppInForeground
                isAppInForeground = foregroundActivityCount > 0
                if (wasForeground && !isAppInForeground) {
                    notifyForegroundChanged(false)
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .bitmapConfig(Bitmap.Config.RGB_565) // 50% less RAM per thumbnail than ARGB_8888
            .allowHardware(true) // Direct GPU memory rendering with zero CPU-to-GPU overhead
            .allowRgb565(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.30) // 30% RAM cache: keeps thousands of thumbnails in fast RAM
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("media_thumbnails_v4"))
                    .maxSizeBytes(300L * 1024 * 1024) // 300MB persistent disk cache
                    .build()
            }
            .components {
                add(com.clean.files.core.utils.VideoThumbnailFetcher.Factory(this@FilesApplication))
            }
            .respectCacheHeaders(false)
            .crossfade(false) // Zero transition delay for instant 60/90/120 FPS scrolling
            .build()
    }
}
