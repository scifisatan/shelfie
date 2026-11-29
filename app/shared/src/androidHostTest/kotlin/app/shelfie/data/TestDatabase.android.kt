package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitCreate
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.shelfie.db.ShelfieDatabase

actual suspend fun createTestDriver(): SqlDriver? =
    JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { ShelfieDatabase.Schema.awaitCreate(it) }
