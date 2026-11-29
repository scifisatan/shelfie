package app.shelfie.data.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Body of `POST /v1/sync`: local changes to push, and where the last pull stopped. */
@Serializable
data class SyncRequest(
    val cursor: Long,
    val changes: Map<String, List<JsonObject>> = emptyMap(),
    val limit: Int? = null,
)

/** Rows changed on the server after the request's cursor (oldest first), and the cursor to send next. */
@Serializable
data class SyncResponse(
    val changes: Map<String, List<JsonObject>> = emptyMap(),
    val cursor: Long,
    val hasMore: Boolean = false,
    val accepted: Int = 0,
)

/** Where sync requests go: the Worker in the app, an in-memory server in tests. */
fun interface SyncTransport {
    suspend fun sync(request: SyncRequest): SyncResponse
}

internal enum class ColType { TEXT, INT, REAL, BOOL }

internal class SyncColumn(val name: String, val type: ColType)

internal class SyncTable(val name: String, columns: List<SyncColumn>) {
    /** id first, then the table's own columns, then the common ones, as on the server (backend/src/sync.ts). */
    val columns: List<SyncColumn> = listOf(SyncColumn("id", ColType.TEXT)) + columns + listOf(
        SyncColumn("created_at", ColType.INT),
        SyncColumn("updated_at", ColType.INT),
        SyncColumn("deleted", ColType.BOOL),
        SyncColumn("hlc", ColType.TEXT),
    )
}

private fun text(name: String) = SyncColumn(name, ColType.TEXT)
private fun int(name: String) = SyncColumn(name, ColType.INT)

/**
 * The synced tables, parents first, so a page applies folders and lists before the items that point at
 * them. (Foreign keys are not enforced locally, so a page that brings an item_tag before its item is
 * still fine.) TV seasons and provider caches stay on the device.
 */
internal val SYNC_TABLES: List<SyncTable> = listOf(
    SyncTable("folder", listOf(text("name"), int("position"))),
    SyncTable("shelf_list", listOf(text("folder_id"), text("name"), text("category"), text("sort"), int("position"))),
    SyncTable(
        "item",
        listOf(
            text("list_id"), text("category"), text("title"), text("subtitle"), int("year"), text("image_url"),
            text("link"), text("external_id"), text("source"), text("status"), SyncColumn("rating", ColType.REAL),
            text("notes"), SyncColumn("pinned", ColType.BOOL), int("position"), int("started_at"),
            int("completed_at"), int("last_interaction_at"), text("description"), text("metadata"),
            int("details_fetched_at"),
        ),
    ),
    SyncTable("tag", listOf(text("name"), int("color"))),
    SyncTable("item_tag", listOf(text("item_id"), text("tag_id"))),
)

internal val SYNC_TABLE_NAMES: Array<String> = SYNC_TABLES.map { it.name }.toTypedArray()

/** Parsed "<millis:15>-<counter:5>-<node:8>". */
internal data class Hlc(val millis: Long, val counter: Long, val node: String) {
    companion object {
        private val pattern = Regex("""^(\d{15})-(\d{5})-([0-9a-f]{8})$""")
        fun parse(value: String): Hlc? = pattern.matchEntire(value)?.destructured?.let { (m, c, n) ->
            Hlc(m.toLong(), c.toLong(), n)
        }
    }
}
