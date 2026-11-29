package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitCreate
import app.cash.sqldelight.async.coroutines.awaitMigrate
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.shelfie.db.ShelfieDatabase
import app.cash.sqldelight.async.coroutines.awaitAsOne
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Schema 2 (M2) had log_entry and no item.started_at. Migrating to 3 must keep every item. */
class MigrationTest {
    @Test
    fun schema2To3KeepsItemsAddsStartedAtDropsLogbook() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShelfieDatabase.Schema.awaitCreate(driver)
        // Reshape the fresh v3 DB back into v2.
        driver.execute(null, "ALTER TABLE item DROP COLUMN started_at", 0)
        driver.execute(null, "CREATE TABLE log_entry (id TEXT NOT NULL PRIMARY KEY, item_id TEXT NOT NULL, list_id TEXT NOT NULL, kind TEXT NOT NULL, status TEXT, rating REAL, occurred_at INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, dirty INTEGER NOT NULL DEFAULT 1)", 0)
        driver.execute(null, "CREATE INDEX log_entry_occurred ON log_entry(occurred_at)", 0)
        driver.execute(null, "CREATE INDEX log_entry_item ON log_entry(item_id)", 0)
        driver.execute(null, "INSERT INTO shelf_list(id, name, category, created_at, updated_at) VALUES ('l1', 'Films', 'movies', 1, 1)", 0)
        driver.execute(null, "INSERT INTO item(id, list_id, category, title, status, completed_at, last_interaction_at, created_at, updated_at) VALUES ('i1', 'l1', 'movies', 'Heat', 'completed', 500, 500, 1, 1)", 0)
        driver.execute(null, "INSERT INTO log_entry(id, item_id, list_id, kind, occurred_at, created_at, updated_at) VALUES ('e1', 'i1', 'l1', 'status', 500, 1, 1)", 0)

        ShelfieDatabase.Schema.awaitMigrate(driver, 2, 3)

        val columns = mutableListOf<String>()
        driver.executeQuery(null, "PRAGMA table_info(item)", { c ->
            while (c.next().value) columns += c.getString(1)!!
            app.cash.sqldelight.db.QueryResult.Unit
        }, 0)
        assertTrue("started_at" in columns)
        val tables = mutableListOf<String>()
        driver.executeQuery(null, "SELECT name FROM sqlite_master WHERE type = 'table'", { c ->
            while (c.next().value) tables += c.getString(0)!!
            app.cash.sqldelight.db.QueryResult.Unit
        }, 0)
        assertFalse("log_entry" in tables)

        val item = ShelfieDatabase(driver).itemQueries.selectById("i1").awaitAsOne()
        assertEquals("Heat", item.title)
        assertEquals(500L, item.completed_at)
        assertEquals(null, item.started_at)
        assertEquals(3L, ShelfieDatabase.Schema.version)
    }
}
