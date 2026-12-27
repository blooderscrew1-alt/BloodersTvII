package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Global Coil configuration tuned for low-end devices: no crossfade animation,
 * a smaller memory cache and a bounded disk cache so poster scrolling does not
 * repeatedly hit the network or trigger large animated transitions.
 */
class BloodersApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        // NovaTV connectors need SharedPreferences + bundled assets ready before
        // any screen asks for a catalog.
        com.example.data.novatv.Novatv.init(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .crossfade(false)
            .allowHardware(true)
            .respectCacheHeaders(false)
            // Magis reparte sus pósters entre hosts que a veces no responden:
            // cortamos la conexión pronto para que una portada caída no deje
            // la tarjeta cargando durante 10 s.
            .callFactory {
                OkHttpClient.Builder()
                    .connectTimeout(4, TimeUnit.SECONDS)
                    .readTimeout(8, TimeUnit.SECONDS)
                    .writeTimeout(8, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .build()
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(128L * 1024L * 1024L)
                    .build()
            }
            .build()
}
