package de.vdrsuite.tv.core.network.repository

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.BackendIdentity
import de.vdrsuite.tv.core.domain.model.BackendPageResult
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.ChannelPageResult
import de.vdrsuite.tv.core.domain.model.EpgEventItem
import de.vdrsuite.tv.core.domain.model.EpgNowNextResult
import de.vdrsuite.tv.core.domain.model.EpgWindowPageResult
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.repository.BackendsRepository
import de.vdrsuite.tv.core.domain.repository.ChannelsRepository
import de.vdrsuite.tv.core.domain.repository.EpgRepository
import de.vdrsuite.tv.core.network.api.PublicV1Api
import de.vdrsuite.tv.core.network.dto.PublicEpgItemDto
import de.vdrsuite.tv.core.network.dto.PublicV1ErrorMapper
import de.vdrsuite.tv.core.security.DeviceVault
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

internal suspend fun DeviceVault.requireAuthHeader(): ApiResult<String> {
    val cred = read().getOrElse { err ->
        return ApiResult.Failure(
            ApiError.ContractViolation(err.message ?: "Android-Keystore-Vault konnte nicht gelesen werden."),
        )
    } ?: return ApiResult.Failure(
        ApiError.Http(
            httpStatus = 401,
            errorCode = "missing_credential",
            userMessage = "Kein gespeichertes Geräte-Credential vorhanden. Bitte zuerst unter Einstellungen koppeln.",
        ),
    )
    return ApiResult.Success(cred.toAuthorizationHeaderValue())
}

