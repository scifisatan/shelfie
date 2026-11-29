package app.shelfie.data.account

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.data.remote.ApiException
import app.shelfie.data.remote.apiJson
import app.shelfie.data.sync.SyncEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * Lists published to the web. The Worker is the source of truth; the device keeps a copy (sync_meta
 * "public:<listId>") so the "Public" badge and link show offline.
 */
class PublicListRepository(
    private val api: AccountApi,
    private val sync: SyncEngine,
    private val databases: DatabaseProvider,
) {
    fun observe(): Flow<Map<String, PublicListDto>> = flow {
        val db = databases.get()
        emitAll(
            db.syncQueries.selectPublic().asFlow().mapToList(Dispatchers.Default).map { rows ->
                rows.mapNotNull { row ->
                    runCatching { apiJson.decodeFromString(PublicListDto.serializer(), row.value_) }.getOrNull()
                }.associateBy { it.listId }
            },
        )
    }

    /** Publishes (or updates) [listId]. Syncs first, since the page is built from the server's copy. */
    suspend fun publish(listId: String, options: PublicOptions): PublicListDto {
        sync.sync()
        val result = try {
            api.publishList(PublishRequest(listId, options.showNotes, options.showRatings, options.showStatuses))
        } catch (e: ApiException.Http) {
            throw when (e.code) {
                "not_synced" -> IllegalStateException("This list hasn't reached the server yet. Try again in a moment.")
                "unauthorized" -> IllegalStateException("Sign in again under Settings to publish.")
                else -> e
            }
        }
        store(result)
        return result
    }

    suspend fun unpublish(listId: String) {
        api.unpublishList(listId)
        databases.get().syncQueries.deleteMeta(key(listId))
    }

    /** Replaces the local copy with the server's list (after sign-in, or when the sheet opens). */
    suspend fun refresh() {
        val lists = api.myPublicLists()
        val db = databases.get()
        db.transaction {
            db.syncQueries.deletePublic()
            lists.forEach { db.syncQueries.setMeta(key(it.listId), apiJson.encodeToString(PublicListDto.serializer(), it)) }
        }
    }

    private suspend fun store(dto: PublicListDto) =
        databases.get().syncQueries.setMeta(key(dto.listId), apiJson.encodeToString(PublicListDto.serializer(), dto))

    private fun key(listId: String) = "public:$listId"
}
