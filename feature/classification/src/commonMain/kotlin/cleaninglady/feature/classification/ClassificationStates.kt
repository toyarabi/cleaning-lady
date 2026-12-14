package cleaninglady.feature.classification

import cleaninglady.core.model.FileKind
import cleaninglady.core.classification.DateFinder
import cleaninglady.core.designsystem.component.Sort
import cleaninglady.core.designsystem.component.DateMark
import cleaninglady.core.designsystem.component.QuickLookContent
import cleaninglady.core.designsystem.component.QuickLookLine
import cleaninglady.core.filesystem.PdfPage
import cleaninglady.core.model.ClassificationProgress
import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.ClassificationTarget
import cleaninglady.core.model.DocumentClassification
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ClassificationOrigin
import cleaninglady.core.model.FileType
import cleaninglady.core.model.Folder
import cleaninglady.core.model.FolderTemplate
import cleaninglady.core.model.JobState
import cleaninglady.core.model.ScannedFile
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.model.folderName
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate

/**
 * The Classification screen's state from the folder's documents, the classifications stored, the run
 * and what the user picked: pure, no I/O. [displayPath] shows the folder as the user knows it.
 */
internal class ClassificationStates(private val displayPath: (String) -> String) {
    fun ClassificationFolder.toState(
        progress: ClassificationProgress?,
        job: JobState<ClassificationProgress>,
        ui: ClassificationUi,
        settings: ClassificationSettings,
        checkedAll: Set<Long>,
    ): ClassificationState {
        val running = progress?.takeIf { it.folderId == folder.id }
        // Each queued content's place, 1 = next: looked up for every document.
        val queued = HashMap<FileHash, Int>().apply { running?.queued?.forEachIndexed { i, sha -> putIfAbsent(sha, i + 1) } }
        val all = documents.map { (target, file) -> row(target, file, stored[target.fileHash], running, queued, settings, target.fileHash in leftOut, target.fileHash in noText) }
        val classified = all.mapNotNull { it.status as? DocumentStatus.Classified }
        val rows = all.filter { passes(it, ui.filter) }.sortedBy(ui.sort)
        val checkedFileHashes = all.filter { !it.leftOut && idsBySha[it.fileHash].orEmpty().any { it in checkedAll } }.mapTo(hashSetOf<FileHash>()) { it.fileHash }
        // A re-run covers the checked documents when any are checked.
        val scoped = all.filter { !it.leftOut && (checkedFileHashes.isEmpty() || it.fileHash in checkedFileHashes) }.mapNotNull { it.status as? DocumentStatus.Classified }
        val selectedRow = rows.find { it.fileHash == ui.selected } ?: rows.firstOrNull()
        val takeable = all.filter { !it.leftOut && it.status != DocumentStatus.NoText }
        return ClassificationState(
            folderPath = displayPath(folder.path),
            documentCount = all.size,
            classifiedCount = classified.size,
            reviewCount = reviewCount(progress),
            correctedCount = classified.count { it.corrected },
            toConfirmCount = all.count { !it.leftOut && (it.status as? DocumentStatus.Classified)?.reviewed == false },
            rerunConfirmation = if (ui.confirmRerun) {
                RerunConfirmation(corrected = scoped.count { it.corrected }, confirmed = scoped.count { it.reviewed })
            } else null,
            typeCounts = DocumentType.entries.associateWith { t -> classified.count { it.type == t } },
            filter = ui.filter,
            sort = ui.sort,
            rows = rows,
            detail = selectedRow?.let { detail(it, ui, settings) },
            run = running?.let { p ->
                val finished = p.done + p.skipped
                RunProgress(
                    position = (finished + 1).coerceAtMost(p.total),
                    total = p.total,
                    fraction = if (p.total == 0) 0f else finished.toFloat() / p.total,
                    currentFile = p.currentFile?.let { "${folderName(folder.path)}/$it" },
                    nextFile = p.queued.firstOrNull()?.let { next -> documents.find { it.first.fileHash == next }?.second?.name },
                    current = rows.find { it.status == DocumentStatus.Classifying }?.fileHash,
                )
            },
            overall = OverallProgress(
                done = takeable.count { it.status is DocumentStatus.Classified },
                pending = takeable.count { it.status is DocumentStatus.Queued || it.status == DocumentStatus.Classifying },
                total = takeable.size,
            ),
            problem = problem(job),
            checkedFileHashes = checkedFileHashes,
            checkedOutside = checkedFileHashes.size - rows.count { it.fileHash in checkedFileHashes },
            checkedClassified = all.count { it.fileHash in checkedFileHashes && it.status is DocumentStatus.Classified },
            selectMenu = selectMenu(rows.filter { !it.leftOut }),
            leftOutCount = all.count { it.leftOut },
            remainingCount = all.count { !it.leftOut && it.status == DocumentStatus.NotClassified },
            noTextCount = all.count { !it.leftOut && it.status == DocumentStatus.NoText },
        )
    }

