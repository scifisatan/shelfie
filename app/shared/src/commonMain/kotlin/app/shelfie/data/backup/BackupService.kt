package app.shelfie.data.backup

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.data.sync.ColType
import app.shelfie.data.sync.SYNC_TABLES
import app.shelfie.data.sync.SYNC_TABLE_NAMES
import app.shelfie.data.sync.SyncColumn
import app.shelfie.util.WallClock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

data class ImportSummary(val added: Int, val updated: Int, val unchanged: Int)

class BackupFormatException(message: String) : Exception(message)

/**
 * Full JSON backup of the user's data (folders, lists, items, tags, item-tags; no deleted rows, no
 * provider caches or TV seasons, which are re-fetched), and restoring one by merging on row id: a row
 * is added if missing and replaced if the backup's copy was edited later. Restored rows are marked for
 * sync, so a signed-in device uploads them.
 *
 * Format (versioned): `{"format":"shelfie-backup","version":1,"exportedAt":<millis>,"tables":{"item":[{...}],...}}`
 * with the same column names as the database.
 */
class BackupService(private val databases: DatabaseProvider, private val clock: WallClock) {
    private val json = Json { prettyPrint = true }

    suspend fun exportJson(): String {
        val driver = databases.driver()
        val tables = LinkedHashMap<String, JsonElement>()
        for (table in SYNC_TABLES) {
            val cols = table.columns.filter { it.name != "hlc" && it.name != "deleted" }
            val rows = driver.executeQuery(
                null, "SELECT ${cols.joinToString { it.name }} FROM ${table.name} WHERE deleted = 0",
                { c -> readAll(c) { row(it, cols) } }, 0,
            ).await()
            tables[table.name] = JsonArray(rows)
        }
        val root = JsonObject(
            mapOf(
                "format" to JsonPrimitive(FORMAT),
                "version" to JsonPrimitive(VERSION),
                "exportedAt" to JsonPrimitive(clock.nowMillis()),
                "tables" to JsonObject(tables),
            ),
        )
        return json.encodeToString(JsonObject.serializer(), root)
    }

    suspend fun importJson(text: String): ImportSummary {
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw BackupFormatException("This isn't a Shelfie backup (not JSON).")
        if ((root["format"] as? JsonPrimitive)?.content != FORMAT) throw BackupFormatException("This isn't a Shelfie backup.")
        val version = (root["version"] as? JsonPrimitive)?.intOrNull ?: 0
        if (version > VERSION) throw BackupFormatException("This backup is from a newer version of the app. Update the app first.")
        val tables = root["tables"] as? JsonObject ?: throw BackupFormatException("The backup has no data.")

        val db = databases.get()
        val driver = databases.driver()
        var added = 0
        var updated = 0
        var unchanged = 0
        db.transaction {
            for (table in SYNC_TABLES) {
                val rows = (tables[table.name] as? JsonArray) ?: continue
                val cols = table.columns.filter { it.name != "hlc" && it.name != "deleted" }
                val insert = "INSERT OR REPLACE INTO ${table.name} (${cols.joinToString { it.name }}, deleted, dirty) VALUES (${cols.joinToString { "?" }}, 0, 1)"
                val update = "UPDATE ${table.name} SET ${cols.drop(1).joinToString { "${it.name} = ?" }}, deleted = 0, dirty = 1 WHERE id = ?"
                for (element in rows) {
                    val row = element as? JsonObject ?: continue
                    val id = (row["id"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content ?: continue
                    val incoming = (row["updated_at"] as? JsonPrimitive)?.longOrNull ?: continue
                    val local = driver.executeQuery(
                        null, "SELECT updated_at FROM ${table.name} WHERE id = ?",
                        { c -> readAll(c) { it.getLong(0) } }, 1,
                    ) { bindString(0, id) }.await().firstOrNull()
                    when {
                        local == null -> {
                            driver.execute(null, insert, cols.size) { cols.forEachIndexed { i, c -> bind(i, c, row) } }.await()
                            added++
                        }
                        incoming > local -> {
                            driver.execute(null, update, cols.size) {
                                cols.drop(1).forEachIndexed { i, c -> bind(i, c, row) }
                                bindString(cols.size - 1, id)
                            }.await()
                            updated++
                        }
                        else -> unchanged++
                    }
                }
            }
        }
        driver.notifyListeners(*SYNC_TABLE_NAMES)
        return ImportSummary(added, updated, unchanged)
    }

    private fun row(cursor: SqlCursor, cols: List<SyncColumn>): JsonObject = JsonObject(
        cols.mapIndexed { i, c ->
            c.name to when (c.type) {
                ColType.TEXT -> cursor.getString(i)?.let(::JsonPrimitive) ?: JsonNull
                ColType.INT -> cursor.getLong(i)?.let(::JsonPrimitive) ?: JsonNull
                ColType.REAL -> cursor.getDouble(i)?.let(::JsonPrimitive) ?: JsonNull
                ColType.BOOL -> cursor.getLong(i)?.let { JsonPrimitive(it != 0L) } ?: JsonNull
            }
        }.toMap(),
    )

    private fun SqlPreparedStatement.bind(index: Int, col: SyncColumn, row: JsonObject) {
        val p = (row[col.name] as? JsonPrimitive)?.takeUnless { it is JsonNull }
        when (col.type) {
            ColType.TEXT -> bindString(index, p?.content)
            ColType.INT -> bindLong(index, p?.longOrNull ?: p?.doubleOrNull?.toLong())
            ColType.REAL -> bindDouble(index, p?.doubleOrNull)
            ColType.BOOL -> bindLong(index, if (p?.booleanOrNull == true || p?.longOrNull == 1L) 1L else 0L)
        }
    }

    private fun <T> readAll(cursor: SqlCursor, read: (SqlCursor) -> T): QueryResult<List<T>> {
        val first = cursor.next()
        if (first is QueryResult.Value) {
            val out = mutableListOf<T>()
            var has = first.value
            while (has) { out += read(cursor); has = cursor.next().value }
            return QueryResult.Value(out)
        }
        return QueryResult.AsyncValue {
            val out = mutableListOf<T>()
            var has = first.await()
            while (has) { out += read(cursor); has = cursor.next().await() }
            out
        }
    }

    companion object {
        const val FORMAT = "shelfie-backup"
        const val VERSION = 1
    }
}
