package ru.nto.guestmanagement.mobile.ui.form

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.chrono.IsoEra
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.ApiResult
import ru.nto.guestmanagement.mobile.data.CreateRequestBody
import ru.nto.guestmanagement.mobile.data.RequestsApi
import ru.nto.guestmanagement.mobile.data.TimeProvider
import ru.nto.guestmanagement.mobile.data.toApi
import ru.nto.guestmanagement.mobile.di.AppContainer

internal enum class RequestFormField {
    FULL_NAME, PHONE, ORGANIZATION, PURPOSE, DATE, TIME_FROM, TIME_TO,
}

internal data class RequestFormUiState(
    val values: Map<RequestFormField, String> = emptyMap(),
    val errors: Map<RequestFormField, Int> = emptyMap(),
)

internal enum class RequestFormExit { CREATED, SESSION_EXPIRED }

private data class FormValidation(
    val errors: Map<RequestFormField, Int>,
    val validFrom: LocalDateTime?,
    val validTo: LocalDateTime?,
)

private val serverFields = mapOf(
    "fullName" to RequestFormField.FULL_NAME,
    "phone" to RequestFormField.PHONE,
    "organization" to RequestFormField.ORGANIZATION,
    "purpose" to RequestFormField.PURPOSE,
    "validFrom" to RequestFormField.TIME_FROM,
    "validTo" to RequestFormField.TIME_TO,
)

private val phonePattern = Regex("\\+7[0-9]{10}")
private val dateFormat = DateTimeFormatterBuilder()
    .appendPattern("dd.MM.")
    .appendValue(ChronoField.YEAR_OF_ERA, 4)
    .parseDefaulting(ChronoField.ERA, IsoEra.CE.value.toLong())
    .toFormatter(Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)

internal class RequestFormViewModel(private val timeProvider: TimeProvider) : ViewModel() {
    var state by mutableStateOf(RequestFormUiState())
        private set

    var submission by mutableStateOf(RequestFormSubmissionUiState())
        private set

    var exit by mutableStateOf<RequestFormExit?>(null)
        private set

    private var hasAttemptedSubmit = false
    private val fieldsEditedWhileSubmitting = mutableSetOf<RequestFormField>()

    fun edit(field: RequestFormField, value: String) {
        if (state.values[field].orEmpty() == value) return
        if (submission.isSubmitting) fieldsEditedWhileSubmitting.add(field)
        val values = state.values + (field to value)
        state = RequestFormUiState(values, if (hasAttemptedSubmit) validate(values).errors else emptyMap())
        submission = submission.copy(fieldErrors = submission.fieldErrors - field)
    }

    fun submit() {
        validateSubmission()
    }

    fun submit(container: AppContainer) {
        if (submission.isSubmitting || exit != null) return
        val validation = validateSubmission()
        if (validation.errors.isNotEmpty()) return
        val validFrom = validation.validFrom ?: return
        val validTo = validation.validTo ?: return
        val values = state.values
        val body = CreateRequestBody(
            fullName = values.normalized(RequestFormField.FULL_NAME),
            phone = values.normalizedPhone(),
            organization = values.normalized(RequestFormField.ORGANIZATION).ifEmpty { null },
            purpose = values.normalized(RequestFormField.PURPOSE),
            validFrom = validFrom.toApi(),
            validTo = validTo.toApi(),
        )
        fieldsEditedWhileSubmitting.clear()
        submission = RequestFormSubmissionUiState(isSubmitting = true)
        viewModelScope.launch {
            try {
                val code = container.session.current()
                val result = if (code == null) ApiResult.Unauthorized
                else RequestsApi(container.httpClient).create(code, body)
                coroutineContext.ensureActive()
                when (result) {
                    is ApiResult.Success -> exit = RequestFormExit.CREATED
                    ApiResult.Unauthorized -> {
                        container.session.clear()
                        exit = RequestFormExit.SESSION_EXPIRED
                    }
                    is ApiResult.FieldErrors -> showFieldErrors(result.errors)
                    is ApiResult.Conflict -> showCommonError(R.string.form_error_duplicate)
                    ApiResult.Network, ApiResult.NotFound, is ApiResult.Failure ->
                        showCommonError(R.string.form_error_other)
                }
            } catch (_: IOException) {
                coroutineContext.ensureActive()
                showCommonError(R.string.form_error_other)
            } finally {
                submission = submission.copy(isSubmitting = false)
            }
        }
    }

    private fun showFieldErrors(errors: Map<String, String>) {
        val fieldErrors = buildMap {
            for ((key, message) in errors) {
                val field = serverFields[key] ?: continue
                if (field !in fieldsEditedWhileSubmitting) put(field, message)
            }
        }
        submission = submission.copy(fieldErrors = fieldErrors)
        if (errors.keys.none { it in serverFields }) showCommonError(R.string.form_error_other)
    }

    private fun showCommonError(message: Int) {
        submission = submission.copy(commonError = message)
    }

    private fun validateSubmission(): FormValidation {
        hasAttemptedSubmit = true
        val validation = validate(state.values)
        state = state.copy(errors = validation.errors)
        return validation
    }

    private fun validate(values: Map<RequestFormField, String>): FormValidation {
        fun value(field: RequestFormField) = values.normalized(field)
        fun codePointLength(field: RequestFormField) = value(field).let { it.codePointCount(0, it.length) }

        val date = parseField { LocalDate.parse(value(RequestFormField.DATE), dateFormat) }
        val timeFrom = parseField { LocalTime.parse(value(RequestFormField.TIME_FROM), timeFormat) }
        val timeTo = parseField { LocalTime.parse(value(RequestFormField.TIME_TO), timeFormat) }
        val validFrom = timeFrom?.let { date?.atTime(it) }
        val validTo = timeTo?.let { date?.atTime(it) }

        val errors = buildMap {
            if (codePointLength(RequestFormField.FULL_NAME) !in 5..150) {
                put(RequestFormField.FULL_NAME, R.string.form_error_full_name)
            }
            if (!phonePattern.matches(values.normalizedPhone())) {
                put(RequestFormField.PHONE, R.string.form_error_phone)
            }
            if (codePointLength(RequestFormField.ORGANIZATION) > 150) {
                put(RequestFormField.ORGANIZATION, R.string.form_error_organization)
            }
            if (codePointLength(RequestFormField.PURPOSE) !in 5..200) {
                put(RequestFormField.PURPOSE, R.string.form_error_purpose)
            }
            if (date == null) {
                put(RequestFormField.DATE, R.string.form_error_date)
            }
            if (timeFrom == null) {
                put(RequestFormField.TIME_FROM, R.string.form_error_time_from_format)
            } else if (validFrom != null && validFrom.isBefore(timeProvider.now())) {
                put(RequestFormField.TIME_FROM, R.string.form_error_time_from_past)
            }
            if (timeTo == null) {
                put(RequestFormField.TIME_TO, R.string.form_error_time_to_format)
            } else if (timeFrom != null && !timeTo.isAfter(timeFrom)) {
                put(RequestFormField.TIME_TO, R.string.form_error_time_to_order)
            }
        }
        return FormValidation(errors, validFrom, validTo)
    }
}

private fun Map<RequestFormField, String>.normalized(field: RequestFormField) = get(field).orEmpty().trim()

private fun Map<RequestFormField, String>.normalizedPhone(): String {
    val phone = normalized(RequestFormField.PHONE)
    return if (phone.startsWith('+')) phone else "+7$phone"
}

private inline fun <T> parseField(parse: () -> T): T? = try {
    parse()
} catch (_: DateTimeParseException) {
    null
}
