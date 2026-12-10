package ru.nto.guestmanagement.mobile.ui.list

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import ru.nto.guestmanagement.mobile.data.ApiResult
import ru.nto.guestmanagement.mobile.data.RequestStatus
import ru.nto.guestmanagement.mobile.data.RequestSummary
import ru.nto.guestmanagement.mobile.data.RequestsApi
import ru.nto.guestmanagement.mobile.di.AppContainer
import ru.nto.guestmanagement.mobile.ui.refresh.RefreshGate

internal enum class ListExit { LOGOUT, SESSION_EXPIRED }

internal data class RequestListState(
    val status: RequestStatus? = null,
    val requests: List<RequestSummary>? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val endingSession: Boolean = false,
    val exit: ListExit? = null,
)

internal class RequestListViewModel(container: AppContainer) : ViewModel() {
    private val api = RequestsApi(container.httpClient)
    private val session = container.session
    private var refreshGate = RefreshGate()
    private var resumeRefreshPending = false

    var state by mutableStateOf(RequestListState())
        private set

    fun selectStatus(status: RequestStatus?) {
        if (state.endingSession || state.status == status) return

        refreshGate.cancel()
        // A new filter can load even while the cancelled request is unwinding.
        refreshGate = RefreshGate()
        state = RequestListState(status = status)
        refresh()
    }

    fun refresh() {
        if (state.endingSession) return

        val gate = refreshGate
        val status = state.status
        gate.launch(viewModelScope) {
            state = state.copy(loading = true)
            try {
                do {
                    resumeRefreshPending = false
                    loadRequests(status)
                } while (resumeRefreshPending && gate === refreshGate && !state.endingSession)
            } finally {
                if (gate === refreshGate) state = state.copy(loading = false)
            }
        }
    }

    fun refreshOnResume() {
        if (state.endingSession) return

        resumeRefreshPending = true
        refresh()
    }

    private suspend fun loadRequests(status: RequestStatus?) {
        try {
            val code = session.current()
            val result = if (code == null) ApiResult.Unauthorized else api.list(code, status)
            coroutineContext.ensureActive()
            when (result) {
                is ApiResult.Success -> state = state.copy(requests = result.value, failed = false)
                ApiResult.Unauthorized -> endSession(ListExit.SESSION_EXPIRED)
                else -> state = state.copy(failed = true)
            }
        } catch (_: IOException) {
            coroutineContext.ensureActive()
            state = state.copy(failed = true)
        }
    }

    fun logout() {
        if (state.endingSession) return

        refreshGate.cancel()
        viewModelScope.launch { endSession(ListExit.LOGOUT) }
    }

    private suspend fun endSession(exit: ListExit) {
        state = state.copy(endingSession = true)
        try {
            session.clear()
            state = state.copy(exit = exit)
        } catch (_: IOException) {
            state = state.copy(endingSession = false, failed = true)
        }
    }
}
