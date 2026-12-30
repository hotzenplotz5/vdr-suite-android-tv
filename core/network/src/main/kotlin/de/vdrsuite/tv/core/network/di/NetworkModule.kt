package de.vdrsuite.tv.core.network.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import de.vdrsuite.tv.core.domain.repository.BackendsRepository
import de.vdrsuite.tv.core.domain.repository.ChannelsRepository
import de.vdrsuite.tv.core.domain.repository.DevicePairingRepository
import de.vdrsuite.tv.core.domain.repository.EpgRepository
import de.vdrsuite.tv.core.domain.repository.PlaybackSessionRepository
import de.vdrsuite.tv.core.domain.repository.PublicV1DiscoveryRepository
import de.vdrsuite.tv.core.domain.repository.RecordingsRepository
import de.vdrsuite.tv.core.domain.repository.TimersRepository
import de.vdrsuite.tv.core.network.api.PublicV1Api
import de.vdrsuite.tv.core.network.repository.BackendsRepositoryImpl
import de.vdrsuite.tv.core.network.repository.ChannelsRepositoryImpl
import de.vdrsuite.tv.core.network.repository.DevicePairingRepositoryImpl
import de.vdrsuite.tv.core.network.repository.EpgRepositoryImpl
import de.vdrsuite.tv.core.network.repository.PlaybackSessionRepositoryImpl
import de.vdrsuite.tv.core.network.repository.PublicV1DiscoveryRepositoryImpl
import de.vdrsuite.tv.core.network.repository.RecordingsRepositoryImpl
import de.vdrsuite.tv.core.network.repository.TimersRepositoryImpl
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkProvideModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    /**
     * Control-plane OkHttpClient:
     * - Never follows redirects silently (prevents leaking Device credentials / pairing tokens across origins).
     * - Never retries failed non-idempotent POSTs on connection errors (critical for one-time credential issuance!).
     * - Respects Android's `network_security_config.xml` (never weakens TLS verification).
     */
    @Provides
    @Singleton
    fun provideControlPlaneOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    @Provides
    @Singleton
    fun providePublicV1Api(
        okHttpClient: OkHttpClient,
        json: Json,
    ): PublicV1Api = Retrofit.Builder()
        .baseUrl("https://placeholder.invalid/")
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json; charset=UTF-8".toMediaType()))
        .build()
        .create(PublicV1Api::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class NetworkBindModule {

    @Binds
    @Singleton
    abstract fun bindDiscoveryRepository(
        impl: PublicV1DiscoveryRepositoryImpl,
    ): PublicV1DiscoveryRepository

    @Binds
    @Singleton
    abstract fun bindDevicePairingRepository(
        impl: DevicePairingRepositoryImpl,
    ): DevicePairingRepository

    @Binds
    @Singleton
    abstract fun bindBackendsRepository(
        impl: BackendsRepositoryImpl,
    ): BackendsRepository

    @Binds
    @Singleton
    abstract fun bindChannelsRepository(
        impl: ChannelsRepositoryImpl,
    ): ChannelsRepository

    @Binds
    @Singleton
    abstract fun bindEpgRepository(
        impl: EpgRepositoryImpl,
    ): EpgRepository

    @Binds
    @Singleton
    abstract fun bindRecordingsRepository(
        impl: RecordingsRepositoryImpl,
    ): RecordingsRepository

    @Binds
    @Singleton
    abstract fun bindPlaybackSessionRepository(
        impl: PlaybackSessionRepositoryImpl,
    ): PlaybackSessionRepository

    @Binds
    @Singleton
    abstract fun bindTimersRepository(
        impl: TimersRepositoryImpl,
    ): TimersRepository
}
