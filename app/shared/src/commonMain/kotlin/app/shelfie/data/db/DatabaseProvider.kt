package app.shelfie.data.db

import app.cash.sqldelight.db.SqlDriver
import app.shelfie.db.ShelfieDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Creates the platform [SqlDriver] with the schema created/migrated. Suspends because the web driver is async. */
fun interface DriverFactory {
    suspend fun createDriver(): SqlDriver
}

/** Lazily opens the database once; safe to call from anywhere. */
class DatabaseProvider(private val factory: DriverFactory) {
    private val mutex = Mutex()
    private var database: ShelfieDatabase? = null

    suspend fun get(): ShelfieDatabase = mutex.withLock {
        database ?: ShelfieDatabase(factory.createDriver()).also { database = it }
    }
}
