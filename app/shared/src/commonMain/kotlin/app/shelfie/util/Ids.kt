package app.shelfie.util

import kotlin.time.Clock
import kotlin.uuid.Uuid

/** Time-ordered UUIDv7 string ids, safe to generate offline on any device (used as sync keys). */
fun newId(): String = Uuid.generateV7().toString()

fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()