    /** Why this folder's last run failed, or why documents were skipped in it. */
    fun ClassificationFolder.problem(job: JobState<ClassificationProgress>): Problem? = when (job) {
        is JobState.Failed -> job.message.takeIf { job.progress.folderId == folder.id }?.let { Problem(it, runFailed = true) }
        is JobState.Running -> job.progress.takeIf { it.folderId == folder.id && it.skipped > 0 }?.problem?.let { Problem(it, runFailed = false) }
        is JobState.Completed -> job.result.takeIf { it.folderId == folder.id && it.skipped > 0 }?.problem?.let { Problem(it, runFailed = false) }
        is JobState.Cancelled -> job.progress.takeIf { it.folderId == folder.id && it.skipped > 0 }?.problem?.let { Problem(it, runFailed = false) }
        JobState.Idle -> null
    }

    fun ClassificationFolder.detail(row: DocumentRow, ui: ClassificationUi, settings: ClassificationSettings): DocumentDetail {
        val status = row.status as? DocumentStatus.Classified ?: return DocumentDetail(row)
        val c = stored.getValue(row.fileHash)
        val draft = ui.dateDraft?.takeIf { it.first == row.fileHash }?.second
        return DocumentDetail(
            row = row,
            reason = c.reason.ifBlank { null },
            destination = settings.rule(status.type).takeIf { it.sort }?.let { FolderTemplate.render(it.folder, status.date) + "/" },
            foundDates = c.dates.map { FoundDateOption(it.date, it.context, modelPick = it.date == c.date, chosen = it.date == status.date) },
            dateText = draft ?: status.date?.toString().orEmpty(),
            dateInvalid = when {
                draft == null -> status.date == null && status.dateRequired
                draft.isBlank() -> status.dateRequired
                else -> parseDate(draft) == null
            },
        )
    }

    /**
     * Classified documents that need review, as [toState] counts them but without building the rows: the
     * Classification tab's badge, shown on every screen. Not while being classified again (or queued for it).
     */
    fun ClassificationFolder.reviewCount(progress: ClassificationProgress?): Int {
        val running = progress?.takeIf { it.folderId == folder.id }
        val queued = running?.queued?.toHashSet().orEmpty()
        return documents.count { (target, _) ->
            val c = stored[target.fileHash]
            c != null && c.needsReview && running?.currentFileHash != target.fileHash && target.fileHash !in queued
        }
    }

