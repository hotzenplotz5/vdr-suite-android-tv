package de.vdrsuite.tv.core.domain.repository

import de.vdrsuite.tv.core.domain.model.BackendIdentity
import de.vdrsuite.tv.core.domain.model.ChannelIdentity

data class CachedChannelCatalog(
    val serverBaseUrl: String,
    val backends: List<BackendIdentity>,
    val selectedBackendId: String,
    val channels: List<ChannelIdentity>,
    val hasMore: Boolean,
    val nextCursor: String?,
    val cachedAtEpochMs: Long,
)

/**
 * Non-secret local cache for instant TV startup (Stale-While-Revalidate).
 * VDR-Suite remains the single source of truth; cached entries are refreshed in the background
 * and cleared whenever the server URL or local Device credential is cleared.
 */
interface ChannelCacheRepository {
    suspend fun read(): CachedChannelCatalog?
    suspend fun save(catalog: CachedChannelCatalog)
    suspend fun readRecentChannelIds(): List<String> = emptyList()
    suspend fun recordRecentChannel(channelId: String, maxItems: Int = 5) {}
    suspend fun clear()
}
