package de.vdrsuite.tv.core.network.repository

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.ContinueWatchingItem
import de.vdrsuite.tv.core.domain.model.ContinueWatchingResult
import de.vdrsuite.tv.core.domain.model.RecentlyWatchedItem
import de.vdrsuite.tv.core.domain.model.RecentlyWatchedResult
import de.vdrsuite.tv.core.domain.model.RecordingArtworkUrls
import de.vdrsuite.tv.core.domain.model.RecordingBrowseEntry
import de.vdrsuite.tv.core.domain.model.RecordingBrowseMode
import de.vdrsuite.tv.core.domain.model.RecordingFlatPageResult
import de.vdrsuite.tv.core.domain.model.RecordingFolderBreadcrumb
import de.vdrsuite.tv.core.domain.model.RecordingFolderBrowseResult
import de.vdrsuite.tv.core.domain.model.RecordingFolderNode
import de.vdrsuite.tv.core.domain.model.RecordingItem
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.repository.RecordingsRepository
import de.vdrsuite.tv.core.network.api.PublicV1Api
import de.vdrsuite.tv.core.network.dto.PublicRecordingActionRequestDto
import de.vdrsuite.tv.core.network.dto.PublicRecordingItemDto
import de.vdrsuite.tv.core.network.dto.PublicV1ErrorMapper
import de.vdrsuite.tv.core.security.DeviceVault
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RecordingsRepositoryImpl @Inject constructor(
    private val api: PublicV1Api,
    private val deviceVault: DeviceVault,
) : RecordingsRepository {

    override suspend fun browseFolders(
        baseUrl: ServerBaseUrl,
        backendId: String,
        folderId: String?,
        limit: Int,
        offset: Int,
    ): ApiResult<RecordingFolderBrowseResult> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recordings"
        val response = try {
            api.listRecordings(
                url = url,
                deviceAuthorization = auth,
                backendId = backendId,
                view = "folders",
                folderId = folderId?.takeIf { it.isNotBlank() },
                limit = limit.coerceIn(1, 100),
                offset = offset.coerceAtLeast(0),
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
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Antwort von GET /api/v1/recordings?view=folders."))

        val entries = body.items.mapNotNull { dto ->
            if (dto.kind == "folder" && !dto.folderId.isNullOrBlank()) {
                RecordingBrowseEntry.Folder(
                    RecordingFolderNode(
                        folderId = dto.folderId,
                        name = dto.name.orEmpty().ifBlank { dto.title },
                        recordingCount = dto.recordingCount,
                    ),
                )
            } else if (dto.recordingId.isNotBlank()) {
                RecordingBrowseEntry.Recording(dto.toDomain(fallbackBackendId = backendId))
            } else {
                null
            }
        }
        val ctx = body.folderContext
        return ApiResult.Success(
            RecordingFolderBrowseResult(
                items = entries,
                folderId = ctx?.folderId.orEmpty(),
                parentFolderId = ctx?.parentFolderId.orEmpty(),
                breadcrumbs = ctx?.breadcrumbs.orEmpty().map {
                    RecordingFolderBreadcrumb(folderId = it.folderId, name = it.name)
                },
                folderCount = ctx?.folderCount ?: entries.count { it is RecordingBrowseEntry.Folder },
                recordingCount = ctx?.recordingCount ?: entries.count { it is RecordingBrowseEntry.Recording },
                offset = body.page.offset,
                hasMore = body.page.hasMore,
                isPartial = body.meta.partial,
            ),
        )
    }

    override suspend fun listFlat(
        baseUrl: ServerBaseUrl,
        backendId: String,
        mode: RecordingBrowseMode,
        limit: Int,
        cursor: String?,
        offset: Int,
    ): ApiResult<RecordingFlatPageResult> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recordings"

        val viewParam = when (mode) {
            RecordingBrowseMode.NEW -> "new"
            RecordingBrowseMode.MOVIES -> "movies"
            else -> null
        }

        val response = try {
            api.listRecordings(
                url = url,
                deviceAuthorization = auth,
                backendId = backendId,
                view = viewParam,
                limit = limit.coerceIn(1, 100),
                cursor = if (viewParam == null) cursor else null,
                offset = if (viewParam != null) offset.coerceAtLeast(0) else null,
                sort = if (viewParam == null) "recordingId" else null,
                order = if (viewParam == null) "asc" else null,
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
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Antwort von GET /api/v1/recordings."))

        return ApiResult.Success(
            RecordingFlatPageResult(
                items = body.items
                    .filter { it.recordingId.isNotBlank() }
                    .map { it.toDomain(fallbackBackendId = backendId) },
                hasMore = body.page.hasMore,
                nextCursor = body.page.nextCursor,
                isPartial = body.meta.partial,
            ),
        )
    }

    override suspend fun getDetail(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
    ): ApiResult<RecordingItem> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recordings/$recordingId"
        val response = try {
            api.getRecordingDetail(url = url, deviceAuthorization = auth, backendId = backendId)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Antwort von GET /api/v1/recordings/$recordingId."))
        return ApiResult.Success(body.toDomain(fallbackBackendId = backendId))
    }

    override suspend fun getContinueWatching(
        baseUrl: ServerBaseUrl,
        backendId: String,
    ): ApiResult<ContinueWatchingResult> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recording-playback-sessions/continue-watching"
        val response = try {
            api.getContinueWatching(url = url, deviceAuthorization = auth, backendId = backendId)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Antwort von continue-watching."))
        return ApiResult.Success(
            ContinueWatchingResult(
                backendId = body.backendId,
                historyScope = body.historyScope,
                items = body.items.map { item ->
                    ContinueWatchingItem(
                        recordingId = item.recordingId,
                        title = item.title,
                        subtitle = item.subtitle,
                        positionSeconds = item.positionSeconds,
                        durationSeconds = item.durationSeconds,
                        resumeSupport = item.resumeSupport,
                    )
                },
            ),
        )
    }

    override suspend fun getRecentlyWatched(
        baseUrl: ServerBaseUrl,
        backendId: String,
    ): ApiResult<RecentlyWatchedResult> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recording-playback-sessions/recently-watched"
        val response = try {
            api.getRecentlyWatched(url = url, deviceAuthorization = auth, backendId = backendId)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Antwort von recently-watched."))
        return ApiResult.Success(
            RecentlyWatchedResult(
                backendId = body.backendId,
                historyScope = body.historyScope,
                items = body.items.map { item ->
                    RecentlyWatchedItem(
                        recordingId = item.recordingId,
                        title = item.title,
                        subtitle = item.subtitle,
                        positionSeconds = item.positionSeconds,
                        completed = item.completed,
                        lastActivityAt = item.lastActivityAt,
                    )
                },
            ),
        )
    }

    private val artworkCache = java.util.concurrent.ConcurrentHashMap<String, RecordingArtworkUrls>()

    override suspend fun getRecordingArtwork(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
    ): ApiResult<RecordingArtworkUrls> {
        val cacheKey = "${baseUrl.normalizedUrl}|$backendId|$recordingId"
        artworkCache[cacheKey]?.let { return ApiResult.Success(it) }

        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recordings/$recordingId/artwork"
        val response = try {
            api.getRecordingArtworkList(
                url = url,
                deviceAuthorization = auth,
                backendId = backendId,
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val items = response.body()?.items.orEmpty()
        val poster = items.firstOrNull { it.kind.equals("poster", ignoreCase = true) }
            ?: items.firstOrNull { it.kind.equals("still", ignoreCase = true) }
            ?: items.firstOrNull()
        val fanart = items.firstOrNull { it.kind.equals("fanart", ignoreCase = true) }
            ?: items.firstOrNull { it.kind.equals("banner", ignoreCase = true) }
            ?: items.firstOrNull { it.kind.equals("still", ignoreCase = true) }
        val resolved = RecordingArtworkUrls(
            posterUrl = poster?.url?.takeIf { it.isNotBlank() },
            fanartUrl = fanart?.url?.takeIf { it.isNotBlank() },
        )
        artworkCache[cacheKey] = resolved
        return ApiResult.Success(resolved)
    }

    override suspend fun getRecordingMarksMs(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
    ): ApiResult<List<Long>> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recordings/$recordingId/marks"
        val response = try {
            api.getRecordingMarksRaw(url = url, deviceAuthorization = auth, backendId = backendId)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val raw = response.body()?.string().orEmpty()
        val marksMs = parseMarksToMillis(raw)
        return ApiResult.Success(marksMs)
    }

    override suspend fun deleteRecording(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
    ): ApiResult<Unit> = executeAction(
        baseUrl = baseUrl,
        body = PublicRecordingActionRequestDto(
            backendId = backendId,
            recordingId = recordingId,
            action = "DELETE",
            dryRun = false,
            confirmDelete = true,
        ),
    )

    override suspend fun renameRecording(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
        newName: String,
    ): ApiResult<Unit> = executeAction(
        baseUrl = baseUrl,
        body = PublicRecordingActionRequestDto(
            backendId = backendId,
            recordingId = recordingId,
            action = "RENAME",
            newName = newName.trim(),
            dryRun = false,
        ),
    )

    override suspend fun moveRecording(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
        targetFolder: String,
    ): ApiResult<Unit> = executeAction(
        baseUrl = baseUrl,
        body = PublicRecordingActionRequestDto(
            backendId = backendId,
            recordingId = recordingId,
            action = "MOVE",
            targetFolder = targetFolder.trim(),
            dryRun = false,
        ),
    )

    private suspend fun executeAction(
        baseUrl: ServerBaseUrl,
        body: PublicRecordingActionRequestDto,
    ): ApiResult<Unit> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val validation = try {
            api.validateRecordingAction(
                "${baseUrl.normalizedUrl}/api/v1/recordings/actions/validate", auth, body,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!validation.isSuccessful) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(validation.code(), validation.errorBody()?.string()))
        }
        val preview = validation.body()
        val etag = validation.headers()["ETag"]?.takeIf { it.isStrongEntityTag() }
        if (preview == null || !preview.valid || preview.backendId != body.backendId ||
            preview.recordingId != body.recordingId || etag == null
        ) {
            return ApiResult.Failure(ApiError.ContractViolation("Aufnahmeaktion nicht validiert oder ETag fehlt."))
        }
        val response = try {
            api.executeRecordingAction(
                "${baseUrl.normalizedUrl}/api/v1/recordings/actions/execute", auth, etag, body,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return ApiResult.Failure(ApiError.ContractViolation(
                "Aufnahmeaktion unklar. Bitte Liste prüfen, nicht erneut auslösen. " +
                    PublicV1ErrorMapper.mapThrowable(t).userMessage,
            ))
        }
        if (!response.isSuccessful) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()))
        }
        val result = response.body()
        if (result == null || !result.success || !result.executed || !result.readbackVerified ||
            result.action != body.action || result.backendId != body.backendId || result.recordingId != body.recordingId
        ) {
            return ApiResult.Failure(ApiError.ContractViolation("Aufnahmeaktion nicht bestätigt. Bitte Liste prüfen, nicht erneut auslösen."))
        }
        return ApiResult.Success(Unit)
    }

    private fun parseMarksToMillis(rawJson: String): List<Long> = runCatching {
        if (rawJson.isBlank()) return emptyList()
        val root = Json.parseToJsonElement(rawJson).jsonObject
        val fps = root["framesPerSecond"]?.jsonPrimitive?.doubleOrNull
            ?: root["fps"]?.jsonPrimitive?.doubleOrNull
            ?: 25.0
        val marksEl = root["marks"] ?: root["items"] ?: root["frames"] ?: return emptyList()
        marksEl.jsonArray.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull()
            if (obj != null) {
                obj["positionSeconds"]?.jsonPrimitive?.doubleOrNull?.let { (it * 1000.0).toLong() }
                    ?: obj["seconds"]?.jsonPrimitive?.doubleOrNull?.let { (it * 1000.0).toLong() }
                    ?: obj["frame"]?.jsonPrimitive?.longOrNull?.let { ((it / fps) * 1000.0).toLong() }
            } else {
                el.jsonPrimitive.longOrNull?.let { frame -> ((frame / fps) * 1000.0).toLong() }
            }
        }.filter { it >= 0L }.distinct().sorted()
    }.getOrDefault(emptyList())

    private suspend fun readAuthHeader(): String? =
        deviceVault.read().getOrNull()?.toAuthorizationHeaderValue()

    private fun missingCredentialFailure(): ApiResult.Failure = ApiResult.Failure(
        ApiError.Http(
            httpStatus = 401,
            errorCode = "missing_credential",
            userMessage = "Kein gespeichertes Geräte-Credential vorhanden. Bitte zuerst unter Einstellungen koppeln.",
        ),
    )

    private fun PublicRecordingItemDto.toDomain(fallbackBackendId: String): RecordingItem =
        RecordingItem(
            recordingId = recordingId,
            backendId = backendId.ifBlank { fallbackBackendId },
            title = title,
            subtitle = subtitle,
            recordedAt = recordedAt,
            durationSeconds = durationSeconds,
            durationKnown = durationKnown,
            edited = edited,
            description = description,
            sizeMb = sizeMb,
            preferredArtworkId = preferredArtworkId,
        )
}
