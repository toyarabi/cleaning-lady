package cleaninglady.core.database

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import cleaninglady.core.database.db.CleaningLadyDatabase
import cleaninglady.core.model.Folder
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.ScanOptions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import cleaninglady.core.database.db.Folder as FolderRow

internal class SqlFolderRepository(
    private val db: CleaningLadyDatabase,
    private val ioDispatcher: CoroutineDispatcher,
) : FolderRepository {
    private val q = db.folderQueries

    override fun add(path: String, options: ScanOptions, now: Long): Folder = db.transactionWithResult {
        q.selectByPath(path).executeAsOneOrNull()?.toModel() ?: run {
            q.insert(path, options.includeSubfolders.toLong(), options.includeHidden.toLong(), options.checkRotation.toLong(), now)
            Folder(q.lastInsertRowId().executeAsOne(), path, options, now)
        }
    }

    override fun folder(id: Long): Folder? = q.selectById(id).executeAsOneOrNull()?.toModel()

    override fun folders(): List<Folder> = q.selectAll().executeAsList().map { it.toModel() }

    override fun observeAll(): Flow<List<Folder>> = q.selectAll().asFlow().mapToList(ioDispatcher).map { rows -> rows.map { it.toModel() } }

    override fun updateOptions(id: Long, options: ScanOptions) {
        q.updateOptions(options.includeSubfolders.toLong(), options.includeHidden.toLong(), options.checkRotation.toLong(), id)
    }

    override fun remove(id: Long) {
        q.deleteById(id)
    }
}

private fun FolderRow.toModel() =
    Folder(id, path, ScanOptions(include_subfolders != 0L, include_hidden != 0L, check_rotation != 0L), added_at)

internal fun Boolean.toLong(): Long = if (this) 1L else 0L
