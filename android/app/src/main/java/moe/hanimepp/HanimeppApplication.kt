package moe.hanimepp

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache

class HanimeppApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        NativeApi.initialize(this)
        val preferences = getSharedPreferences("hanimepp_preferences", MODE_PRIVATE)
        DebugLog.enabled = preferences.getBoolean("debug_logs", false)
        NativeBridge.setCustomHeaders(CustomHeadersStore(this).loadMap())
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("hanimepp-images"))
                    .maxSizeBytes(256L * 1024L * 1024L)
                    .build()
            }
            .crossfade(180)
            .build()
    }
}
