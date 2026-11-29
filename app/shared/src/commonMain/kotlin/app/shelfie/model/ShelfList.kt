package app.shelfie.model

data class ShelfList(
    val id: String,
    val name: String,
    val category: Category,
    val folderId: String?,
    val itemCount: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

data class Item(
    val id: String,
    val listId: String,
    val category: Category,
    val title: String,
    val imageUrl: String?,
    val externalId: String?,
    val source: String?,
    val status: ItemStatus,
    val rating: Double?,
    val notes: String?,
    val pinned: Boolean,
)
