package app.shelfie.ui.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.ItemRepository
import app.shelfie.model.Category
import app.shelfie.model.Timeline
import app.shelfie.model.TimelineView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.TimeZone

data class TimelineUiState(
    val loading: Boolean = true,
    val view: TimelineView? = null,
    val category: Category? = null,
)

class TimelineViewModel(items: ItemRepository) : ViewModel() {
    private val category = MutableStateFlow<Category?>(null)
    private val year = MutableStateFlow<Int?>(null)

    val state: StateFlow<TimelineUiState> = combine(items.observeTimeline(), category, year) { all, c, y ->
        TimelineUiState(loading = false, view = Timeline.build(all, c, y, TimeZone.currentSystemDefault()), category = c)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimelineUiState())

    fun setCategory(value: Category?) { category.value = value }
    fun setYear(value: Int) { year.value = value }
}
