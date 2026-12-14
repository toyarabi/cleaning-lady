package cleaninglady.core.database

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToOneOrNull
import cleaninglady.core.database.db.CleaningLadyDatabase
import cleaninglady.core.model.Scan
import cleaninglady.core.model.ScanCounts
import cleaninglady.core.model.ScanRepository
import cleaninglady.core.model.ScanStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import cleaninglady.core.database.db.Scan as ScanRow

internal class SqlScanRepository(
    private val db: CleaningLadyDatabase,
    private val ioDispatcher: CoroutineDispatcher,
) : ScanRepository {
    private val q = db.scanQueries

    override fun start(folderId: Long, now: Long): Long = db.transactionWithResult {
        q.insert(folderId, now)
        q.lastInsertRowId().executeAsOne()
    }

    override fun updateCounts(scanId: Long, counts: ScanCounts) {
        with(counts) {
            q.updateCounts(
                filesFound.toLong(), bytesFound, filesHashed.toLong(), filesUnchanged.toLong(),
                filesNew.toLong(), filesChanged.toLong(), filesRemoved.toLong(), errors.toLong(), scanId,
            )
        }
    }

    override fun finish(scanId: Long, status: ScanStatus, now: Long, errorMessage: String?) {
        q.finish(status.name, now, errorMessage, scanId)
    }

    override fun scan(id: Long): Scan? = q.selectById(id).executeAsOneOrNull()?.toModel()

    override fun latest(folderId: Long): Scan? = q.selectLatestForFolder(folderId).executeAsOneOrNull()?.toModel()

    override fun observeLatest(folderId: Long): Flow<Scan?> =
        q.selectLatestForFolder(folderId).asFlow().mapToOneOrNull(ioDispatcher).map { it?.toModel() }

    override fun markRunningAsInterrupted(now: Long): Long = db.transactionWithResult {
        q.markRunningAsInterrupted(now).value
    }
}

/** Null for a status this version of the app doesn't know ([storedOrNull]): read as no such scan (it used to throw, in a Flow too). */
private fun ScanRow.toModel(): Scan? {
    val status = storedOrNull<ScanStatus>(status, "scan.status") ?: return null
    return Scan(
        id = id,
        folderId = folder_id,
        startedAt = started_at,
        finishedAt = finished_at,
        status = status,
        counts = ScanCounts(
            filesFound = files_found.toInt(),
            bytesFound = bytes_found,
            filesHashed = files_hashed.toInt(),
            filesUnchanged = files_unchanged.toInt(),
            filesNew = files_new.toInt(),
            filesChanged = files_changed.toInt(),
            filesRemoved = files_removed.toInt(),
            errors = errors.toInt(),
        ),
    )
}