    private fun row(
        target: ClassificationTarget,
        file: ScannedFile,
        c: DocumentClassification?,
        progress: ClassificationProgress?,
        /** [progress]'s queue: each content's place, 1 = next. */
        queued: Map<FileHash, Int>,
        settings: ClassificationSettings,
        leftOut: Boolean,
        noText: Boolean,
    ): DocumentRow {
        val type = file.detectedType ?: FileType.UNKNOWN
        val status = when {
            noText && c == null -> DocumentStatus.NoText
            progress?.currentFileHash == target.fileHash -> DocumentStatus.Classifying
            target.fileHash in queued -> DocumentStatus.Queued(queued.getValue(target.fileHash))
            c == null -> DocumentStatus.NotClassified
            else -> DocumentStatus.Classified(
                type = c.finalType,
                modelType = c.type,
                confidence = c.confidence,
                date = c.finalDate,
                modelDate = c.date,
                typeCorrected = c.userType != null && c.userType != c.type,
                dateCorrected = c.userDate != null && c.userDate != c.date,
                needsReview = c.needsReview,
                reviewed = c.reviewed,
                overflow = c.overflow,
                dateRequired = FolderTemplate.usesDate(settings.rule(c.finalType).folder),
                noText = c.origin == ClassificationOrigin.PHOTO_WITHOUT_TEXT,
                byFormat = c.origin == ClassificationOrigin.FILE_FORMAT,
                byHand = c.origin == ClassificationOrigin.BY_HAND,
            )
        }
        return DocumentRow(
            fileHash = target.fileHash,
            fileId = file.id,
            name = file.name,
            relPath = file.relPath,
            fileType = type,
            extension = file.extension,
            extensionMismatch = file.extensionMismatch,
            size = file.size,
            kind = kind(type),
            status = status,
            leftOut = leftOut,
        )
    }
}

internal class ClassificationFolder(
    val folder: Folder,
    /** One file per content with extracted text, or that could be read but has none ([noText]), by path. */
    val documents: List<Pair<ClassificationTarget, ScannedFile>>,
    val stored: Map<FileHash, DocumentClassification>,
    /** The ids of all files of each content, to match the checked files (they are by file id). */
    val idsBySha: Map<FileHash, Set<Long>>,
    /** Hashes of the contents left out. */
    val leftOut: Set<FileHash>,
    /** Hashes of the listed contents without extracted text. */
    val noText: Set<FileHash>,
)

internal class Targets(val documents: List<Pair<ClassificationTarget, ScannedFile>>, val idsBySha: Map<FileHash, Set<Long>>, val noText: Set<FileHash>)

internal data class ClassificationUi(
    val filter: DocumentFilter = DocumentFilter.All,
    val sort: Sort<DocumentColumn>? = null,
    /** The large preview over the list is open (Space). */
    val quickLook: Boolean = false,
    /** It shows the text the model read rather than the document itself (T). */
    val quickLookText: Boolean = false,
    /** Null: the first row of the filter. */
    val selected: FileHash? = null,
    /** The document last checked or unchecked: Shift-click checks from there. */
    val anchor: FileHash? = null,
    /** What is typed in the date field, for a document (hash); null shows the stored date. */
    val dateDraft: Pair<FileHash, String>? = null,
    /** "Re-run classification" is asking to drop corrections and confirmations. */
    val confirmRerun: Boolean = false,
)

internal fun passes(row: DocumentRow, filter: DocumentFilter): Boolean {
    val c = row.status as? DocumentStatus.Classified
    return when (filter) {
        DocumentFilter.All -> true
        is DocumentFilter.Type -> c?.type == filter.type
        DocumentFilter.NeedsReview -> c?.needsReview == true
        DocumentFilter.NotClassified -> row.status == DocumentStatus.NotClassified && !row.leftOut
        DocumentFilter.Corrected -> c?.corrected == true
        DocumentFilter.ToConfirm -> c?.reviewed == false && !row.leftOut
        // Typed by hand stays listed, so its date can be added and it confirmed right there.
        DocumentFilter.NoText -> (row.status == DocumentStatus.NoText || c?.byHand == true) && !row.leftOut
        DocumentFilter.LeftOut -> row.leftOut
    }
}

/**
 * [text] as quick-look lines, up to [QUICK_LOOK_CHARS]. A line is marked with a found date when it
 * holds that date's context (the line the date was found on, maybe shortened with "…"); with the
 * chosen date when it is one of them.
 */
