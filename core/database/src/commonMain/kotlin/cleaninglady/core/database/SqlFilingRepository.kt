package cleaninglady.core.database

import cleaninglady.core.database.db.CleaningLadyDatabase
import cleaninglady.core.database.db.Filing
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FilingOutcome
import cleaninglady.core.model.FilingRecord
import cleaninglady.core.model.FilingRepository
import cleaninglady.core.model.SortMode
import cleaninglady.core.model.value.FileHash

internal class SqlFilingRepository(db: CleaningLadyDatabase) : FilingRepository {
    private val q = db.filingQueries

    override fun record(record: FilingRecord) {
        with(record) {
            q.insert(
                run_at = runAt,
                filed_at = filedAt,
                sha256 = fileHash,
                size = size,
                source_folder = sourceFolder,
                source_path = sourcePath,
                destination = destination,
                mode = mode.name,
                outcome = outcome.name,
                target = target,
                trashed_archived = trashedArchived.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                doc_type = type?.name,
                doc_date = date,
                detail = detail,
            )
        }
    }

    override fun forContent(fileHash: FileHash): List<FilingRecord> = 
        q.forContent(fileHash).executeAsList().mapNotNull { it.toModel() }

    override fun forFolderContents(folderId: Long): List<FilingRecord> =
        q.forFolderContents(folderId).executeAsList().mapNotNull { it.toModel() }
}

/**
 * Null for a mode or outcome this version of the app doesn't know ([storedOrNull]): left out of the history
 * rather than shown as something else (they used to read as a failed copy).
 */
private fun Filing.toModel(): FilingRecord? {
    val mode = storedOrNull<SortMode>(mode, "filing.mode") ?: return null
    val outcome = storedOrNull<FilingOutcome>(outcome, "filing.outcome") ?: return null
    return FilingRecord(
        runAt = run_at,
        filedAt = filed_at,
        fileHash = sha256,
        size = size,
        sourceFolder = source_folder,
        sourcePath = source_path,
        destination = destination,
        mode = mode,
        outcome = outcome,
        target = target,
        trashedArchived = trashed_archived?.split('\n').orEmpty(),
        // As filed, also a type the document types file no longer has.
        type = doc_type?.let(::DocumentType),
        date = doc_date,
        detail = detail,
    )
}
