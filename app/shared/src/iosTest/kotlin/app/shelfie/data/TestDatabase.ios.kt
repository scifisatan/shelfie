package app.shelfie.data

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.inMemoryDriver
import app.shelfie.db.ShelfieDatabase

actual suspend fun createTestDriver(): SqlDriver? = inMemoryDriver(ShelfieDatabase.Schema.synchronous())
