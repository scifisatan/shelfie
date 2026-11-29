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
    private var sqlDriver: SqlDriver? = null

    suspend fun get(): ShelfieDatabase = mutex.withLock {
        database ?: factory.createDriver().let { d -> sqlDriver = d; ShelfieDatabase(d) }.also { database = it }
    }

    /** The raw driver, for sync's generic row reads and writes (and notifying query listeners after them). */
    suspend fun driver(): SqlDriver {
        get()
        return sqlDriver!!
    }
}
