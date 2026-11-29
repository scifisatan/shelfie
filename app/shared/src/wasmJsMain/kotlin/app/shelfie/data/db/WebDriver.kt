package app.shelfie.data.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.worker.WebWorkerDriver
import app.shelfie.db.ShelfieDatabase
import org.w3c.dom.Worker

// Bundled by webpack from the local npm package in shared/sqlite-worker (SQLite WASM + OPFS).
@OptIn(ExperimentalWasmJsInterop::class)
private fun createSqliteWorker(): Worker =
    js("""new Worker(new URL("shelfie-sqlite-worker/sqlite.worker.js", import.meta.url), { type: "module" })""")

suspend fun createWebDriver(): SqlDriver {
    val driver = WebWorkerDriver(createSqliteWorker())
    driver.createOrMigrate(ShelfieDatabase.Schema)
    return driver
}

/** The DB persists across reloads (OPFS), so track the schema version with PRAGMA user_version. */
private suspend fun SqlDriver.createOrMigrate(schema: SqlSchema<QueryResult.AsyncValue<Unit>>) {
    val current = executeQuery(
        identifier = null,
        sql = "PRAGMA user_version;",
        mapper = { cursor -> QueryResult.AsyncValue { if (cursor.next().await()) cursor.getLong(0) ?: 0L else 0L } },
        parameters = 0,
    ).await()
    if (current == schema.version) return
    if (current == 0L) {
        schema.create(this).await()
    } else {
        schema.migrate(this, current, schema.version).await()
    }
    execute(null, "PRAGMA user_version = ${schema.version};", 0).await()
}
