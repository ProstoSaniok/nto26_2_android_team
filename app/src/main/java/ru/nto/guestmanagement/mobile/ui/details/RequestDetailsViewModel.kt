package ru.nto.guestmanagement.mobile.ui.details

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.ApiResult
import ru.nto.guestmanagement.mobile.data.RequestStatus
import ru.nto.guestmanagement.mobile.data.RequestsApi
import ru.nto.guestmanagement.mobile.di.AppContainer
import ru.nto.guestmanagement.mobile.ui.refresh.RefreshGate

internal class RequestDetailsViewModel(container: AppContainer, private val requestId: Long) : ViewModel() {
    private val api = RequestsApi(container.httpClient)
    private val session = container.session
    private val refreshGate = RefreshGate()
    private var resumeRefreshPending = false

    var state by mutableStateOf(RequestDetailsUiState(isLoading = true))
        private set

    var sessionExpired by mutableStateOf(false)
        private set

    val canCancel: Boolean
        get() = !sessionExpired && !state.isLoading && !state.isCancelling &&
            state.request?.status == RequestStatus.PENDING && state.cancelError != R.string.details_cancel_conflict

    fun refreshOnResume() {
        if (sessionExpired) return

        resumeRefreshPending = true
        refresh()
    }

    fun refresh() {
        if (sessionExpired) return

        launchOperation(::refreshDetails)
    }

    fun confirmCancel() {
        if (!canCancel) return

        launchOperation {
            state = state.copy(isCancelling = true)
            try {
                val code = session.current()
                val result = if (code == null) ApiResult.Unauthorized else api.cancel(code, requestId)
                coroutineContext.ensureActive()
                when (result) {
                    is ApiResult.Success -> state = state.copy(
                        request = result.value,
                        loadFailed = false,
                        cancelError = null,
                    )
                    is ApiResult.Conflict -> {
                        state = state.copy(cancelError = R.string.details_cancel_conflict)
                        loadDetails()
                    }
                    ApiResult.Unauthorized -> expireSession()
                    else -> state = state.copy(cancelError = R.string.details_cancel_other)
                }
            } catch (_: IOException) {
                coroutineContext.ensureActive()
                state = state.copy(cancelError = R.string.details_cancel_other)
            } finally {
                state = state.copy(isCancelling = false)
            }
        }
    }

    private fun launchOperation(block: suspend () -> Unit) {
        refreshGate.launch(viewModelScope) {
            block()
            while (resumeRefreshPending && !sessionExpired) {
                refreshDetails()
            }
        }
    }

    private suspend fun refreshDetails() {
        state = state.copy(isLoading = true)
        try {
            loadDetails()
        } finally {
            state = state.copy(isLoading = false)
        }
    }

    private suspend fun loadDetails() {
        resumeRefreshPending = false
        try {
            val code = session.current()
            val result = if (code == null) ApiResult.Unauthorized else api.get(code, requestId)
            coroutineContext.ensureActive()
            when (result) {
                is ApiResult.Success -> state = state.copy(request = result.value, loadFailed = false)
                ApiResult.Unauthorized -> expireSession()
                else -> state = state.copy(loadFailed = true)
            }
        } catch (_: IOException) {
            coroutineContext.ensureActive()
            state = state.copy(loadFailed = true)
        }
    }

    private suspend fun expireSession() {
        session.clear()
        sessionExpired = true
    }
}
