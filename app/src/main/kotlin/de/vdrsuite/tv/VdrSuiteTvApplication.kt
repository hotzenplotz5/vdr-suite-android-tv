package de.vdrsuite.tv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dagger.hilt.android.HiltAndroidApp
import de.vdrsuite.tv.core.domain.repository.ServerConfigRepository
import de.vdrsuite.tv.core.security.DeviceVault
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
class VdrSuiteTvApplication : Application(), SingletonImageLoader.Factory {

    @Inject
    lateinit var deviceVault: DeviceVault

    @Inject
    lateinit var serverConfigRepository: ServerConfigRepository

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val imageOkHttp = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val req = chain.request()
                val origin = runCatching {
                    val raw = runBlocking { serverConfigRepository.getServerBaseUrl() } ?: return@runCatching null
                    val uri = URI(raw)
                    val defaultPort = if (uri.scheme.equals("https", true)) 443 else 80
                    "${uri.scheme?.lowercase()}://${uri.host?.lowercase()}:${if (uri.port > 0) uri.port else defaultPort}"
                }.getOrNull()

                val reqOrigin = "${req.url.scheme.lowercase()}://${req.url.host.lowercase()}:${req.url.port}"
                val builder = req.newBuilder()
                // Only attach VDR-Suite Device auth to our exact configured server origin.
                // Always reads the live vault/config state so server switches or re-pairing take effect immediately.
                if (origin != null && origin == reqOrigin) {
                    val auth = runCatching {
                        runBlocking { deviceVault.read().getOrNull()?.toAuthorizationHeaderValue() }
                    }.getOrNull()
                    if (auth != null) {
                        builder.header("Authorization", auth)
                    }
                }
                chain.proceed(builder.build())
            }
            .build()

        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { imageOkHttp }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("vdr_suite_image_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L)
                    .build()
            }
            .crossfade(180)
            .build()
    }
}
