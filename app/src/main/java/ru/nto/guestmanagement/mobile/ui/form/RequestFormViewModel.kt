package ru.nto.guestmanagement.mobile.ui.form

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import java.time.LocalDate
import java.time.LocalTime
import java.time.chrono.IsoEra
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.TimeProvider

internal enum class RequestFormField {
    FULL_NAME, PHONE, ORGANIZATION, PURPOSE, DATE, TIME_FROM, TIME_TO,
}

internal data class RequestFormUiState(
    val values: Map<RequestFormField, String> = emptyMap(),
    val errors: Map<RequestFormField, Int> = emptyMap(),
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

    private var hasAttemptedSubmit = false

    fun edit(field: RequestFormField, value: String) {
        val values = state.values + (field to value)
        state = RequestFormUiState(values, if (hasAttemptedSubmit) validate(values) else emptyMap())
    }

    fun submit() {
        hasAttemptedSubmit = true
        state = state.copy(errors = validate(state.values))
    }

    private fun validate(values: Map<RequestFormField, String>): Map<RequestFormField, Int> = buildMap {
        fun value(field: RequestFormField) = values[field].orEmpty().trim()

        if (value(RequestFormField.FULL_NAME).length !in 5..150) {
            put(RequestFormField.FULL_NAME, R.string.form_error_full_name)
        }
        if (!phonePattern.matches(value(RequestFormField.PHONE))) {
            put(RequestFormField.PHONE, R.string.form_error_phone)
        }
        if (value(RequestFormField.ORGANIZATION).length > 150) {
            put(RequestFormField.ORGANIZATION, R.string.form_error_organization)
        }
        if (value(RequestFormField.PURPOSE).length !in 5..200) {
            put(RequestFormField.PURPOSE, R.string.form_error_purpose)
        }

        val date = parseField { LocalDate.parse(value(RequestFormField.DATE), dateFormat) }
        val timeFrom = parseField { LocalTime.parse(value(RequestFormField.TIME_FROM), timeFormat) }
        val timeTo = parseField { LocalTime.parse(value(RequestFormField.TIME_TO), timeFormat) }

        if (date == null) {
            put(RequestFormField.DATE, R.string.form_error_date)
        }
        if (timeFrom == null) {
            put(RequestFormField.TIME_FROM, R.string.form_error_time_from_format)
        } else if (date != null && date.atTime(timeFrom).isBefore(timeProvider.now())) {
            put(RequestFormField.TIME_FROM, R.string.form_error_time_from_past)
        }
        if (timeTo == null) {
            put(RequestFormField.TIME_TO, R.string.form_error_time_to_format)
        } else if (timeFrom != null && !timeTo.isAfter(timeFrom)) {
            put(RequestFormField.TIME_TO, R.string.form_error_time_to_order)
        }
    }
}

private inline fun <T> parseField(parse: () -> T): T? = try {
    parse()
} catch (_: DateTimeParseException) {
    null
}
