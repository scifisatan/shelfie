package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.db.ShelfieDatabase
import app.shelfie.model.Item
import app.shelfie.model.ItemDraft
import app.shelfie.model.ItemStatus
import app.shelfie.model.ItemWithList
import app.shelfie.model.LogKind
import app.shelfie.util.WallClock
import app.shelfie.util.newId
import app.shelfie.util.normalizeRating
import app.shelfie.data.remote.ProviderResult
import app.shelfie.model.Episode
import app.shelfie.model.Season
import app.shelfie.model.SeasonInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class ItemRepository(
    private val databases: DatabaseProvider,
    private val clock: WallClock = WallClock.System,
) {
    fun observeItems(listId: String): Flow<List<Item>> =
        databases.observeList({ it.itemQueries.selectByList(listId) }) { it.toModel() }

    fun observeItem(id: String): Flow<Item?> =
        databases.observeOne({ it.itemQueries.selectById(id) }) { row -> row.takeUnless { it.deleted }?.toModel() }

    /** item id -> tag ids, for filtering a list by tag. */
    fun observeTagLinks(listId: String): Flow<Map<String, Set<String>>> =
        databases.observeList({ it.tagQueries.selectLinksForList(listId) }) { it.item_id to it.tag_id }
            .map { pairs -> pairs.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() } }

    /** Searches titles, creators and notes across all lists. */
    fun search(query: String): Flow<List<ItemWithList>> {
        val q = query.trim()
        if (q.isEmpty()) return flowOf(emptyList())
        return databases.observeList({ it.itemQueries.search(q) }) { it.toModel() }
    }

    suspend fun addItem(listId: String, draft: ItemDraft): String {
        val db = databases.get()
        val id = newId()
        val now = clock.nowMillis()
        val position = (db.itemQueries.selectByList(listId).awaitAsList().maxOfOrNull { it.position } ?: -1) + 1
        db.itemQueries.insert(
            id = id,
            list_id = listId,
            category = draft.category.key,
            title = draft.title.trim(),
            subtitle = draft.subtitle.clean(),
            year = draft.year?.toLong(),
            image_url = draft.imageUrl.clean(),
            link = draft.link.clean(),
            external_id = draft.externalId,
            source = draft.source,
            status = ItemStatus.PLANNED.key,
            rating = null,
            notes = null,
            pinned = false,
            position = position,
            completed_at = null,
            last_interaction_at = now,
            created_at = now,
            updated_at = now,
            description = draft.description.clean(),
            metadata = draft.metadata?.let(::encodeMetadata),
        )
        return id
    }

    /**
     * An item already in [listId] that [draft] would duplicate: same provider id, or (for manual items,
     * or when the provider id differs but the title matches) same category, title and year.
     */
    suspend fun findDuplicate(listId: String, draft: ItemDraft): Item? {
        val q = databases.get().itemQueries
        if (draft.source != null && draft.externalId != null) {
            q.selectByExternal(listId, draft.source, draft.externalId).awaitAsList().firstOrNull()?.let { return it.toModel() }
        }
        return q.selectByTitle(listId, draft.category.key, draft.title).awaitAsList()
            .map { it.toModel() }
            .firstOrNull { draft.year == null || it.year == null || it.year == draft.year }
    }

    fun observeSeasons(itemId: String): Flow<List<Season>> {
        val seasons = databases.observeList({ it.tvSeasonQueries.selectSeasons(itemId) }) { it }
        val episodes = databases.observeList({ it.tvSeasonQueries.selectEpisodes(itemId) }) {
            Episode(it.id, it.season_number.toInt(), it.episode_number.toInt(), it.title, it.air_date, it.runtime?.toInt(), it.watched)
        }
        return combine(seasons, episodes) { s, e ->
            val bySeason = e.groupBy { it.season }
            s.map { row ->
                Season(row.season_number.toInt(), row.name, row.episode_count?.toInt(), row.air_date, bySeason[row.season_number.toInt()].orEmpty())
            }
        }
    }

    /**
     * Stores a provider refresh: provider-owned fields are overwritten (metadata is merged so details never
     * lose what search knew), the user's own fields (status, rating, notes, tags, pin) are untouched, and
     * TV seasons/episodes are upserted by number so their ids and watched flags survive.
     */
    suspend fun applyProviderDetails(id: String, result: ProviderResult) {
        val db = databases.get()
        val now = clock.nowMillis()
        db.transaction {
            val row = db.itemQueries.selectById(id).awaitAsOneOrNull() ?: return@transaction
            if (row.deleted) return@transaction
            val merged = result.metadata.mergedOver(row.metadata?.let(::decodeMetadata))
            db.itemQueries.setProviderDetails(
                title = result.title.trim().ifEmpty { row.title },
                subtitle = result.creator.clean() ?: row.subtitle,
                year = result.year?.toLong() ?: row.year,
                imageUrl = result.imageUrl.clean() ?: row.image_url,
                link = result.link.clean() ?: row.link,
                description = result.description.clean() ?: row.description,
                metadata = encodeMetadata(merged),
                fetchedAt = now,
                id = id,
            )
            if (result.seasons.isNotEmpty()) db.upsertSeasons(id, result.seasons, now)
        }
    }

    private suspend fun ShelfieDatabase.upsertSeasons(itemId: String, seasons: List<SeasonInfo>, now: Long) {
        val q = tvSeasonQueries
        val existingSeasons = q.selectAllSeasons(itemId).awaitAsList().associateBy { it.season_number.toInt() }
        val existingEpisodes = q.selectAllEpisodes(itemId).awaitAsList()
            .associateBy { it.season_number.toInt() to it.episode_number.toInt() }
        val seenSeasons = mutableSetOf<Int>()
        val seenEpisodes = mutableSetOf<Pair<Int, Int>>()
        for (season in seasons) {
            if (!seenSeasons.add(season.number)) continue
            val old = existingSeasons[season.number]
            if (old == null) {
                q.insertSeason(newId(), itemId, season.number.toLong(), season.name, season.episodeCount?.toLong(), season.airDate, now, now)
            } else if (old.deleted || old.name != season.name || old.episode_count?.toInt() != season.episodeCount || old.air_date != season.airDate) {
                q.updateSeason(season.name, season.episodeCount?.toLong(), season.airDate, now, old.id)
            }
            for (ep in season.episodes) {
                val key = ep.season to ep.number
                if (!seenEpisodes.add(key)) continue
                val oldEp = existingEpisodes[key]
                if (oldEp == null) {
                    q.insertEpisode(newId(), itemId, ep.season.toLong(), ep.number.toLong(), ep.title, ep.airDate, ep.runtimeMinutes?.toLong(), now, now)
                } else if (oldEp.deleted || oldEp.title != ep.title || oldEp.air_date != ep.airDate || oldEp.runtime?.toInt() != ep.runtimeMinutes) {
                    q.updateEpisode(ep.title, ep.airDate, ep.runtimeMinutes?.toLong(), now, oldEp.id)
                }
            }
        }
        existingSeasons.values.filter { !it.deleted && it.season_number.toInt() !in seenSeasons }
            .forEach { q.softDeleteSeason(now, it.id) }
        // Only prune episodes of seasons we actually received episode lists for.
        val seasonsWithEpisodes = seasons.filter { it.episodes.isNotEmpty() }.map { it.number }.toSet()
        existingEpisodes.filter { (key, row) ->
            !row.deleted && key !in seenEpisodes && (key.first in seasonsWithEpisodes || key.first !in seenSeasons)
        }.forEach { (_, row) -> q.softDeleteEpisode(now, row.id) }
    }

    suspend fun updateDetails(id: String, draft: ItemDraft) {
        databases.get().itemQueries.updateDetails(
            title = draft.title.trim(),
            subtitle = draft.subtitle.clean(),
            year = draft.year?.toLong(),
            imageUrl = draft.imageUrl.clean(),
            link = draft.link.clean(),
            category = draft.category.key,
            updatedAt = clock.nowMillis(),
            id = id,
        )
    }

    suspend fun setStatus(id: String, status: ItemStatus) = setStatus(listOf(id), status)

    /** Changes status (bulk-capable) and writes one logbook entry per item that actually changed. */
    suspend fun setStatus(ids: Collection<String>, status: ItemStatus) {
        val db = databases.get()
        val now = clock.nowMillis()
        db.transaction {
            for (id in ids) {
                val row = db.itemQueries.selectById(id).awaitAsOneOrNull() ?: continue
                if (row.deleted || row.status == status.key) continue
                val completedAt = if (status == ItemStatus.COMPLETED) now else null
                db.itemQueries.setStatus(status = status.key, completedAt = completedAt, updatedAt = now, id = id)
                db.log(itemId = id, listId = row.list_id, kind = LogKind.STATUS, status = status, rating = null, now = now)
            }
        }
    }

    /** Sets a 0.5-step rating (null clears it) and logs the change. */
    suspend fun setRating(id: String, rating: Double?) {
        val db = databases.get()
        val now = clock.nowMillis()
        val value = normalizeRating(rating)
        db.transaction {
            val row = db.itemQueries.selectById(id).awaitAsOneOrNull() ?: return@transaction
            if (row.rating == value) return@transaction
            db.itemQueries.setRating(rating = value, updatedAt = now, id = id)
            db.log(itemId = id, listId = row.list_id, kind = LogKind.RATING, status = null, rating = value, now = now)
        }
    }

    suspend fun setNotes(id: String, notes: String?) {
        databases.get().itemQueries.setNotes(notes = notes.clean(), updatedAt = clock.nowMillis(), id = id)
    }

    suspend fun setPinned(id: String, pinned: Boolean) {
        databases.get().itemQueries.setPinned(pinned = pinned, updatedAt = clock.nowMillis(), id = id)
    }

    /** Moves items to the end of another list. */
    suspend fun moveItems(ids: Collection<String>, targetListId: String) {
        val db = databases.get()
        val now = clock.nowMillis()
        var position = (db.itemQueries.selectByList(targetListId).awaitAsList().maxOfOrNull { it.position } ?: -1) + 1
        db.transaction {
            for (id in ids) {
                db.itemQueries.moveToList(listId = targetListId, position = position++, updatedAt = now, id = id)
            }
        }
    }

    /** Tombstones the items together with their tag links and logbook entries. */
    suspend fun deleteItems(ids: Collection<String>) {
        val db = databases.get()
        val now = clock.nowMillis()
        db.transaction {
            for (id in ids) {
                db.tagQueries.softDeleteLinksForItem(updatedAt = now, itemId = id)
                db.logEntryQueries.softDeleteForItem(updatedAt = now, itemId = id)
                db.tvSeasonQueries.softDeleteSeasonsForItem(updatedAt = now, itemId = id)
                db.tvSeasonQueries.softDeleteEpisodesForItem(updatedAt = now, itemId = id)
                db.itemQueries.softDelete(updatedAt = now, id = id)
            }
        }
    }

    /** Persists a manual drag order: positions become the indexes in [orderedIds]. */
    suspend fun reorderItems(listId: String, orderedIds: List<String>) {
        val db = databases.get()
        val now = clock.nowMillis()
        val current = db.itemQueries.selectByList(listId).awaitAsList().associate { it.id to it.position }
        db.transaction {
            orderedIds.forEachIndexed { index, id ->
                if (current[id] != index.toLong()) db.itemQueries.setPosition(index.toLong(), now, id)
            }
        }
    }

    private suspend fun ShelfieDatabase.log(
        itemId: String,
        listId: String,
        kind: LogKind,
        status: ItemStatus?,
        rating: Double?,
        now: Long,
    ) {
        logEntryQueries.insert(
            id = newId(),
            item_id = itemId,
            list_id = listId,
            kind = kind.key,
            status = status?.key,
            rating = rating,
            occurred_at = now,
            created_at = now,
            updated_at = now,
        )
    }
}

private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
