package de.vdrsuite.tv.core.network.repository

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.EpgEventItem
import de.vdrsuite.tv.core.domain.model.NativeTimerCreateRequest
import de.vdrsuite.tv.core.domain.model.NativeTimerItem
import de.vdrsuite.tv.core.domain.model.NativeTimerUpdateRequest
import de.vdrsuite.tv.core.domain.model.SearchTimerCreateRequest
import de.vdrsuite.tv.core.domain.model.SearchTimerItem
import de.vdrsuite.tv.core.domain.model.SearchTimerUpdateRequest
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.repository.TimersRepository
import de.vdrsuite.tv.core.network.api.PublicV1Api
import de.vdrsuite.tv.core.network.dto.EpgTimerIntentCreateDto
import de.vdrsuite.tv.core.network.dto.NativeTimerCreateDto
import de.vdrsuite.tv.core.network.dto.NativeTimerDirectDeleteDto
import de.vdrsuite.tv.core.network.dto.NativeTimerDirectUpdateDto
import de.vdrsuite.tv.core.network.dto.NativeTimerDto
import de.vdrsuite.tv.core.network.dto.PublicV1ErrorMapper
import de.vdrsuite.tv.core.network.dto.SearchTimerCreateDto
import de.vdrsuite.tv.core.network.dto.SearchTimerDto
import de.vdrsuite.tv.core.network.dto.SearchTimerMutationDto
import de.vdrsuite.tv.core.security.DeviceVault
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import de.vdrsuite.tv.core.domain.model.TimerOperationOutcome
import de.vdrsuite.tv.core.network.dto.DurableOperationDto
import de.vdrsuite.tv.core.network.dto.NativeTimerActionResultDto
import kotlinx.coroutines.CancellationException
import retrofit2.Response
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TimersRepositoryImpl @Inject constructor(
    private val api: PublicV1Api,
    private val deviceVault: DeviceVault,
) : TimersRepository {

    override suspend fun listNativeTimers(
        baseUrl: ServerBaseUrl,
        backendId: String,
    ): ApiResult<List<NativeTimerItem>> {
        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/native-timers/live/list"
        val response = try {
            api.listLiveNativeTimers(url = url, deviceAuthorization = authHeader, backendId = backendId)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val timers = response.body()?.timers.orEmpty().map { it.toDomain(backendId) }
        return ApiResult.Success(timers)
    }

    override suspend fun createNativeTimer(
        baseUrl: ServerBaseUrl,
        request: NativeTimerCreateRequest,
    ): ApiResult<Unit> {
        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/native-timers/actions/create"
        val response = try {
            api.createNativeTimerDirect(
                url = url,
                deviceAuthorization = authHeader,
                body = NativeTimerCreateDto(
                    backendId = request.backendId,
                    channelId = request.channelId,
                    title = request.title,
                    day = request.day,
                    weekdays = request.weekdays,
                    start = request.startHhmm,
                    stop = request.stopHhmm,
                    priority = request.priority,
                    lifetime = request.lifetime,
                    active = request.active,
                    vps = request.vps,
                    directory = request.directory,
                ),
            )
        } catch (t: Throwable) {
            return uncertainMutation(t)
        }
        return nativeActionResult(response)
    }

    override suspend fun createTimerFromEpg(
        baseUrl: ServerBaseUrl,
        backendId: String,
        channelId: String,
        event: EpgEventItem,
    ): ApiResult<TimerOperationOutcome> {
        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val eventId = event.eventId?.takeIf { it.isNotBlank() }
            ?: return ApiResult.Failure(ApiError.ContractViolation("EPG-Ereignis-ID fehlt. Bitte EPG neu laden."))
        val detail = try {
            api.getEpgEvent(
                url = "${baseUrl.normalizedUrl}/api/v1/epg/event",
                deviceAuthorization = authHeader,
                backendId = backendId,
                channelId = channelId,
                eventId = eventId,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!detail.isSuccessful) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(detail.code(), detail.errorBody()?.string()))
        }
        val etag = detail.headers()["ETag"]?.takeIf { it.isStrongEntityTag() }
            ?: return ApiResult.Failure(ApiError.ContractViolation("EPG-ETag fehlt oder ist ungültig."))
        // One intent only. A timeout, denial or conflict must never cause a direct CREATE.
        val response = try {
            api.createEpgTimerIntent(
                url = "${baseUrl.normalizedUrl}/api/v1/epg/timer-intents",
                deviceAuthorization = authHeader,
                ifMatch = etag,
                idempotencyKey = "atv-epg-timer-${UUID.randomUUID()}",
                body = EpgTimerIntentCreateDto(backendId, channelId, eventId),
            )
        } catch (t: Throwable) {
            return uncertainMutation(t)
        }
        return readAdmittedOperation(baseUrl, backendId, authHeader, response)
    }

    override suspend fun updateNativeTimer(
        baseUrl: ServerBaseUrl,
        request: NativeTimerUpdateRequest,
    ): ApiResult<Unit> {
        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/native-timers/${request.timerId}/direct-update"
        val response = try {
            api.updateNativeTimerDirect(
                url = url,
                deviceAuthorization = authHeader,
                backendId = request.backendId,
                body = NativeTimerDirectUpdateDto(
                    backendId = request.backendId,
                    timerId = request.timerId,
                    title = request.title,
                    channelId = request.channelId,
                    day = request.day,
                    weekdays = request.weekdays,
                    start = request.startHhmm,
                    stop = request.stopHhmm,
                    priority = request.priority,
                    lifetime = request.lifetime,
                    active = request.active,
                    vps = request.vps,
                ),
            )
        } catch (t: Throwable) {
            return uncertainMutation(t)
        }
        return nativeActionResult(response)
    }

    override suspend fun deleteNativeTimer(
        baseUrl: ServerBaseUrl,
        backendId: String,
        timerId: String,
    ): ApiResult<Unit> {
        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/native-timers/$timerId/direct-delete"
        val response = try {
            api.deleteNativeTimerDirect(
                url = url,
                deviceAuthorization = authHeader,
                backendId = backendId,
                body = NativeTimerDirectDeleteDto(backendId = backendId, timerId = timerId),
            )
        } catch (t: Throwable) {
            return uncertainMutation(t)
        }
        return nativeActionResult(response)
    }

    override suspend fun listSearchTimers(
        baseUrl: ServerBaseUrl,
        backendId: String,
    ): ApiResult<List<SearchTimerItem>> {
        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/search-timers"
        val response = try {
            api.listSearchTimers(
                url = url,
                deviceAuthorization = authHeader,
                backend = backendId,
                limit = 100,
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }
        val items = response.body()?.items.orEmpty().map { it.toDomain(backendId) }
        return ApiResult.Success(items)
    }

    override suspend fun createSearchTimer(
        baseUrl: ServerBaseUrl,
        request: SearchTimerCreateRequest,
    ): ApiResult<TimerOperationOutcome> {
        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val url = "${baseUrl.normalizedUrl}/api/v1/search-timers"
        val response = try {
            api.createSearchTimer(
                url = url,
                deviceAuthorization = authHeader,
                backend = request.backendId,
                idempotencyKey = "atv-st-create-${UUID.randomUUID()}",
                body = SearchTimerCreateDto(
                    name = request.name.ifBlank { request.query },
                    query = request.query,
                    active = request.active,
                    confirmed = true,
                    mode = 0,
                    compareTitle = request.compareTitle,
                    compareSubtitle = request.compareSubtitle,
                    compareSummary = request.compareSummary,
                    directory = request.directory.takeIf { it.isNotBlank() },
                    priority = request.priority,
                    lifetime = request.lifetime,
                    marginStartMinutes = request.marginStartMinutes,
                    marginStopMinutes = request.marginStopMinutes,
                    useVps = request.useVps,
                ),
            )
        } catch (t: Throwable) {
            return uncertainMutation(t)
        }
        return readAdmittedOperation(baseUrl, request.backendId, authHeader, response)
    }

    override suspend fun setSearchTimerActive(
        baseUrl: ServerBaseUrl,
        backendId: String,
        searchTimerId: String,
        active: Boolean,
    ): ApiResult<TimerOperationOutcome> = mutateSearchTimerWithFreshEtag(
        baseUrl = baseUrl,
        backendId = backendId,
        searchTimerId = searchTimerId,
        body = SearchTimerMutationDto(
            action = if (active) "activate" else "deactivate",
            confirmed = true,
        ),
    )

    override suspend fun updateSearchTimer(
        baseUrl: ServerBaseUrl,
        request: SearchTimerUpdateRequest,
    ): ApiResult<TimerOperationOutcome> = mutateSearchTimerWithFreshEtag(
        baseUrl = baseUrl,
        backendId = request.backendId,
        searchTimerId = request.searchTimerId,
        body = SearchTimerMutationDto(
            action = "update",
            confirmed = true,
            query = request.query,
            directory = request.directory,
            priority = request.priority,
            lifetime = request.lifetime,
            marginStartMinutes = request.marginStartMinutes,
            marginStopMinutes = request.marginStopMinutes,
            useVps = request.useVps,
            compareTitle = request.compareTitle,
            compareSubtitle = request.compareSubtitle,
            compareSummary = request.compareSummary,
            avoidRepeats = request.avoidRepeats,
        ),
    )

    override suspend fun deleteSearchTimer(
        baseUrl: ServerBaseUrl,
        backendId: String,
        searchTimerId: String,
    ): ApiResult<TimerOperationOutcome> = mutateSearchTimerWithFreshEtag(
        baseUrl = baseUrl,
        backendId = backendId,
        searchTimerId = searchTimerId,
        body = SearchTimerMutationDto(
            action = "delete",
            confirmed = true,
        ),
    )

    private suspend fun mutateSearchTimerWithFreshEtag(
        baseUrl: ServerBaseUrl,
        backendId: String,
        searchTimerId: String,
        body: SearchTimerMutationDto,
    ): ApiResult<TimerOperationOutcome> {
        val authHeader = when (val h = deviceVault.requireAuthHeader()) {
            is ApiResult.Success -> h.value
            is ApiResult.Failure -> return h
        }
        val detailUrl = "${baseUrl.normalizedUrl}/api/v1/search-timers/$searchTimerId"
        val detailResp = try {
            api.getSearchTimerDetail(
                url = detailUrl,
                deviceAuthorization = authHeader,
                backend = backendId,
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!detailResp.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(detailResp.code(), detailResp.errorBody()?.string()),
            )
        }
        val etag = detailResp.headers()["ETag"]?.takeIf { it.isStrongEntityTag() }
            ?: return ApiResult.Failure(
                ApiError.ContractViolation("Suchtimer-ETag fehlt in der Serverantwort."),
            )

        val mutateUrl = "${baseUrl.normalizedUrl}/api/v1/search-timers/$searchTimerId/mutations"
        val mutateResp = try {
            api.mutateSearchTimer(
                url = mutateUrl,
                deviceAuthorization = authHeader,
                backend = backendId,
                ifMatch = etag,
                idempotencyKey = "atv-st-mut-${UUID.randomUUID()}",
                body = body,
            )
        } catch (t: Throwable) {
            return uncertainMutation(t)
        }
        return readAdmittedOperation(baseUrl, backendId, authHeader, mutateResp)
    }

    private fun nativeActionResult(response: Response<NativeTimerActionResultDto>): ApiResult<Unit> {
        if (!response.isSuccessful) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()))
        }
        return when (response.body()?.success) {
            true -> ApiResult.Success(Unit)
            false -> ApiResult.Failure(ApiError.ContractViolation("VDR hat die Timeraktion nicht bestätigt."))
            null -> ApiResult.Failure(ApiError.ContractViolation("Timerergebnis unklar. Bitte Liste prüfen, nicht erneut auslösen."))
        }
    }

    private fun uncertainMutation(t: Throwable): ApiResult.Failure {
        if (t is CancellationException) throw t
        return ApiResult.Failure(ApiError.ContractViolation(
            "Auftragsergebnis unklar. Bitte Liste prüfen, nicht erneut auslösen. " +
                PublicV1ErrorMapper.mapThrowable(t).userMessage,
        ))
    }

    private suspend fun readAdmittedOperation(
        baseUrl: ServerBaseUrl,
        backendId: String,
        auth: String,
        response: Response<DurableOperationDto>,
    ): ApiResult<TimerOperationOutcome> {
        if (!response.isSuccessful) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()))
        }
        val admitted = response.body()
        if (response.code() != 202 || admitted == null || admitted.backendId != backendId ||
            !Regex("op_[A-Za-z0-9_-]+").matches(admitted.operationId)
        ) {
            return ApiResult.Failure(ApiError.ContractViolation("Auftragsergebnis unklar. Bitte Liste prüfen, nicht erneut auslösen."))
        }
        // Never send credentials to a server-supplied Location URL. One read; SSE follows in ATV.2.
        val read = try {
            api.getOperation("${baseUrl.normalizedUrl}/api/v1/operations/${admitted.operationId}", auth)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            null
        }
        val observed = read?.takeIf { it.isSuccessful }?.body()
        return ApiResult.Success(TimerOperationOutcome(
            admitted.operationId,
            if (observed != null && observed.operationId == admitted.operationId && observed.backendId == backendId)
                observed.state else "outcome_unknown",
        ))
    }

    private fun NativeTimerDto.toDomain(fallbackBackendId: String): NativeTimerItem = NativeTimerItem(
        backendId = fallbackBackendId,
        timerId = timerId.ifBlank { id },
        channelId = channelId,
        channelName = channelName,
        eventId = eventId,
        title = title,
        directory = directory,
        subtitle = subtitle,
        day = day,
        weekdays = weekdays,
        startTime = startTime,
        endTime = endTime,
        priority = priority,
        lifetime = lifetime,
        active = active ?: enabled ?: true,
        vps = vps,
        recording = recording,
        pending = pending,
    )

    private fun SearchTimerDto.toDomain(fallbackBackendId: String): SearchTimerItem {
        val recOpts = settings?.obj("recordingOptions")
        val cmpOpts = settings?.obj("comparisonOptions")
        val repOpts = settings?.obj("repeatOptions")
        return SearchTimerItem(
            backendId = backendId.ifBlank { fallbackBackendId },
            searchTimerId = searchTimerId,
            name = name.ifBlank { query },
            query = query,
            active = state.equals("active", ignoreCase = true),
            state = state,
            directory = recOpts?.str("directory").orEmpty(),
            priority = recOpts?.int("priority") ?: 50,
            lifetime = recOpts?.int("lifetime") ?: 99,
            marginStartMinutes = recOpts?.int("marginStartMinutes") ?: 5,
            marginStopMinutes = recOpts?.int("marginStopMinutes") ?: 10,
            useVps = recOpts?.bool("useVps") ?: false,
            compareTitle = cmpOpts?.bool("compareTitle") ?: true,
            compareSubtitle = cmpOpts?.bool("compareSubtitle") ?: false,
            compareSummary = cmpOpts?.bool("compareSummary") ?: false,
            avoidRepeats = repOpts?.bool("avoidRepeats") ?: false,
        )
    }

    private fun JsonObject.obj(key: String): JsonObject? = runCatching { this[key]?.jsonObject }.getOrNull()
    private fun JsonObject.str(key: String): String? = runCatching { this[key]?.jsonPrimitive?.content }.getOrNull()
    private fun JsonObject.int(key: String): Int? = runCatching { this[key]?.jsonPrimitive?.intOrNull }.getOrNull()
    private fun JsonObject.bool(key: String): Boolean? = runCatching { this[key]?.jsonPrimitive?.booleanOrNull }.getOrNull()
}
