package app.shelfie.data.sync

import app.cash.sqldelight.async.coroutines.awaitAsOne
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.util.WallClock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** What one [SyncEngine.sync] did. */
data class SyncReport(val pushed: Int, val pulled: Int, val applied: Int, val cursor: Long)

/**
 * Two-way sync of the local database with the account's copy on the Worker.
 *
 * Every local edit sets `dirty = 1`, and a trigger stamps the row's hybrid logical clock (see Sync.sq).
 * A sync pushes dirty rows (at most [batchSize] per request), clears `dirty` on rows the server took
 * that haven't changed since they were read, and applies the rows the server returns: a remote row
 * replaces the local one only if its clock is newer (last write wins, per row), and it is written with
 * `dirty = 0` so it isn't pushed back. It repeats until nothing is dirty and the pull has caught up.
 */
class SyncEngine(
    private val databases: DatabaseProvider,
    private val transport: SyncTransport,
    private val clock: WallClock,
    private val batchSize: Int = 500,
) {
    private val mutex = Mutex()

    /** Pushes local changes and pulls remote ones until both sides are caught up. One sync at a time. */
    suspend fun sync(): SyncReport = mutex.withLock {
        val db = databases.get()
        val driver = databases.driver()
        var cursor = db.syncQueries.getMeta(CURSOR).awaitAsOneOrNull()?.toLongOrNull() ?: 0L
        var pushed = 0
        var pulled = 0
        var applied = 0
        var followUps = 0
        // Bounded so a misbehaving server can't keep the device busy forever.
        repeat(MAX_ROUNDS) {
            val outgoing = readDirty(driver)
            val response = transport.sync(
                SyncRequest(cursor = cursor, changes = outgoing.mapValues { (_, rows) -> rows.map { it.json } }),
            )
            var appliedNow = 0
            db.transaction {
                for ((table, rows) in outgoing) for (row in rows) clearDirty(driver, table, row.id, row.hlc)
                appliedNow = applyRemote(driver, response.changes)
                db.syncQueries.setMeta(CURSOR, response.cursor.toString())
            }
            val outCount = outgoing.values.sumOf { it.size }
            pushed += outCount
            pulled += response.changes.values.sumOf { it.size }
            applied += appliedNow
            cursor = response.cursor
            if (outCount > 0 || appliedNow > 0) driver.notifyListeners(*SYNC_TABLE_NAMES)
            // Caught up, unless edits arrived while the request was out (a couple more rounds pick those up;
            // after that the next scheduled sync does).
            val caughtUp = outCount < batchSize && !response.hasMore
            if (caughtUp && (db.syncQueries.countDirty().awaitAsOne() == 0L || ++followUps > 2)) {
                db.syncQueries.setMeta(LAST_SYNCED, clock.nowMillis().toString())
                return@withLock SyncReport(pushed, pulled, applied, cursor)
            }
        }
        error("Sync didn't finish after $MAX_ROUNDS rounds")
    }

    /**
     * After signing in: every local row is queued for upload (keeping its clock, so it doesn't beat newer
     * edits already in the account) and the pull starts from the beginning, so this device merges with
     * whatever the account already holds.
     */
    suspend fun prepareForAccount(accountId: String) = mutex.withLock {
        val db = databases.get()
        val driver = databases.driver()
        db.transaction {
            db.syncQueries.setMeta(HLC_PAUSED, "1")
            for (table in SYNC_TABLES) driver.execute(null, "UPDATE ${table.name} SET dirty = 1 WHERE dirty = 0", 0).await()
            db.syncQueries.deleteMeta(HLC_PAUSED)
            db.syncQueries.deleteMeta(CURSOR)
            db.syncQueries.deleteMeta(LAST_SYNCED)
            db.syncQueries.setMeta(ACCOUNT, accountId)
        }
        driver.notifyListeners(*SYNC_TABLE_NAMES)
    }

    /** The account this device's data was last merged with, if any. */
    suspend fun accountId(): String? = databases.get().syncQueries.getMeta(ACCOUNT).awaitAsOneOrNull()

    /**
     * After signing out. [removeData]: wipe the user's lists from this device (provider caches stay);
     * otherwise keep everything, and it is uploaded again on the next sign-in.
     */
    suspend fun forgetAccount(removeData: Boolean) = mutex.withLock {
        val db = databases.get()
        val driver = databases.driver()
        db.transaction {
            db.syncQueries.deleteMeta(CURSOR)
            db.syncQueries.deleteMeta(LAST_SYNCED)
            db.syncQueries.deleteMeta(ACCOUNT)
            db.syncQueries.deletePublic()
            if (removeData) {
                for (table in SYNC_TABLES.reversed()) driver.execute(null, "DELETE FROM ${table.name}", 0).await()
                driver.execute(null, "DELETE FROM tv_episode", 0).await()
                driver.execute(null, "DELETE FROM tv_season", 0).await()
            }
        }
        driver.notifyListeners(*SYNC_TABLE_NAMES, "tv_season", "tv_episode")
    }

    suspend fun lastSyncedAt(): Long? =
        databases.get().syncQueries.getMeta(LAST_SYNCED).awaitAsOneOrNull()?.toLongOrNull()

    suspend fun pendingChanges(): Long = databases.get().syncQueries.countDirty().awaitAsOne()

    // ---- rows ----

    private class OutRow(val id: String, val hlc: String, val json: JsonObject)

    private suspend fun readDirty(driver: SqlDriver): Map<String, List<OutRow>> {
        val out = linkedMapOf<String, List<OutRow>>()
        var budget = batchSize
        for (table in SYNC_TABLES) {
            if (budget <= 0) break
            val cols = table.columns
            val rows = driver.executeQuery(
                null,
                "SELECT ${cols.joinToString { it.name }} FROM ${table.name} WHERE dirty = 1 AND hlc != '' LIMIT ?",
                { cursor -> readAll(cursor) { c -> readRow(c, cols) } },
                1,
            ) { bindLong(0, budget.toLong()) }.await()
            if (rows.isNotEmpty()) {
                out[table.name] = rows
                budget -= rows.size
            }
        }
        return out
    }

    private fun readRow(cursor: SqlCursor, cols: List<SyncColumn>): OutRow {
        val values = LinkedHashMap<String, JsonElement>(cols.size)
        cols.forEachIndexed { i, c ->
            values[c.name] = when (c.type) {
                ColType.TEXT -> cursor.getString(i)?.let(::JsonPrimitive) ?: JsonNull
                ColType.INT -> cursor.getLong(i)?.let(::JsonPrimitive) ?: JsonNull
                ColType.REAL -> cursor.getDouble(i)?.let(::JsonPrimitive) ?: JsonNull
                ColType.BOOL -> cursor.getLong(i)?.let { JsonPrimitive(it != 0L) } ?: JsonNull
            }
        }
        return OutRow(cursor.getString(0)!!, values.getValue("hlc").jsonPrimitive.content, JsonObject(values))
    }

    /**
     * Reads every row. Synchronous drivers (JDBC, native) close the cursor when the mapper returns, so
     * rows are read inside it there; the web driver's cursor is asynchronous.
     */
    private fun <T> readAll(cursor: SqlCursor, row: (SqlCursor) -> T): QueryResult<List<T>> {
        val first = cursor.next()
        if (first is QueryResult.Value) {
            val out = mutableListOf<T>()
            var has = first.value
            while (has) {
                out += row(cursor)
                has = cursor.next().value
            }
            return QueryResult.Value(out)
        }
        return QueryResult.AsyncValue {
            val out = mutableListOf<T>()
            var has = first.await()
            while (has) {
                out += row(cursor)
                has = cursor.next().await()
            }
            out
        }
    }

    /** Acknowledged: the row is clean unless it was edited (and re-stamped) while the request was out. */
    private suspend fun clearDirty(driver: SqlDriver, table: String, id: String, hlc: String) {
        driver.execute(null, "UPDATE $table SET dirty = 0 WHERE id = ? AND hlc = ?", 2) {
            bindString(0, id)
            bindString(1, hlc)
        }.await()
    }

    /** Writes newer remote rows with dirty = 0 and moves the local clock past them. Returns rows written. */
    private suspend fun applyRemote(driver: SqlDriver, changes: Map<String, List<JsonObject>>): Int {
        var written = 0
        var newest: String? = null
        for (table in SYNC_TABLES) {
            val rows = changes[table.name] ?: continue
            val cols = table.columns
            val insertSql = "INSERT OR REPLACE INTO ${table.name} (${cols.joinToString { it.name }}, dirty) " +
                "VALUES (${cols.joinToString { "?" }}, 0)"
            val updateSql = "UPDATE ${table.name} SET ${cols.drop(1).joinToString { "${it.name} = ?" }}, dirty = 0 " +
                "WHERE id = ? AND hlc < ?"
            for (row in rows) {
                val id = row.string("id") ?: continue
                val hlc = row.string("hlc")?.takeIf { Hlc.parse(it) != null } ?: continue
                if (newest == null || hlc > newest!!) newest = hlc
                val localHlc = driver.executeQuery(
                    null, "SELECT hlc FROM ${table.name} WHERE id = ?",
                    { c -> readAll(c) { it.getString(0) } }, 1,
                ) { bindString(0, id) }.await().firstOrNull()
                when {
                    localHlc == null -> {
                        driver.execute(null, insertSql, cols.size) { cols.forEachIndexed { i, c -> bind(i, c, row) } }.await()
                        written++
                    }
                    localHlc < hlc -> {
                        driver.execute(null, updateSql, cols.size + 1) {
                            cols.drop(1).forEachIndexed { i, c -> bind(i, c, row) }
                            bindString(cols.size - 1, id)
                            bindString(cols.size, hlc)
                        }.await()
                        written++
                    }
                    // Local is the same or newer: keep it (a newer local edit is still dirty and will be pushed).
                }
            }
        }
        newest?.let(Hlc::parse)?.let { h ->
            databases.get().syncQueries.observeRemote(millis = h.millis, counter = h.counter)
        }
        return written
    }

    private fun SqlPreparedStatement.bind(index: Int, col: SyncColumn, row: JsonObject) {
        val p = (row[col.name] as? JsonPrimitive)?.takeUnless { it is JsonNull }
        when (col.type) {
            ColType.TEXT -> bindString(index, p?.content)
            ColType.INT -> bindLong(index, p?.longOrNull ?: p?.doubleOrNull?.toLong())
            ColType.REAL -> bindDouble(index, p?.doubleOrNull)
            ColType.BOOL -> bindLong(index, p?.let { if (it.booleanOrNull ?: (it.longOrNull == 1L)) 1L else 0L } ?: 0L)
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

    companion object {
        private const val CURSOR = "cursor"
        private const val ACCOUNT = "account_id"
        private const val LAST_SYNCED = "last_synced_at"
        private const val HLC_PAUSED = "hlc_paused"
        private const val MAX_ROUNDS = 1000
    }
}