@Singleton
class BackendsRepositoryImpl @Inject constructor(
    private val api: PublicV1Api,
    private val deviceVault: DeviceVault,
) : BackendsRepository {

    override suspend fun listBackends(
        baseUrl: ServerBaseUrl,
        limit: Int,
        cursor: String?,
    ): ApiResult<BackendPageResult> {
        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/backends"
        val response = try {
            api.listBackends(
                url = url,
                deviceAuthorization = authHeader,
                limit = limit.coerceIn(1, 100),
                cursor = cursor,
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Antwort von GET /api/v1/backends."))

        return ApiResult.Success(
            BackendPageResult(
                items = body.items.map { dto ->
                    BackendIdentity(
                        backendId = dto.backendId,
                        name = dto.name,
                        enabled = dto.enabled,
                        online = dto.online,
                    )
                },
                hasMore = body.page.hasMore,
                nextCursor = body.page.nextCursor,
            ),
        )
    }
}

@Singleton
class ChannelsRepositoryImpl @Inject constructor(
    private val api: PublicV1Api,
    private val deviceVault: DeviceVault,
) : ChannelsRepository {

    override suspend fun listChannels(
        baseUrl: ServerBaseUrl,
        backendId: String,
        limit: Int,
        cursor: String?,
    ): ApiResult<ChannelPageResult> {
        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/channels"
        val response = try {
            api.listChannels(
                url = url,
                deviceAuthorization = authHeader,
                backendId = backendId,
                limit = limit.coerceIn(1, 100),
                cursor = cursor,
                sort = "backendId,channelNumber,channelId",
                order = "asc",
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Antwort von GET /api/v1/channels."))

        return ApiResult.Success(
            ChannelPageResult(
                items = body.items.map { dto ->
                    ChannelIdentity(
                        backendId = dto.backendId,
                        channelId = dto.channelId,
                        channelNumber = dto.channelNumber,
                        name = dto.name,
                        provider = dto.provider,
                        groupName = dto.groupName,
                        radio = dto.radio,
                        encrypted = dto.encrypted,
                        enabled = dto.enabled,
                    )
                },
                hasMore = body.page.hasMore,
                nextCursor = body.page.nextCursor,
                isPartial = body.meta.partial,
            ),
        )
    }
}

@Singleton
class EpgRepositoryImpl @Inject constructor(
    private val api: PublicV1Api,
    private val deviceVault: DeviceVault,
) : EpgRepository {

    private data class CachedEntry<T>(
        val value: T,
        val expiresAtMs: Long,
    )

    private val nowNextCache = ConcurrentHashMap<String, CachedEntry<EpgNowNextResult>>()
    private val windowCache = ConcurrentHashMap<String, CachedEntry<EpgWindowPageResult>>()
    private val eventCache = ConcurrentHashMap<String, CachedEntry<EpgEventItem>>()

    override fun peekNowNext(backendId: String, channelId: String): EpgNowNextResult? {
        val nowMs = System.currentTimeMillis()
        val currentSec = nowMs / 1000L
        val suffix = "|$backendId|$channelId"
        val entry = nowNextCache.entries.firstOrNull { it.key.endsWith(suffix) }?.value ?: return null
        if (entry.expiresAtMs <= nowMs) return null
        val cachedNow = entry.value.now
        return if (cachedNow == null || cachedNow.endEpochSeconds > currentSec) entry.value else null
    }

    override suspend fun getNowNext(
        baseUrl: ServerBaseUrl,
        backendId: String,
        channelId: String,
        fromEpochSeconds: Long?,
    ): ApiResult<EpgNowNextResult> {
        val nowMs = System.currentTimeMillis()
        val cacheKey = "${baseUrl.normalizedUrl}|$backendId|$channelId"
        nowNextCache[cacheKey]?.takeIf { it.expiresAtMs > nowMs }?.let { cached ->
            val currentSec = nowMs / 1000L
            val cachedNow = cached.value.now
            val nowStillValid = cachedNow == null || cachedNow.endEpochSeconds > currentSec
            if (nowStillValid) {
                return ApiResult.Success(cached.value)
            }
        }

        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/epg/now-next"
        val response = try {
            api.getEpgNowNext(
                url = url,
                deviceAuthorization = authHeader,
                backendId = backendId,
                channelId = channelId,
                fromTime = fromEpochSeconds?.toString(),
                limit = 2,
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Antwort von GET /api/v1/epg/now-next."))

        val mapped = body.items.map { it.toDomain(backendId = body.backendId, fallbackChannelId = body.channelId) }
        val result = EpgNowNextResult(
            backendId = body.backendId,
            channelId = body.channelId,
            now = mapped.getOrNull(0),
            next = mapped.getOrNull(1),
        )
        nowNextCache[cacheKey] = CachedEntry(result, nowMs + NOW_NEXT_TTL_MS)
        return ApiResult.Success(result)
    }

    override suspend fun getChannelWindow(
        baseUrl: ServerBaseUrl,
        backendId: String,
        channelId: String,
        fromEpochSeconds: Long,
        untilEpochSeconds: Long,
        limit: Int,
        cursor: String?,
    ): ApiResult<EpgWindowPageResult> {
        val nowMs = System.currentTimeMillis()
        val bucketFrom = (fromEpochSeconds / 900L) * 900L
        val cacheKey = "${baseUrl.normalizedUrl}|$backendId|$channelId|$bucketFrom|${untilEpochSeconds - fromEpochSeconds}|${cursor.orEmpty()}"
        if (cursor == null) {
            windowCache[cacheKey]?.takeIf { it.expiresAtMs > nowMs }?.let { cached ->
                return ApiResult.Success(cached.value)
            }
        }

        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/epg/window"
        val response = try {
            api.getEpgWindow(
                url = url,
                deviceAuthorization = authHeader,
                backendId = backendId,
                channelId = channelId,
                fromTime = fromEpochSeconds.toString(),
                untilTime = untilEpochSeconds.toString(),
                limit = limit.coerceIn(1, 192),
                cursor = cursor,
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Antwort von GET /api/v1/epg/window."))

        val result = EpgWindowPageResult(
            items = body.items.map { it.toDomain(backendId = backendId, fallbackChannelId = channelId) },
            hasMore = body.page.hasMore,
            nextCursor = body.page.nextCursor,
            isPartial = body.meta.partial,
        )
        if (cursor == null) {
            windowCache[cacheKey] = CachedEntry(result, nowMs + WINDOW_TTL_MS)
        }
        return ApiResult.Success(result)
    }

    override suspend fun getEventDetail(
        baseUrl: ServerBaseUrl,
        backendId: String,
        channelId: String,
        eventId: String,
    ): ApiResult<EpgEventItem> {
        val nowMs = System.currentTimeMillis()
        val cacheKey = "${baseUrl.normalizedUrl}|$backendId|$channelId|$eventId"
        eventCache[cacheKey]?.takeIf { it.expiresAtMs > nowMs }?.let { cached ->
            return ApiResult.Success(cached.value)
        }

        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/epg/event"
        val response = try {
            api.getEpgEvent(
                url = url,
                deviceAuthorization = authHeader,
                backendId = backendId,
                channelId = channelId,
                eventId = eventId,
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Antwort von GET /api/v1/epg/event."))

        val result = EpgEventItem(
            backendId = body.backendId,
            channelId = body.channelId,
            eventId = body.eventId,
            title = body.title,
            subtitle = body.subtitle,
            description = body.description,
            startEpochSeconds = body.startTime.toLongOrNull() ?: 0L,
            endEpochSeconds = body.endTime.toLongOrNull() ?: 0L,
            durationSeconds = body.durationSeconds,
        )
        eventCache[cacheKey] = CachedEntry(result, nowMs + WINDOW_TTL_MS)
        return ApiResult.Success(result)
    }

    private companion object {
        const val NOW_NEXT_TTL_MS = 5 * 60 * 1000L
        const val WINDOW_TTL_MS = 15 * 60 * 1000L
    }

    private fun PublicEpgItemDto.toDomain(backendId: String, fallbackChannelId: String): EpgEventItem =
        EpgEventItem(
            backendId = backendId,
            channelId = channelId.ifBlank { fallbackChannelId },
            eventId = eventId,
            title = title,
            subtitle = subtitle,
            description = description,
            startEpochSeconds = startTime.toLongOrNull() ?: 0L,
            endEpochSeconds = endTime.toLongOrNull() ?: 0L,
            durationSeconds = durationSeconds,
            parentalRating = parentalRating,
            hasArtwork = artwork?.available == true,
        )
}
