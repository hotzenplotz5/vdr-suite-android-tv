package de.vdrsuite.tv.core.security.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import de.vdrsuite.tv.core.domain.repository.ChannelCacheRepository
import de.vdrsuite.tv.core.domain.repository.ServerConfigRepository
import de.vdrsuite.tv.core.security.AndroidKeystoreDeviceVault
import de.vdrsuite.tv.core.security.DataStoreChannelCacheRepository
import de.vdrsuite.tv.core.security.DataStoreServerConfigRepository
import de.vdrsuite.tv.core.security.DeviceVault
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SecurityModule {

    @Binds
    @Singleton
    abstract fun bindDeviceVault(impl: AndroidKeystoreDeviceVault): DeviceVault

    @Binds
    @Singleton
    abstract fun bindServerConfigRepository(impl: DataStoreServerConfigRepository): ServerConfigRepository

    @Binds
    @Singleton
    abstract fun bindChannelCacheRepository(impl: DataStoreChannelCacheRepository): ChannelCacheRepository
}
