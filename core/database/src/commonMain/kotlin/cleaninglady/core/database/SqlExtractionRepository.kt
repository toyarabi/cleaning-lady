package cleaninglady.core.database

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import cleaninglady.core.database.db.CleaningLadyDatabase
import cleaninglady.core.database.db.Extracted_text
import cleaninglady.core.model.ExtractedText
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionRepository
import cleaninglady.core.model.ExtractionStatus
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.FileType
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class SqlExtractionRepository(
    db: CleaningLadyDatabase,
    private val ioDispatcher: CoroutineDispatcher,
) : ExtractionRepository {
    private val q = db.extracted_textQueries

    override fun pending(folderId: Long, types: Set<FileType>, method: ExtractionMethod): List<ExtractionTarget> =
        q.pending(folderId, types.map { it.name }, method.name).executeAsList().mapNotNull { row ->
            row.sha256?.let { ExtractionTarget(it, row.rel_path, row.size, row.modified_at) }
        }

    override fun targets(folderId: Long, types: Set<FileType>): List<ExtractionTarget> =
        q.targets(folderId, types.map { it.name }).executeAsList().mapNotNull { row ->
            row.sha256?.let { ExtractionTarget(it, row.rel_path, row.size, row.modified_at) }
        }

    override fun pendingOcr(folderId: Long, types: Set<FileType>, markedBy: ExtractionMethod, method: ExtractionMethod): List<ExtractionTarget> =
        q.pendingOcr(folderId, types.map { it.name }, markedBy.name, method.name).executeAsList().mapNotNull { row ->
            row.sha256?.let { ExtractionTarget(it, row.rel_path, row.size, row.modified_at) }
        }

    override fun save(text: ExtractedText) {
        q.upsert(
            sha256 = text.fileHash,
            method = text.method.name,
            text = text.text,
            page_count = text.pageCount?.toLong(),
            truncated = text.truncated.toLong(),
            error = text.error,
            extracted_at = text.extractedAt,
            ocr_pages = text.ocrPages.takeIf { it.isNotEmpty() }?.joinToString(","),
            // As SQLite's length() and the 10.sqm backfill: characters (a surrogate pair is one), readable = not only
            // spaces, tabs and line breaks.
            chars = text.text.count { !it.isLowSurrogate() }.toLong(),
            has_text = if (text.text.trim(' ', '\t', '\n', '\r').isNotEmpty()) 1L else 0L,
        )
    }

    override fun find(fileHash: FileHash, method: ExtractionMethod): ExtractedText? =
        q.select(fileHash, method.name).executeAsOneOrNull()?.toModel()

    override fun observeStatuses(folderId: Long): Flow<List<ExtractionStatus>> =
        q.statusesForFolder(folderId).asFlow().mapToList(ioDispatcher).map { rows ->
            rows.mapNotNull { row ->
                // A method this version of the app doesn't know is left out ([storedOrNull]).
                val method = storedOrNull<ExtractionMethod>(row.method, "extracted_text.method") ?: return@mapNotNull null
                ExtractionStatus(row.sha256, method, row.chars, row.page_count?.toInt(), row.error, pages(row.ocr_pages))
            }
        }
}

/** Null for a method this version of the app doesn't know ([storedOrNull]). */
private fun Extracted_text.toModel(): ExtractedText? {
    val method = storedOrNull<ExtractionMethod>(method, "extracted_text.method") ?: return null
    return ExtractedText(
        fileHash = sha256,
        method = method,
        text = text,
        pageCount = page_count?.toInt(),
        truncated = truncated != 0L,
        error = error,
        extractedAt = extracted_at,
        ocrPages = pages(ocr_pages),
    )
}

/** "1,3" → [1, 3]. */
private fun pages(stored: String?): List<Int> = stored?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
