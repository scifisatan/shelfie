package app.shelfie.data.account

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.data.remote.ApiException
import app.shelfie.data.remote.apiJson
import app.shelfie.data.sync.SyncEngine
import app.shelfie.ui.share.OgCardRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Lists published to the web. The Worker is the source of truth; the device keeps a copy (sync_meta
 * "public:<listId>") so the "Public" badge and link show offline. It also keeps each public list's
 * preview card (og:image) current: drawn on the device by [OgCardRenderer] and uploaded on publish and
 * a few seconds after the list's title or items change.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class PublicListRepository(
    private val api: AccountApi,
    private val sync: SyncEngine,
    private val databases: DatabaseProvider,
    private val account: AccountRepository,
    private val cards: OgCardRenderer,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** One render at a time (on the web it shares the UI thread). */
    private val rendering = Mutex()
    /** Content last tried per list, so a failed render or upload isn't retried until the content changes. */
    private val attempted = mutableMapOf<String, String>()

    init {
        scope.launch {
            observe().map { it.keys.sorted() }.distinctUntilChanged()
                .flatMapLatest { ids ->
                    if (ids.isEmpty()) flowOf(emptyList()) else combine(ids.map { id -> signature(id).map { id to it } }) { it.toList() }
                }
                .debounce(5_000)
                .collect { entries -> entries.forEach { (id, _) -> runCatching { refreshCard(id) } } }
        }
    }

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
        // The page works without the card (it falls back to the first cover), so a failed upload is not an error.
        runCatching { refreshCard(listId, force = true) }
        return result
    }

    suspend fun unpublish(listId: String) {
        api.unpublishList(listId)
        val db = databases.get()
        db.syncQueries.deleteMeta(key(listId))
        db.syncQueries.deleteMeta(cardKey(listId))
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

    /** Draws and uploads the preview card if what it shows changed since the last upload (or [force]). */
    suspend fun refreshCard(listId: String, force: Boolean = false) {
        if (!cards.ready || account.state.value.user == null) return
        rendering.withLock {
            val content = cardContent(listId) ?: return
            val db = databases.get()
            val signature = "v${OgCardRenderer.VERSION}:$content"
            if (!force && (attempted[listId] == signature || db.syncQueries.getMeta(cardKey(listId)).awaitAsOneOrNull() == signature)) return
            attempted[listId] = signature
            val jpeg = cards.renderJpeg(content.title, content.byline, content.count, content.covers) ?: return
            api.uploadPublicListCard(listId, jpeg)
            db.syncQueries.setMeta(cardKey(listId), signature)
        }
    }

    private data class CardContent(val title: String, val byline: String, val count: String, val covers: List<String>)

    private suspend fun cardContent(listId: String): CardContent? {
        val db = databases.get()
        val list = db.shelfListQueries.selectById(listId).awaitAsOneOrNull()?.takeIf { !it.deleted } ?: return null
        val items = db.itemQueries.selectByList(listId).awaitAsList().sortedWith(compareByDescending<app.shelfie.db.Item> { it.pinned }.thenBy { it.position })
        val first = account.state.value.user?.name?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { it.isNotEmpty() }
        return CardContent(
            title = list.name,
            byline = if (first != null) "by $first on ${app.shelfie.config.AppConfig.APP_NAME}" else "on ${app.shelfie.config.AppConfig.APP_NAME}",
            count = if (items.size == 1) "1 item" else "${items.size} items",
            covers = items.mapNotNull { it.image_url }.take(5),
        )
    }

    /** Changes whenever the card's content may have changed: the list row or any of its items. */
    private fun signature(listId: String): Flow<Int> = flow {
        val db = databases.get()
        emitAll(
            combine(
                db.shelfListQueries.selectById(listId).asFlow().mapToOneOrNull(Dispatchers.Default),
                db.itemQueries.selectByList(listId).asFlow().mapToList(Dispatchers.Default),
            ) { list, items -> (list?.name to items.map { Triple(it.id, it.image_url, it.position) }).hashCode() }
                // Every sync re-runs these queries; only a real change should wake the card loop.
                .distinctUntilChanged(),
        )
    }

    private suspend fun store(dto: PublicListDto) =
        databases.get().syncQueries.setMeta(key(dto.listId), apiJson.encodeToString(PublicListDto.serializer(), dto))

    private fun key(listId: String) = "public:$listId"
    private fun cardKey(listId: String) = "og:$listId"
}
