package de.vdrsuite.tv.core.domain.repository

import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.EpgEventItem
import de.vdrsuite.tv.core.domain.model.NativeTimerCreateRequest
import de.vdrsuite.tv.core.domain.model.NativeTimerItem
import de.vdrsuite.tv.core.domain.model.NativeTimerUpdateRequest
import de.vdrsuite.tv.core.domain.model.SearchTimerCreateRequest
import de.vdrsuite.tv.core.domain.model.SearchTimerItem
import de.vdrsuite.tv.core.domain.model.SearchTimerUpdateRequest
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.TimerOperationOutcome

interface TimersRepository {
    suspend fun listNativeTimers(
        baseUrl: ServerBaseUrl,
        backendId: String,
    ): ApiResult<List<NativeTimerItem>>

    suspend fun createNativeTimer(
        baseUrl: ServerBaseUrl,
        request: NativeTimerCreateRequest,
    ): ApiResult<Unit>

    suspend fun createTimerFromEpg(
        baseUrl: ServerBaseUrl,
        backendId: String,
        channelId: String,
        event: EpgEventItem,
    ): ApiResult<TimerOperationOutcome>

    suspend fun updateNativeTimer(
        baseUrl: ServerBaseUrl,
        request: NativeTimerUpdateRequest,
    ): ApiResult<Unit>

    suspend fun deleteNativeTimer(
        baseUrl: ServerBaseUrl,
        backendId: String,
        timerId: String,
    ): ApiResult<Unit>

    suspend fun listSearchTimers(
        baseUrl: ServerBaseUrl,
        backendId: String,
    ): ApiResult<List<SearchTimerItem>>

    suspend fun createSearchTimer(
        baseUrl: ServerBaseUrl,
        request: SearchTimerCreateRequest,
    ): ApiResult<TimerOperationOutcome>

    suspend fun setSearchTimerActive(
        baseUrl: ServerBaseUrl,
        backendId: String,
        searchTimerId: String,
        active: Boolean,
    ): ApiResult<TimerOperationOutcome>

    suspend fun updateSearchTimer(
        baseUrl: ServerBaseUrl,
        request: SearchTimerUpdateRequest,
    ): ApiResult<TimerOperationOutcome>

    suspend fun deleteSearchTimer(
        baseUrl: ServerBaseUrl,
        backendId: String,
        searchTimerId: String,
    ): ApiResult<TimerOperationOutcome>
}
