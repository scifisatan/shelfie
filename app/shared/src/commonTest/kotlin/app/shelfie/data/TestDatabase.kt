package app.shelfie.data

import app.cash.sqldelight.db.SqlDriver
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.util.WallClock

/** In-memory driver with the schema created, or null where no synchronous in-memory driver exists (wasm). */
expect suspend fun createTestDriver(): SqlDriver?

/** Deterministic clock: every call advances by one millisecond. */
class FakeClock(var now: Long = 1_000L) : WallClock {
    override fun nowMillis(): Long = now++
}

class TestEnv(driver: SqlDriver, val clock: FakeClock = FakeClock()) {
    val databases = DatabaseProvider { driver }
    val folders = FolderRepository(databases, clock)
    val lists = ListRepository(databases, clock)
    val items = ItemRepository(databases, clock)
    val tags = TagRepository(databases, clock)
    val logbook = LogbookRepository(databases)
}
