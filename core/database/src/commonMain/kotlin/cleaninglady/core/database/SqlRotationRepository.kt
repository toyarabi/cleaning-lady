package cleaninglady.core.database

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import cleaninglady.core.database.db.CleaningLadyDatabase
import cleaninglady.core.database.db.Page_rotation
import cleaninglady.core.model.FileType
import cleaninglady.core.model.PageRotation
import cleaninglady.core.model.Rotatable
import cleaninglady.core.model.RotationRepository
import cleaninglady.core.model.RotationTarget
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class SqlRotationRepository(
    private val db: CleaningLadyDatabase,
    private val ioDispatcher: CoroutineDispatcher,
) : RotationRepository {
    private val q = db.rotationQueries

    override fun unchecked(folderId: Long): List<RotationTarget> =
        q.unchecked(folderId, CANDIDATE_TYPES).executeAsList().mapNotNull { row ->
            val fileHash = row.sha256 ?: return@mapNotNull null
            // Unknown reads as FileType.UNKNOWN, which isn't rotatable.
            val type = row.detected_type?.let { fileTypeOf(it, "file.detected_type") } ?: return@mapNotNull null
            RotationTarget(row.id, fileHash, row.rel_path, type).takeIf { Rotatable.supports(type, row.rel_path) }
        }

    override fun saveCheck(fileHash: FileHash, flagged: List<PageRotation>, now: Long) = db.transaction {
        q.deletePages(fileHash)
        flagged.forEach { p ->
            q.insertPage(fileHash, p.page.toLong(), p.pageCount?.toLong(), p.suggested?.toLong(), p.guess.toLong(), p.confidence)
        }
        q.markChecked(fileHash, now)
    }

    override fun observe(folderId: Long): Flow<List<PageRotation>> =
        q.forFolder(folderId).asFlow().mapToList(ioDispatcher).map { rows -> rows.map { it.toModel() } }

    override fun dismiss(keys: Collection<String>) = db.transaction {
        keys.forEach { key ->
            val sha = runCatching { FileHash(key.substringBeforeLast('#')) }.getOrNull() ?: return@forEach
            val page = key.substringAfterLast('#').toLongOrNull() ?: return@forEach
            q.dismiss(sha, page)
        }
    }

    override fun removeOrphans(): Long = db.transactionWithResult {
        q.deleteOrphanPages()
        q.deleteOrphanChecks().value
    }

    private companion object {
        /** The detected types [Rotatable] may accept; the extension rule is applied after the query. */
        val CANDIDATE_TYPES = listOf(FileType.PDF, FileType.JPEG, FileType.PNG, FileType.BMP, FileType.TIFF).map { it.name }
    }
}

private fun Page_rotation.toModel() = PageRotation(
    fileHash = sha256,
    page = page.toInt(),
    pageCount = page_count?.toInt(),
    suggested = suggested?.toInt(),
    guess = guess.toInt(),
    confidence = confidence,
)
