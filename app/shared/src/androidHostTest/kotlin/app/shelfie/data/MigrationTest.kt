package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitCreate
import app.cash.sqldelight.async.coroutines.awaitMigrate
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.shelfie.db.ShelfieDatabase
import app.cash.sqldelight.async.coroutines.awaitAsOne
import app.cash.sqldelight.async.coroutines.awaitAsList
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
        assertEquals(4L, ShelfieDatabase.Schema.version)
    }

    /** Schema 3 had no sync clock. Migrating to 4 backfills every row's hlc and stamps later edits. */
    @Test
    fun schema3To4BackfillsClocksAndStampsEdits() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShelfieDatabase.Schema.awaitCreate(driver)
        // Reshape the fresh v4 DB back into v3.
        for (t in listOf("folder", "shelf_list", "item", "tag", "item_tag")) {
            driver.execute(null, "DROP TRIGGER ${t}_hlc_insert", 0)
            driver.execute(null, "DROP TRIGGER ${t}_hlc_update", 0)
            driver.execute(null, "ALTER TABLE $t DROP COLUMN hlc", 0)
        }
        driver.execute(null, "DROP TABLE hlc_clock", 0)
        driver.execute(null, "DROP TABLE sync_meta", 0)
        driver.execute(null, "INSERT INTO shelf_list(id, name, category, created_at, updated_at) VALUES ('l1', 'Films', 'movies', 1, 700)", 0)
        driver.execute(null, "INSERT INTO item(id, list_id, category, title, status, last_interaction_at, created_at, updated_at) VALUES ('i1', 'l1', 'movies', 'Heat', 'planned', 1, 1, 900)", 0)
        driver.execute(null, "INSERT INTO tag(id, name, created_at, updated_at) VALUES ('t1', 'Fav', 1, 1)", 0)
        driver.execute(null, "INSERT INTO item_tag(id, item_id, tag_id, created_at, updated_at) VALUES ('random-uuid', 'i1', 't1', 1, 1)", 0)

        ShelfieDatabase.Schema.awaitMigrate(driver, 3, 4)

        val db = ShelfieDatabase(driver)
        val item = db.itemQueries.selectById("i1").awaitAsOne()
        assertTrue(Regex("""000000000000900-00000-[0-9a-f]{8}""").matches(item.hlc), item.hlc)
        var linkId = ""
        driver.executeQuery(null, "SELECT id FROM item_tag", { c -> c.next(); linkId = c.getString(0)!!; app.cash.sqldelight.db.QueryResult.Unit }, 0)
        assertEquals("i1:t1", linkId)
        // The clock starts after the newest row, and an edit gets a later stamp.
        db.itemQueries.setNotes(notes = "x", updatedAt = 950, id = "i1")
        val edited = db.itemQueries.selectById("i1").awaitAsOne().hlc
        assertTrue(edited > item.hlc && edited.startsWith("000000000000950-00000-"), edited)
        db.itemQueries.setNotes(notes = "y", updatedAt = 100, id = "i1") // device clock went backwards
        val later = db.itemQueries.selectById("i1").awaitAsOne().hlc
        assertTrue(later > edited && later.startsWith("000000000000950-00001-"), later)
    }
}
