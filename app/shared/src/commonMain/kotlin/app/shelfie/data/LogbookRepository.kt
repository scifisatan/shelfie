package app.shelfie.data

import app.shelfie.data.db.DatabaseProvider
import app.shelfie.model.LogEntry
import kotlinx.coroutines.flow.Flow

class LogbookRepository(private val databases: DatabaseProvider) {
    fun observeRecent(limit: Long = 500): Flow<List<LogEntry>> =
        databases.observeList({ it.logEntryQueries.selectRecent(limit) }) { it.toModel() }
}
