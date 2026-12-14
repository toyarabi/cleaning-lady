package cleaninglady.core.database

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import cleaninglady.core.database.db.CleaningLadyDatabase
import cleaninglady.core.model.SortChoiceRepository
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class SqlSortChoiceRepository(
    private val db: CleaningLadyDatabase,
    private val ioDispatcher: CoroutineDispatcher,
) : SortChoiceRepository {
    private val q = db.sort_choiceQueries

    override fun observeUseNew(folderId: Long): Flow<Set<FileHash>> =
        q.forFolder(folderId).asFlow().mapToList(ioDispatcher).map { rows ->
            rows.filterNotNull().toSet()
        }

    override fun setUseNew(folderId: Long, fileHash: FileHash, useNew: Boolean) {
        if (useNew) q.insert(folderId, fileHash) else q.delete(folderId, fileHash)
    }

    override fun forget(folderId: Long, fileHashes: Collection<FileHash>) = db.transaction {
        fileHashes.forEach { q.delete(folderId, it) }
    }
}
