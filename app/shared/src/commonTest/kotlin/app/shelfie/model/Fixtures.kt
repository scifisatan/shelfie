package app.shelfie.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant

fun testItem(
    id: String,
    category: Category = Category.MOVIES,
    status: ItemStatus = ItemStatus.PLANNED,
    createdAt: Long = 0,
    completedAt: Long? = null,
    startedAt: Long? = null,
    rating: Double? = null,
) = Item(
    id = id, listId = "l", category = category, title = id, subtitle = null, year = null, imageUrl = null,
    link = null, externalId = null, source = null, status = status, rating = rating, notes = null, pinned = false,
    position = 0, completedAt = completedAt, lastInteractionAt = 0, createdAt = createdAt, updatedAt = 0,
    startedAt = startedAt,
)

/** Noon UTC on [date], so the entry falls on that day in the UTC zone used by these tests. */
fun noon(date: LocalDate) = date.atTime(LocalTime(12, 0)).toInstant(TimeZone.UTC).toEpochMilliseconds()
