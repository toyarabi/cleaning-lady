package cleaninglady.core.database

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import cleaninglady.core.database.db.Classification
import cleaninglady.core.database.db.CleaningLadyDatabase
import cleaninglady.core.model.ClassificationOrigin
import cleaninglady.core.model.ClassificationRepository
import cleaninglady.core.model.ClassificationTarget
import cleaninglady.core.model.DocumentClassification
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FoundDate
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate

internal class SqlClassificationRepository(
    db: CleaningLadyDatabase,
    private val ioDispatcher: CoroutineDispatcher,
) : ClassificationRepository {
    private val q = db.classificationQueries

    // ClassificationRepository implementation
    override fun targets(folderId: Long): List<ClassificationTarget> =
        q.targets(folderId).executeAsList().mapNotNull { row ->
            row.sha256?.let { ClassificationTarget(it, row.rel_path, fileType(row.detected_type)) }
        }

    override fun pending(folderId: Long): List<ClassificationTarget> =
        q.pending(folderId).executeAsList().mapNotNull { row -> row.sha256?.let { ClassificationTarget(it, row.rel_path, fileType(row.detected_type)) } }

    override fun saveResult(result: DocumentClassification, startOver: Boolean) {
        val foundDatesText = result.dates.joinToString("\n") { "${it.date}\t${it.context.replace("\t", " ")}" }
        q.transaction {
            q.saveResult(
                sha256 = result.fileHash,
                type = result.type.name,
                confidence = result.confidence,
                reason = result.reason,
                date = result.date?.toString(),
                found_dates = foundDatesText,
                model = result.model,
                source_method = result.sourceMethod?.name ?: NO_TEXT,
                trimmed = if (result.trimmed) 1 else 0,
                overflow = if (result.overflow) 1 else 0,
                classified_at = result.classifiedAt,
                origin = result.origin.name,
            )
            if (startOver) q.resetReview(result.fileHash)
        }
    }

    override fun find(fileHash: FileHash): DocumentClassification? = 
        q.select(fileHash).executeAsOneOrNull()?.toModel()

    override fun observe(folderId: Long): Flow<List<DocumentClassification>> =
        q.forFolder(folderId).asFlow().mapToList(ioDispatcher).map { rows -> 
            rows.mapNotNull { it.toModel() } 
        }

    override fun setUserType(fileHash: FileHash, type: DocumentType?) = 
        q.setUserType(type?.name, fileHash).let { }

    override fun setUserDate(fileHash: FileHash, date: LocalDate?) = 
        q.setUserDate(date?.toString(), fileHash).let { }

    override fun confirm(fileHash: FileHash) = q.confirm(fileHash).let { }
}

/** Null for a method or origin this version of the app doesn't know ([storedOrNull]): left out, so read as not classified. */
private fun Classification.toModel(): DocumentClassification? {
    val type = documentTypeOf(type, "classification.type")
    val method = if (source_method == NO_TEXT) null else storedOrNull<ExtractionMethod>(source_method, "classification.source_method") ?: return null
    val origin = storedOrNull<ClassificationOrigin>(origin, "classification.origin") ?: return null
    return DocumentClassification(
        fileHash = sha256,
        type = type,
        confidence = confidence,
        reason = reason,
        date = date?.let(::parseDate),
        dates = found_dates.lineSequence().mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab < 0) return@mapNotNull null
            parseDate(line.substring(0, tab))?.let { FoundDate(it, line.substring(tab + 1)) }
        }.toList(),
        model = model,
        sourceMethod = method,
        trimmed = trimmed != 0L,
        overflow = overflow != 0L,
        classifiedAt = classified_at,
        userType = user_type?.let { documentTypeOf(it, "classification.user_type") },
        userDate = user_date?.let(::parseDate),
        reviewed = reviewed != 0L,
        origin = origin,
    )
}

private fun fileType(name: String?): FileType? = name?.let { fileTypeOf(it, "file.detected_type") }

private fun parseDate(iso: String): LocalDate? = try {
    LocalDate.parse(iso)
} catch (_: IllegalArgumentException) {
    null
}

/** The source method stored when no text was read. */
private const val NO_TEXT = "NONE"
