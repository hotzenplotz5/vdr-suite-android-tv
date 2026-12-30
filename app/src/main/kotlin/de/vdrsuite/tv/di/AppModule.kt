package de.vdrsuite.tv.di

import android.os.Build
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import de.vdrsuite.tv.BuildConfig
import de.vdrsuite.tv.core.domain.model.AppBuildInfo
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideAppBuildInfo(): AppBuildInfo {
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val displayName = when {
            model.isBlank() -> "Android TV"
            manufacturer.isNotBlank() && !model.startsWith(manufacturer, ignoreCase = true) ->
                "$manufacturer $model"

            else -> model
        }.take(64)

        return AppBuildInfo(
            versionName = BuildConfig.VERSION_NAME,
            buildPhase = BuildConfig.BUILD_PHASE,
            fingerprint = BuildConfig.BUILD_FINGERPRINT,
            allowLanHttp = BuildConfig.ALLOW_LAN_HTTP,
            clientKind = "android-tv",
            deviceDisplayName = displayName,
        )
    }
}