internal fun quickLookPage(text: String, found: List<FoundDateOption>): QuickLookContent.Page {
    val cores = found.map { it to it.context.removePrefix("…").removeSuffix("…").trim() }.filter { it.second.isNotEmpty() }
    val lines = text.take(QUICK_LOOK_CHARS).split('\n').map { line ->
        val hits = if (line.isBlank()) emptyList() else cores.filter { (_, core) -> core in line }.map { it.first }
        val chosen = hits.firstOrNull { it.chosen }
        QuickLookLine(line, date = (chosen ?: hits.firstOrNull())?.date, chosen = chosen != null)
    }
    return QuickLookContent.Page(lines, truncated = text.length > QUICK_LOOK_CHARS)
}

/**
 * Up to [EXCERPT_LINES] lines of [text] on each side of the first line holding a date's [context]
 * (as in [quickLookPage]); null when no line holds it. Extracted text is spaced out for layout, so
 * runs of spaces become one and a run of blank lines one blank line; long lines are shortened.
 */
internal fun dateExcerpt(text: String, context: String): DateExcerpt? {
    val spaces = Regex("\\s+")
    val core = context.removePrefix("…").removeSuffix("…").replace(spaces, " ").trim().takeIf { it.isNotEmpty() } ?: return null
    val all = text.split('\n').map { it.replace(spaces, " ").trim() }
    val at = all.indexOfFirst { core in it }.takeIf { it >= 0 } ?: return null

    // Walks away from the date's line, a run of blank lines counting as one line.
    fun around(indices: IntProgression): Pair<List<String>, Boolean> {
        val lines = mutableListOf<String>()
        for (i in indices) {
            if (all[i].isEmpty() && lines.lastOrNull()?.isEmpty() == true) continue
            if (lines.size == EXCERPT_LINES) return lines to true
            lines += all[i]
        }
        return lines to false
    }
    val (before, moreBefore) = around(at - 1 downTo 0)
    val (after, moreAfter) = around(at + 1 until all.size)
    return DateExcerpt(
        before = before.reversed().map { shorten(it) },
        line = shortenAround(all[at], core),
        after = after.map { shorten(it) },
        moreBefore = moreBefore,
        moreAfter = moreAfter,
        lineNumber = at + 1,
        lineCount = all.size,
    )
}

internal fun shorten(line: String): String =
    if (line.length <= EXCERPT_LINE_CHARS) line else line.take(EXCERPT_LINE_CHARS).substringBeforeLast(' ') + "…"

/** [line] cut to about [EXCERPT_LINE_CHARS] around [core], at spaces. */
internal fun shortenAround(line: String, core: String): String {
    if (line.length <= EXCERPT_LINE_CHARS) return line
    val at = line.indexOf(core)
    val side = maxOf(0, (EXCERPT_LINE_CHARS - core.length) / 2)
    var from = maxOf(0, at - side)
    var to = minOf(line.length, at + core.length + side)
    if (from > 0) from = line.indexOf(' ', from).takeIf { it in from until at }?.plus(1) ?: from
    if (to < line.length) to = line.lastIndexOf(' ', to).takeIf { it >= at + core.length } ?: to
    return (if (from > 0) "…" else "") + line.substring(from, to) + (if (to < line.length) "…" else "")
}

/** The hover excerpt shows this many lines before and after a found date's line (design: 4). */
internal const val EXCERPT_LINES = 4

/** Longer excerpt lines are shortened: the card is 380dp wide. */
internal const val EXCERPT_LINE_CHARS = 200

/**
 * Where the found dates are written on a PDF [page]: every place, each marked as the document's
 * date when it is. A date broken over two lines isn't marked.
 */
internal fun dateMarks(page: PdfPage, found: List<FoundDateOption>): List<DateMark> {
    if (found.isEmpty() || page.width <= 0f || page.height <= 0f) return emptyList()
    val chosen = found.associate { it.date to it.chosen }
    return DateFinder.occurrences(page.text).mapNotNull { o ->
        val isChosen = chosen[o.date] ?: return@mapNotNull null
        if ('\n' in page.text.substring(o.range)) return@mapNotNull null
        val boxes = o.range.mapNotNull { page.boxes.getOrNull(it) }.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        DateMark(
            o.date,
            isChosen,
            left = boxes.minOf { it.left } / page.width,
            top = boxes.minOf { it.top } / page.height,
            right = boxes.maxOf { it.right } / page.width,
            bottom = boxes.maxOf { it.bottom } / page.height,
        )
    }
}



