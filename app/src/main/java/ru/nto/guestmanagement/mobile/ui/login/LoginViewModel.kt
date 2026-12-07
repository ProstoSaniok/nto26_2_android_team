package ru.nto.guestmanagement.mobile.ui.login

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.launch
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.ApiResult
import ru.nto.guestmanagement.mobile.data.RequestsApi
import ru.nto.guestmanagement.mobile.di.AppContainer

private val employeeCodePattern = Regex("[A-Za-z0-9]{4}")

internal enum class LoginStatus {
    RESTORING_SESSION, READY, SUBMITTING, SIGNED_IN,
}

internal enum class LoginError(@get:StringRes val messageRes: Int) {
    UNKNOWN_CODE(R.string.login_error_unknown_code),
    NETWORK(R.string.login_error_network),
    OTHER(R.string.login_error_other),
}

internal data class LoginUiState(
    val code: String = "",
    val status: LoginStatus = LoginStatus.RESTORING_SESSION,
    val error: LoginError? = null,
) {
    val canSubmit: Boolean
        get() = status == LoginStatus.READY && employeeCodePattern.matches(code)
}

internal class LoginViewModel(private val container: AppContainer) : ViewModel() {
    private val api = RequestsApi(container.httpClient)

    var state by mutableStateOf(LoginUiState())
        private set

    init {
        viewModelScope.launch {
            state = try {
                if (container.session.current() == null) {
                    state.copy(status = LoginStatus.READY)
                } else {
                    state.copy(status = LoginStatus.SIGNED_IN)
                }
            } catch (_: IOException) {
                state.copy(status = LoginStatus.READY, error = LoginError.OTHER)
            }
        }
    }

    fun editCode(code: String) {
        if (state.status != LoginStatus.READY) return
        state = state.copy(code = code, error = null)
    }

    fun submit() {
        if (!state.canSubmit) return

        val code = state.code
        state = state.copy(status = LoginStatus.SUBMITTING, error = null)
        viewModelScope.launch {
            val error = when (api.auth(code)) {
                is ApiResult.Success -> try {
                    container.session.save(code)
                    null
                } catch (_: IOException) {
                    LoginError.OTHER
                }
                ApiResult.Unauthorized -> LoginError.UNKNOWN_CODE
                ApiResult.Network -> LoginError.NETWORK
                else -> LoginError.OTHER
            }
            state = state.copy(
                status = if (error == null) LoginStatus.SIGNED_IN else LoginStatus.READY,
                error = error,
            )
        }
    }
}
