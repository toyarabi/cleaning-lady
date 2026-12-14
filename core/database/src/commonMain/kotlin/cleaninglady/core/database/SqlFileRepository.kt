package cleaninglady.core.database

import app.cash.sqldelight.coroutines.asFlow
import cleaninglady.core.database.db.CleaningLadyDatabase
import cleaninglady.core.model.DuplicateGroup
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FileWrite
import cleaninglady.core.model.FolderSummary
import cleaninglady.core.model.OtherCopy
import cleaninglady.core.model.ScannedFile
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import cleaninglady.core.database.db.File_ as FileRow

internal class SqlFileRepository(
    private val db: CleaningLadyDatabase,
    private val ioDispatcher: CoroutineDispatcher,
) : FileRepository {
    private val q = db.fileQueries

    override fun find(folderId: Long, relPath: String): ScannedFile? =
        q.selectByPath(folderId, relPath).executeAsOneOrNull()?.toModel()

    override fun saveBatch(folderId: Long, scanId: Long, writes: List<FileWrite>) {
        db.transaction {
            for (write in writes) when (write) {
                is FileWrite.Unchanged -> q.markSeen(scanId, write.fileId)
                is FileWrite.Upsert -> q.upsert(
                    folder_id = folderId,
                    rel_path = write.relPath,
                    size = write.size,
                    modified_at = write.modifiedAt,
                    sha256 = write.fileHash,
                    detected_type = write.detectedType?.name,
                    ext_mismatch = write.extensionMismatch.toLong(),
                    error = write.error,
                    first_seen_scan_id = scanId,
                    last_seen_scan_id = scanId,
                )
            }
        }
    }

    override fun removeMissing(folderId: Long, scanId: Long): Int = db.transactionWithResult {
        q.deleteMissing(folderId, scanId).value.toInt()
    }

    override fun files(folderId: Long): List<ScannedFile> = q.selectAllForFolder(folderId).executeAsList().map { it.toModel() }

    override fun copiesInOtherFolders(folderId: Long): List<OtherCopy> =
        q.copiesInOtherFolders(folderId).executeAsList().mapNotNull { row -> row.sha256?.let { OtherCopy(it, row.folder_path, row.rel_path) } }

    override fun summary(folderId: Long): FolderSummary = db.transactionWithResult {
        val totals = q.summary(folderId).executeAsOne()
        val dupes = q.duplicateStats(folderId).executeAsOne()
        FolderSummary(
            files = totals.files,
            // SQLDelight types COALESCE(SUM(...)) columns as nullable; they never are.
            bytes = totals.bytes ?: 0,
            mismatches = totals.mismatches ?: 0,
            unreadable = totals.unreadable ?: 0,
            duplicateGroups = dupes.group_count,
            duplicateFiles = dupes.file_count ?: 0,
            reclaimableBytes = dupes.reclaimable?.toLong() ?: 0,
        )
    }

    // Re-queried whenever the file table changes: once (both queries in summary()), on the IO dispatcher, not on the
    // collector's thread (Main in the view models). Changes during a query come as one more emission.
    override fun observeSummary(folderId: Long): Flow<FolderSummary> =
        q.summary(folderId).asFlow().conflate().map { withContext(ioDispatcher) { summary(folderId) } }

    /** Largest space to win first (size × extra copies), then by hash so the order is stable. */
    override fun duplicateGroups(folderId: Long): List<DuplicateGroup> =
        q.duplicateFiles(folderId).executeAsList()
            .groupBy { it.sha256!! }
            .map { (fileHash, rows) -> DuplicateGroup(fileHash, rows.maxOf { it.size }, rows.map { it.toModel() }) }
            .sortedWith(compareByDescending<DuplicateGroup> { it.size * (it.files.size - 1) }.thenBy { it.fileHash.value })

    override fun mismatches(folderId: Long): List<ScannedFile> = q.selectMismatches(folderId).executeAsList().map { it.toModel() }

    override fun unreadable(folderId: Long): List<ScannedFile> = q.selectUnreadable(folderId, ::FileRow).executeAsList().map { it.toModel() }
}

private fun FileRow.toModel() = ScannedFile(
    id = id,
    folderId = folder_id,
    relPath = rel_path,
    size = size,
    modifiedAt = modified_at,
    fileHash = sha256,
    detectedType = detected_type?.let { fileTypeOf(it, "file.detected_type") },
    extensionMismatch = ext_mismatch != 0L,
    error = error,
    firstSeenScanId = first_seen_scan_id,
    lastSeenScanId = last_seen_scan_id,
)
