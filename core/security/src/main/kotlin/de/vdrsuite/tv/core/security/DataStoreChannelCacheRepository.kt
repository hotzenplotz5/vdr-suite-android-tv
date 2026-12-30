package de.vdrsuite.tv.core.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import de.vdrsuite.tv.core.domain.model.BackendIdentity
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.repository.CachedChannelCatalog
import de.vdrsuite.tv.core.domain.repository.ChannelCacheRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.channelCacheDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vdr_suite_channel_cache",
)

@Serializable
private data class CachedBackendDto(
    val backendId: String,
    val name: String,
    val enabled: Boolean,
    val online: Boolean,
)

@Serializable
private data class CachedChannelDto(
    val backendId: String,
    val channelId: String,
    val channelNumber: Int,
    val name: String,
    val provider: String,
    val groupName: String,
    val radio: Boolean,
    val encrypted: Boolean,
    val enabled: Boolean,
)

@Serializable
private data class CachedCatalogDto(
    val serverBaseUrl: String,
    val backends: List<CachedBackendDto>,
    val selectedBackendId: String,
    val channels: List<CachedChannelDto>,
    val hasMore: Boolean,
    val nextCursor: String? = null,
    val cachedAtEpochMs: Long,
)

@Singleton
class DataStoreChannelCacheRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : ChannelCacheRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun read(): CachedChannelCatalog? = withContext(Dispatchers.IO) {
        val raw = context.channelCacheDataStore.data.first()[KEY_CATALOG_JSON] ?: return@withContext null
        runCatching {
            val dto = json.decodeFromString<CachedCatalogDto>(raw)
            CachedChannelCatalog(
                serverBaseUrl = dto.serverBaseUrl,
                backends = dto.backends.map {
                    BackendIdentity(it.backendId, it.name, it.enabled, it.online)
                },
                selectedBackendId = dto.selectedBackendId,
                channels = dto.channels.map {
                    ChannelIdentity(
                        backendId = it.backendId,
                        channelId = it.channelId,
                        channelNumber = it.channelNumber,
                        name = it.name,
                        provider = it.provider,
                        groupName = it.groupName,
                        radio = it.radio,
                        encrypted = it.encrypted,
                        enabled = it.enabled,
                    )
                },
                hasMore = dto.hasMore,
                nextCursor = dto.nextCursor,
                cachedAtEpochMs = dto.cachedAtEpochMs,
            )
        }.getOrNull()
    }

    override suspend fun save(catalog: CachedChannelCatalog) = withContext(Dispatchers.IO) {
        val dto = CachedCatalogDto(
            serverBaseUrl = catalog.serverBaseUrl,
            backends = catalog.backends.map {
                CachedBackendDto(it.backendId, it.name, it.enabled, it.online)
            },
            selectedBackendId = catalog.selectedBackendId,
            channels = catalog.channels.map {
                CachedChannelDto(
                    backendId = it.backendId,
                    channelId = it.channelId,
                    channelNumber = it.channelNumber,
                    name = it.name,
                    provider = it.provider,
                    groupName = it.groupName,
                    radio = it.radio,
                    encrypted = it.encrypted,
                    enabled = it.enabled,
                )
            },
            hasMore = catalog.hasMore,
            nextCursor = catalog.nextCursor,
            cachedAtEpochMs = catalog.cachedAtEpochMs,
        )
        val encoded = json.encodeToString(dto)
        context.channelCacheDataStore.edit { prefs ->
            prefs[KEY_CATALOG_JSON] = encoded
        }
        Unit
    }

    override suspend fun readRecentChannelIds(): List<String> = withContext(Dispatchers.IO) {
        val raw = context.channelCacheDataStore.data.first()[KEY_RECENT_CHANNELS] ?: return@withContext emptyList()
        raw.split("|").map { it.trim() }.filter { it.isNotEmpty() }
    }

    override suspend fun recordRecentChannel(channelId: String, maxItems: Int) = withContext(Dispatchers.IO) {
        val clean = channelId.trim()
        if (clean.isEmpty()) return@withContext
        context.channelCacheDataStore.edit { prefs ->
            val current = prefs[KEY_RECENT_CHANNELS]
                ?.split("|")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && it != clean }
                .orEmpty()
            val updated = (listOf(clean) + current).take(maxItems.coerceAtLeast(1))
            prefs[KEY_RECENT_CHANNELS] = updated.joinToString("|")
        }
        Unit
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        context.channelCacheDataStore.edit { prefs ->
            prefs.remove(KEY_CATALOG_JSON)
            prefs.remove(KEY_RECENT_CHANNELS)
        }
        Unit
    }

    private companion object {
        val KEY_CATALOG_JSON = stringPreferencesKey("channel_catalog_v1")
        val KEY_RECENT_CHANNELS = stringPreferencesKey("recent_channels_v1")
    }
}
