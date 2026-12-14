package cleaninglady.core.database

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import cleaninglady.core.database.db.CleaningLadyDatabase
import cleaninglady.core.model.LeftOutRepository
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class SqlLeftOutRepository(
    private val db: CleaningLadyDatabase,
    private val ioDispatcher: CoroutineDispatcher,
) : LeftOutRepository {
    private val q = db.left_outQueries

    override fun observe(folderId: Long): Flow<Set<FileHash>> =
        q.forFolder(folderId).asFlow().mapToList(ioDispatcher).map { rows ->
            rows.filterNotNull().toSet()
        }

    override fun fileHashes(folderId: Long): Set<FileHash> = 
        q.forFolder(folderId).executeAsList().filterNotNull().toSet()

    override fun set(folderId: Long, fileHashes: Collection<FileHash>, leftOut: Boolean) = db.transaction {
        fileHashes.forEach { 
            if (leftOut) q.insert(folderId, it) else q.delete(folderId, it) 
        }
    }
}
