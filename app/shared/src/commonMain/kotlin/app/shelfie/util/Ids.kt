package app.shelfie.util

import kotlin.time.Clock
import kotlin.uuid.Uuid

/** Time-ordered UUIDv7 string ids, safe to generate offline on any device (used as sync keys). */
fun newId(): String = Uuid.generateV7().toString()

/** Rounds to the nearest 0.5 and clamps to 0.5..5.0; `null` clears the rating. */
fun normalizeRating(value: Double?): Double? {
    if (value == null || value <= 0.0) return null
    val rounded = kotlin.math.round(value * 2.0) / 2.0
    return rounded.coerceIn(0.5, 5.0)
}

/** Injectable wall clock so tests can control timestamps. */
fun interface WallClock {
    fun nowMillis(): Long

    companion object {
        val System = WallClock { Clock.System.now().toEpochMilliseconds() }
    }
}
