package app.shelfie.ui.components

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlin.time.Clock

fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

/** "Today", "Tomorrow", "Yesterday", else "Sat, Dec 6" (with the year when it isn't this year). */
fun formatDay(date: LocalDate, today: LocalDate = today()): String = when (date) {
    today -> "Today"
    today.plus(1, DateTimeUnit.DAY) -> "Tomorrow"
    today.plus(-1, DateTimeUnit.DAY) -> "Yesterday"
    else -> {
        val dow = date.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)
        val month = date.month.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)
        "$dow, $month ${date.day}" + if (date.year != today.year) ", ${date.year}" else ""
    }
}

fun monthName(month: Int, short: Boolean = false): String {
    val name = kotlinx.datetime.Month.entries[month - 1].name.lowercase().replaceFirstChar { it.uppercase() }
    return if (short) name.take(3) else name
}

/** Noon local time on [date]: a stable instant for a hand-picked day, whatever the time zone does. */
fun LocalDate.toNoonMillis(zone: TimeZone = TimeZone.currentSystemDefault()): Long =
    atTime(LocalTime(12, 0)).toInstant(zone).toEpochMilliseconds()

fun millisToDate(millis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): LocalDate =
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone).date

/** Material 3 date picker in a dialog. The picker works in UTC midnights; we convert to [LocalDate]. */
@Composable
fun DatePickDialog(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atTime(LocalTime(0, 0)).toInstant(TimeZone.UTC).toEpochMilliseconds(),
        yearRange = 1900..today().year,
        selectableDates = object : SelectableDates {
            // No finishing things in the future.
            override fun isSelectableDate(utcTimeMillis: Long) =
                Instant.fromEpochMilliseconds(utcTimeMillis).toLocalDateTime(TimeZone.UTC).date <= today()
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let { onPick(Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date) }
                },
                enabled = state.selectedDateMillis != null,
            ) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(state = state)
    }
}
