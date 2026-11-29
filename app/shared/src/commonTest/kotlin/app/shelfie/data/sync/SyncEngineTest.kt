package app.shelfie.data.sync

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOne
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import app.shelfie.data.FakeClock
import app.shelfie.data.TestEnv
import app.shelfie.data.createTestDriver
import app.shelfie.model.Category
import app.shelfie.model.ItemDraft
import app.shelfie.model.ListType
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * An in-memory copy of the Worker's sync endpoint (backend/src/sync.ts): per-row last write wins on the
 * hlc, one server version per accepted write, pulls ordered by version and paged by [pageSize].
 */
class FakeSyncServer(private val pageSize: Int = 500) {
    private class Stored(val row: JsonObject, val version: Long)
    private val tables = mutableMapOf<String, MutableMap<String, Stored>>()
    private var version = 0L
    var online = true
    var requests = 0
    /** Runs while a request is "in flight", after the device has read its dirty rows. */
    var duringRequest: (suspend () -> Unit)? = null

    fun row(table: String, id: String): JsonObject? = tables[table]?.get(id)?.row

    val transport = SyncTransport { request ->
        requests++
        if (!online) throw IllegalStateException("offline")
        duringRequest?.invoke()
        for ((table, rows) in request.changes) {
            val stored = tables.getOrPut(table) { mutableMapOf() }
            for (row in rows) {
                val id = (row["id"] as JsonPrimitive).content
                val hlc = (row["hlc"] as JsonPrimitive).content
                val current = stored[id]
                if (current == null || hlc > (current.row["hlc"] as JsonPrimitive).content) stored[id] = Stored(row, ++version)
                else ++version // the server reserves a version per pushed row either way
            }
        }
        val newer = tables.flatMap { (t, rows) -> rows.values.map { t to it } }
            .filter { it.second.version > request.cursor }.sortedBy { it.second.version }
        val page = newer.take(pageSize)
        SyncResponse(
            changes = page.groupBy({ it.first }, { it.second.row }),
            cursor = page.lastOrNull()?.second?.version ?: request.cursor,
            hasMore = newer.size > pageSize,
            accepted = request.changes.values.sumOf { it.size },
        )
    }
}

class SyncEngineTest {
    private class Device(val env: TestEnv, val sync: SyncEngine) {
        val items get() = env.items
        val lists get() = env.lists
        val tags get() = env.tags
        suspend fun db() = env.databases.get()
        suspend fun item(id: String) = db().itemQueries.selectById(id).awaitAsOneOrNull()
    }

    private fun twoDevices(pageSize: Int = 500, batchSize: Int = 500, block: suspend (FakeSyncServer, Device, Device) -> Unit) = runTest {
        val driverA = createTestDriver() ?: return@runTest // no in-memory driver on this platform
        val driverB = createTestDriver()!!
        val server = FakeSyncServer(pageSize)
        try {
            // Device B's wall clock runs a little ahead of A's.
            val a = TestEnv(driverA, FakeClock(1_000_000L)).let { Device(it, SyncEngine(it.databases, server.transport, it.clock, batchSize)) }
            val b = TestEnv(driverB, FakeClock(1_000_500L)).let { Device(it, SyncEngine(it.databases, server.transport, it.clock, batchSize)) }
            block(server, a, b)
        } finally {
            driverA.close()
            driverB.close()
        }
    }

    @Test
    fun localWritesStampTheClockAndRemoteRowsAreNotDirty() = twoDevices { _, a, b ->
        val list = a.lists.createList("Films", ListType.Single(Category.MOVIES))
        val id = a.items.addItem(list, ItemDraft("Heat", Category.MOVIES))
        val first = a.item(id)!!.hlc
        assertTrue(Hlc.parse(first) != null, "insert stamps an hlc: $first")
        a.items.setNotes(id, "Mann")
        assertTrue(a.item(id)!!.hlc > first, "every edit moves the clock forward")

        a.sync.sync()
        assertEquals(0L, a.sync.pendingChanges())
        b.sync.sync()
        assertEquals("Mann", b.item(id)!!.notes)
        assertEquals(a.item(id)!!.hlc, b.item(id)!!.hlc)
        assertEquals(0L, b.sync.pendingChanges(), "pulled rows are not pushed back")
        assertNotNull(b.sync.lastSyncedAt())
        // B's clock moved past the remote value, so its next edit wins.
        b.items.setNotes(id, "Michael Mann")
        assertTrue(b.item(id)!!.hlc > a.item(id)!!.hlc)
    }

    @Test
    fun twoDevicesConvergeBothWays() = twoDevices { _, a, b ->
        val list = a.lists.createList("Books", ListType.Single(Category.BOOKS))
        val piranesi = a.items.addItem(list, ItemDraft("Piranesi", Category.BOOKS))
        val tag = a.tags.createTag("Favourites")
        a.tags.addTag(piranesi, tag)
        a.sync.sync()
        b.sync.sync()

        b.items.setRating(piranesi, 5.0)
        val dune = b.items.addItem(list, ItemDraft("Dune", Category.BOOKS))
        b.sync.sync()
        a.sync.sync()

        assertEquals(5.0, a.item(piranesi)!!.rating)
        assertEquals("Dune", a.item(dune)!!.title)
        assertEquals(1L, a.db().tagQueries.selectAllWithCounts().awaitAsOne().item_count)
        assertEquals(0L, a.sync.pendingChanges())
        assertEquals(0L, b.sync.pendingChanges())
    }