/** The quick look shows a text up to here: a Compose text of megabytes is slow to lay out. */
internal const val QUICK_LOOK_CHARS = 100_000


/** A document with text is a PDF or Office file, an image, or a text file. */
internal fun kind(type: FileType): FileKind = when (type) {
    FileType.PNG, FileType.JPEG, FileType.GIF, FileType.WEBP, FileType.TIFF, FileType.BMP, FileType.HEIC -> FileKind.IMAGE
    FileType.TEXT -> FileKind.TEXT
    else -> FileKind.DOCUMENT
}

/**
 * "2026-09-18" or "18-09-2026", with `-`, `.` or `/` between the parts, day and month with one or two digits
 * ("2026-9-18"); or eight digits, "20260918" or "18092026". The year always has four digits, so the order is
 * never in doubt, and a half-typed date (a year short of four digits) isn't one yet. Null for anything else.
 */
internal fun parseDate(text: String): LocalDate? {
    val t = text.trim()
    if (t.length == 8 && t.all { it.isDigit() }) {
        val iso = date(t.substring(0, 4), t.substring(4, 6), t.substring(6))?.takeIf { it.year in PLAUSIBLE_YEARS }
        val dayFirst = date(t.substring(4), t.substring(2, 4), t.substring(0, 2))?.takeIf { it.year in PLAUSIBLE_YEARS }
        return iso ?: dayFirst ?: date(t.substring(0, 4), t.substring(4, 6), t.substring(6)) ?: date(t.substring(4), t.substring(2, 4), t.substring(0, 2))
    }
    val parts = t.split('-', '.', '/')
    if (parts.size != 3) return null
    return when {
        parts[0].length == 4 -> date(parts[0], parts[1], parts[2])
        parts[2].length == 4 -> date(parts[2], parts[1], parts[0])
        else -> null
    }
}

/** Typed digits that read as two dates ("20111201") are taken in the order whose year is plausible. */
internal val PLAUSIBLE_YEARS = 1950..2100

internal fun date(year: String, month: String, day: String): LocalDate? {
    if (year.length != 4 || month.length !in 1..2 || day.length !in 1..2) return null
    val (y, m, d) = listOf(year, month, day).map { it.toIntOrNull() ?: return null }
    return try {
        LocalDate(y, m, d)
    } catch (_: IllegalArgumentException) {
        null
    }
}

/**
 * [this] ordered by [sort]; ties keep the name order. Documents without a value for the column
 * (not classified, no date) stay last whichever way it goes. Without a sort the order is left as it is.
 */
internal fun List<DocumentRow>.sortedBy(sort: Sort<DocumentColumn>?): List<DocumentRow> {
    if (sort == null) return this
    val byName = compareBy<DocumentRow, String>(String.CASE_INSENSITIVE_ORDER) { it.relPath }
    fun <K : Comparable<K>> ordered(key: (DocumentRow) -> K?): List<DocumentRow> {
        val (with, without) = partition { key(it) != null }
        val order = compareBy<DocumentRow> { key(it)!! }
        return with.sortedWith((if (sort.descending) order.reversed() else order).thenComparing(byName)) + without.sortedWith(byName)
    }
    fun classified(row: DocumentRow) = row.status as? DocumentStatus.Classified
    return when (sort.column) {
        DocumentColumn.Name -> sortedWith(if (sort.descending) byName.reversed() else byName)
        DocumentColumn.Type -> ordered { classified(it)?.type?.label?.lowercase() }
        DocumentColumn.Size -> ordered { it.size }
        DocumentColumn.Date -> ordered { classified(it)?.date }
        DocumentColumn.Confidence -> ordered { classified(it)?.confidence }
        DocumentColumn.Review -> ordered { r -> classified(r)?.let { if (it.needsReview) 0 else if (it.reviewed) 2 else 1 } }
    }
}
