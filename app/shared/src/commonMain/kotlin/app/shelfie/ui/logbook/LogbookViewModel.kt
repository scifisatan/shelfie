package app.shelfie.ui.logbook

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.LogbookRepository
import app.shelfie.model.LogEntry
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

data class LogbookDay(val date: LocalDate, val entries: List<LogEntry>)

class LogbookViewModel(repository: LogbookRepository) : ViewModel() {
    /** Entries grouped by local calendar day, newest first. null while loading. */
    val days: StateFlow<List<LogbookDay>?> = repository.observeRecent()
        .map { entries -> groupByDay(entries, TimeZone.currentSystemDefault()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    companion object {
        fun groupByDay(entries: List<LogEntry>, zone: TimeZone): List<LogbookDay>? =
            entries
                .groupBy { Instant.fromEpochMilliseconds(it.occurredAt).toLocalDateTime(zone).date }
                .map { (date, list) -> LogbookDay(date, list) }
    }
}
