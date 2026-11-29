package app.shelfie.data

import app.cash.sqldelight.Query
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.db.Search
import app.shelfie.db.SelectItemsForTag
import app.shelfie.db.SelectRecent
import app.shelfie.db.ShelfieDatabase
import app.shelfie.model.Category
import app.shelfie.model.Folder
import app.shelfie.model.Item
import app.shelfie.model.ItemStatus
import app.shelfie.model.ItemMetadata
import app.shelfie.data.remote.providerJson
import app.shelfie.model.ItemWithList
import app.shelfie.model.ListType
import app.shelfie.model.LogEntry
import app.shelfie.model.LogKind
import app.shelfie.model.ShelfList
import app.shelfie.model.SortMode
import app.shelfie.model.Tag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import app.shelfie.db.folder.SelectAllWithCounts as FolderRow
import app.shelfie.db.shelfList.SelectAllWithCounts as ListRow
import app.shelfie.db.tag.SelectAllWithCounts as TagRow
import app.shelfie.db.Item as ItemRow
import app.shelfie.db.Tag as TagEntity

internal fun <T : Any, R> DatabaseProvider.observeList(
    query: (ShelfieDatabase) -> Query<T>,
    transform: (T) -> R,
): Flow<List<R>> = flow {
    val db = get()
    emitAll(query(db).asFlow().mapToList(Dispatchers.Default).map { rows -> rows.map(transform) })
}

internal fun <T : Any, R> DatabaseProvider.observeOne(
    query: (ShelfieDatabase) -> Query<T>,
    transform: (T) -> R?,
): Flow<R?> = flow {
    val db = get()
    emitAll(query(db).asFlow().mapToOneOrNull(Dispatchers.Default).map { it?.let(transform) })
}

internal fun FolderRow.toModel() = Folder(id = id, name = name, position = position, listCount = list_count)

internal fun ListRow.toModel() = ShelfList(
    id = id,
    folderId = folder_id,
    name = name,
    type = ListType.fromKey(category),
    sort = SortMode.fromKey(sort),
    position = position,
    itemCount = item_count,
    completedCount = completed_count,
)

internal fun ItemRow.toModel() = Item(
    id = id, listId = list_id, category = Category.fromKey(category), title = title, subtitle = subtitle,
    year = year?.toInt(), imageUrl = image_url, link = link, externalId = external_id, source = source,
    status = ItemStatus.fromKey(status), rating = rating, notes = notes, pinned = pinned, position = position,
    completedAt = completed_at, lastInteractionAt = last_interaction_at, createdAt = created_at, updatedAt = updated_at,
    description = description, metadata = metadata?.let(::decodeMetadata), detailsFetchedAt = details_fetched_at,
)

internal fun encodeMetadata(metadata: ItemMetadata): String =
    providerJson.encodeToString(ItemMetadata.serializer(), metadata)

/** Unknown or malformed JSON (e.g. from a newer app version) degrades to no metadata rather than a crash. */
internal fun decodeMetadata(json: String): ItemMetadata? =
    runCatching { providerJson.decodeFromString(ItemMetadata.serializer(), json) }.getOrNull()

internal fun Search.toModel() = ItemWithList(
    ItemRow(
        id, list_id, category, title, subtitle, year, image_url, link, external_id, source, status, rating, notes,
        pinned, position, completed_at, last_interaction_at, created_at, updated_at, deleted, dirty,
        description, metadata, details_fetched_at,
    ).toModel(),
    list_name,
)

internal fun SelectItemsForTag.toModel() = ItemWithList(
    ItemRow(
        id, list_id, category, title, subtitle, year, image_url, link, external_id, source, status, rating, notes,
        pinned, position, completed_at, last_interaction_at, created_at, updated_at, deleted, dirty,
        description, metadata, details_fetched_at,
    ).toModel(),
    list_name,
)

internal fun TagRow.toModel() = Tag(id = id, name = name, color = color, itemCount = item_count)
internal fun TagEntity.toModel() = Tag(id = id, name = name, color = color)

internal fun SelectRecent.toModel() = LogEntry(
    id = id,
    itemId = item_id,
    listId = list_id,
    kind = LogKind.fromKey(kind),
    status = status?.let(ItemStatus::fromKey),
    rating = rating,
    occurredAt = occurred_at,
    itemTitle = item_title,
    itemCategory = Category.fromKey(item_category),
    itemImageUrl = item_image_url,
)