    @Test
    fun offlineEditsSyncLater() = twoDevices { server, a, b ->
        val list = a.lists.createList("Games", ListType.Single(Category.GAMES))
        val hades = a.items.addItem(list, ItemDraft("Hades", Category.GAMES))
        val celeste = a.items.addItem(list, ItemDraft("Celeste", Category.GAMES))
        a.sync.sync()
        b.sync.sync()

        server.online = false
        a.items.setNotes(hades, "Played on the train")
        b.items.setPinned(celeste, true)
        assertFailsWith<IllegalStateException> { a.sync.sync() }
        assertEquals(1L, a.sync.pendingChanges(), "a failed sync keeps the change queued")

        server.online = true
        a.sync.sync()
        b.sync.sync()
        a.sync.sync()
        for (d in listOf(a, b)) {
            assertEquals("Played on the train", d.item(hades)!!.notes)
            assertTrue(d.item(celeste)!!.pinned)
        }
    }

    @Test
    fun conflictingEditsKeepTheNewest() = twoDevices { _, a, b ->
        val list = a.lists.createList("Films", ListType.Single(Category.MOVIES))
        val id = a.items.addItem(list, ItemDraft("Heat", Category.MOVIES))
        a.sync.sync()
        b.sync.sync()

        // Both edit offline; B's edit is later (its clock is ahead), so B wins everywhere, whichever
        // device syncs first.
        b.items.setNotes(id, "B's note")
        a.items.setNotes(id, "A's note")
        a.sync.sync()
        b.sync.sync()
        a.sync.sync()
        assertEquals("B's note", a.item(id)!!.notes)
        assertEquals("B's note", b.item(id)!!.notes)
        assertEquals(0L, a.sync.pendingChanges())
    }

    @Test
    fun aLaterDeleteBeatsAnEarlierEdit() = twoDevices { server, a, b ->
        val list = a.lists.createList("Films", ListType.Single(Category.MOVIES))
        val id = a.items.addItem(list, ItemDraft("Heat", Category.MOVIES))
        a.sync.sync()
        b.sync.sync()

        a.items.setNotes(id, "edited on A")   // earlier
        b.items.deleteItems(listOf(id))       // later
        b.sync.sync()
        a.sync.sync()
        assertTrue(a.item(id)!!.deleted)
        assertTrue(b.item(id)!!.deleted)
        assertEquals(true, (server.row("item", id)!!["deleted"] as JsonPrimitive).content.toBoolean())
    }

    @Test
    fun anEditMadeWhileAPushIsInFlightStaysQueued() = twoDevices { server, a, _ ->
        val list = a.lists.createList("Films", ListType.Single(Category.MOVIES))
        val id = a.items.addItem(list, ItemDraft("Heat", Category.MOVIES))
        server.duringRequest = {
            server.duringRequest = null
            a.items.setNotes(id, "typed during sync")
        }
        a.sync.sync()
        // The first round pushed the old version; the edit kept the row dirty, so a second round sent it.
        assertEquals("typed during sync", (server.row("item", id)!!["notes"] as JsonPrimitive).content)
        assertEquals(0L, a.sync.pendingChanges())
    }

    @Test
    fun aSecondDeviceMergesItsOwnDataOnSignIn() = twoDevices { _, a, b ->
        val films = a.lists.createList("Films", ListType.Single(Category.MOVIES))
        a.items.addItem(films, ItemDraft("Heat", Category.MOVIES))
        val books = b.lists.createList("Books", ListType.Single(Category.BOOKS))
        b.items.addItem(books, ItemDraft("Piranesi", Category.BOOKS))
        // Both were used signed out, then signed in to the same account.
        a.sync.prepareForAccount("acct"); a.sync.sync()
        b.sync.prepareForAccount("acct"); b.sync.sync()
        a.sync.sync()
        for (d in listOf(a, b)) {
            val names = d.db().shelfListQueries.selectAllWithCounts().awaitAsList().map { it.name }.toSet()
            assertEquals(setOf("Films", "Books"), names)
        }
    }

    @Test
    fun markingForUploadKeepsClocks() = twoDevices { _, a, _ ->
        val list = a.lists.createList("Films", ListType.Single(Category.MOVIES))
        a.sync.sync()
        val before = a.db().shelfListQueries.selectById(list).awaitAsOne().hlc
        a.sync.prepareForAccount("acct")
        assertEquals(before, a.db().shelfListQueries.selectById(list).awaitAsOne().hlc)
        assertEquals(1L, a.sync.pendingChanges())
    }

    @Test
    fun pagesPullsAndBatchesPushes() = twoDevices(pageSize = 2, batchSize = 3) { server, a, b ->
        val list = a.lists.createList("Films", ListType.Single(Category.MOVIES))
        repeat(7) { a.items.addItem(list, ItemDraft("Film $it", Category.MOVIES)) }
        val report = a.sync.sync()
        assertEquals(8, report.pushed)
        assertEquals(0L, a.sync.pendingChanges())
        val requestsBefore = server.requests
        b.sync.sync()
        assertTrue(server.requests - requestsBefore >= 4, "8 rows in pages of 2")
        assertEquals(7, b.db().itemQueries.selectByList(list).awaitAsList().size)
    }

    @Test
    fun signingOutCanRemoveLocalData() = twoDevices { _, a, _ ->
        val list = a.lists.createList("Films", ListType.Single(Category.MOVIES))
        a.items.addItem(list, ItemDraft("Heat", Category.MOVIES))
        a.sync.sync()
        a.sync.forgetAccount(removeData = false)
        assertNull(a.sync.lastSyncedAt())
        assertNotEquals(null, a.db().shelfListQueries.selectById(list).awaitAsOneOrNull())
        a.sync.forgetAccount(removeData = true)
        assertNull(a.db().shelfListQueries.selectById(list).awaitAsOneOrNull())
        assertFalse(a.sync.pendingChanges() > 0)
    }

    private fun assertNotNull(value: Any?) = assertTrue(value != null)
}
