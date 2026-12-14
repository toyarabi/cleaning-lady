package cleaninglady.feature.extraction

import cleaninglady.core.model.value.FileHash
import cleaninglady.core.model.FileKind
import cleaninglady.core.model.ExtractionRunner
import cleaninglady.core.designsystem.component.Sort
import cleaninglady.core.designsystem.component.QuickLook
import cleaninglady.core.designsystem.component.QuickLookContent
import cleaninglady.core.designsystem.component.QuickLookLine
import cleaninglady.core.designsystem.component.QuickLookPage
import cleaninglady.core.designsystem.component.QuickLookPages
import cleaninglady.core.designsystem.component.Thumbnail
import cleaninglady.core.designsystem.format.TimeLabels
import cleaninglady.core.filesystem.PdfPage
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionProgress
import cleaninglady.core.model.ExtractionStatus
import cleaninglady.core.designsystem.component.LARGE_FILE_BYTES
import cleaninglady.core.model.FileType
import cleaninglady.core.model.Folder
import cleaninglady.core.model.ScannedFile
import cleaninglady.core.model.folderName
import kotlinx.coroutines.flow.map

/**
 * The Content Extraction screen's state from the folder's files, the stored texts, the run and what the user
 * picked: pure, no I/O. [extraction] says which files can be read and how; [displayPath] shows paths as the user
 * knows them; [labels] words the dates.
 */
internal class ExtractionStates(
    private val extraction: ExtractionRunner,
    private val displayPath: (String) -> String,
    private val labels: TimeLabels,
) {
    inner class FolderData(
        val folder: Folder,
        /** Readable files: each has a hash and a detected type. */
        val files: List<ScannedFile>,
        private val stored: Map<Pair<FileHash, ExtractionMethod>, ExtractionStatus>,
        /** The contents left out. */
        val leftOut: Set<FileHash>,
    ) {
        /** As the design writes relative paths: "Inbox/bank/". */
        val folderName: String = folderName(folder.path)

        /**
         * What is stored by the first method for the file's type (there is one per type for now);
         * when that result marked pages for OCR, the OCR step's result instead once there is one.
         * Also while those methods are turned off in Settings: stored text stays.
         */
        fun stored(file: ScannedFile): ExtractionStatus? {
            val method = extraction.methodsFor(file.type, file.extension, evenIfOff = true).firstOrNull() ?: return null
            val sha = file.fileHash ?: return null
            val base = stored[sha to method] ?: return null
            if (base.error != null || base.ocrPages.isEmpty()) return base
            val ocr = extraction.followUpFor(method, evenIfOff = true) ?: return base
            return stored[sha to ocr] ?: base
        }

        /** [id] if it passes [filter], otherwise the first file that does in [sort] order. */
        fun pick(filter: FileFilter, id: Long?, sort: Sort<ContentSortColumn>?): ScannedFile? {
            val visible = files.filter { passes(it, filter, leftOut) }
            visible.find { it.id == id }?.let { return it }
            if (sort == null) return visible.firstOrNull()
            val first = visible.map { it.toRow(status(it, stored(it), null), method(it, stored(it), null), it.fileHash in leftOut) }.sortedBy(sort).firstOrNull()
            return visible.find { it.id == first?.id }
        }
    }

    fun FolderData.toState(
        progress: ExtractionProgress?,
        lastRun: ExtractionProgress?,
        ui: ExtractionUi,
        details: Details,
        checkedAll: Set<Long>,
    ): ExtractionState {
        val preview = details.preview
        val text = details.text
        // Each queued content's place, 1 = next: looked up for every file, and the queue can hold as many.
        val queued = HashMap<FileHash, Int>().apply { progress?.queued?.forEachIndexed { i, sha -> putIfAbsent(sha, i + 1) } }
        val statusOf = files.associate { it.id to status(it, stored(it), progress, queued) }
        val rows = files.filter { passes(it, ui.filter, leftOut) }
            .map { it.toRow(statusOf.getValue(it.id), method(it, stored(it), progress), it.fileHash in leftOut) }
            .sortedBy(ui.sort)
        val chosen = pick(ui.filter, ui.selectedId, ui.sort)
        val selectedRow = chosen?.let { c -> rows.find { it.id == c.id } }
        val shown = files.filter { passes(it, ui.filter, leftOut) }
        val supported = shown.filter { it.fileHash !in leftOut && extraction.supports(it.type, it.extension) }
        val extracted = supported.filter { stored(it)?.let { s -> !needsOcr(s) } == true }
        val known = files.mapTo(HashSet()) { it.id }
        val checkedIds = checkedAll.filterTo(HashSet()) { it in known }
        val checkedFiles = files.filter { it.id in checkedIds }
        val checkedSupported = checkedFiles.filter { it.fileHash !in leftOut && extraction.supports(it.type, it.extension) }
        val byCategory = files.groupingBy { category(it.type, it.extension, it.extensionMismatch) }.eachCount()
        val built = ExtractionState(
            folderPath = displayPath(folder.path),
            fileCount = files.size,
            categories = listOf(CategoryCount(FileFilter.All, "All files", files.size)) +
                FileCategory.entries.map { CategoryCount(FileFilter.Category(it), it.label, byCategory[it] ?: 0) },
            mismatchCount = files.count { it.extensionMismatch },
            leftOutCount = files.count { it.fileHash in leftOut },
            filter = ui.filter,
            sort = ui.sort,
            rows = rows,
            detail = selectedRow?.let { row ->
                ContentDetail(
                    row = row,
                    path = displayPath(folder.path.trimEnd('/', '\\') + "/" + row.relPath),
                    mimeType = mimeType(row.type, row.extension, row.extensionMismatch),
                    detectedBy = detectedBy(row.type),
                    modifiedLabel = labels.fullDateTime(row.modifiedAt),
                    preview = preview?.takeIf { it.fileId == row.id }?.value ?: Thumbnail.Loading,
                    text = if (row.status.let { (it is ContentStatus.Extracted && it.chars > 0) || (it is ContentStatus.NeedsOcr && it.chars > 0) }) {
                        text?.takeIf { it.fileId == row.id }?.value ?: DetailText.Loading
                    } else {
                        null
                    },
                    openError = ui.openError?.takeIf { it.first == row.id }?.second,
                )
            },
            panel = ExtractionPanel(
                totalFiles = shown.size,
                supportedFiles = supported.size,
                extractedFiles = extracted.size,
                pendingFiles = (supported - extracted.toSet()).count { statusOf.getValue(it.id).let { s -> s is ContentStatus.Queued || s == ContentStatus.Extracting } },
                filterLabel = when (val f = ui.filter) {
                    FileFilter.All -> null
                    FileFilter.Mismatches -> "Extension mismatch"
                    FileFilter.LeftOut -> "Left out"
                    is FileFilter.Category -> f.category.label
                },
                supportedTypes = supportedTypesLabel(extraction.fileTypes),
                run = progress?.takeIf { it.folderId == folder.id }?.let { p ->
                    val finished = p.done + p.skipped
                    RunProgress(
                        position = (finished + 1).coerceAtMost(p.total),
                        total = p.total,
                        fraction = if (p.total == 0) 0f else finished.toFloat() / p.total,
                        currentFile = p.currentFile?.let { "$folderName/$it" },
                        nextFile = p.queued.firstOrNull()?.let { next -> files.find { it.fileHash == next }?.name },
                        currentId = rows.find { it.status == ContentStatus.Extracting }?.id,
                    )
                },
                problem = lastRun?.takeIf { it.folderId == folder.id && it.skipped > 0 }?.problem,
                checkedFiles = checkedIds.size,
                checkedSupported = checkedSupported.size,
                checkedRemaining = checkedSupported.count { stored(it)?.let { s -> !needsOcr(s) } != true },
                checkedLarge = checkedSupported.count { it.size > LARGE_FILE_BYTES },
            ),
            checkedIds = checkedIds,
            checkedOutside = checkedIds.size - rows.count { it.id in checkedIds },
            selectMenu = selectMenu(rows.filter { !it.leftOut }),
        )
        val detail = built.detail
        return if (ui.quickLook && detail != null) built.copy(quickLook = quickLook(rows, detail, ui, details)) else built
    }

    private fun status(file: ScannedFile, stored: ExtractionStatus?, progress: ExtractionProgress?, queued: Map<FileHash, Int> = emptyMap()): ContentStatus {
        val sha = file.fileHash
        return when {
            !extraction.couldRead(file.type, file.extension) -> ContentStatus.NotSupported
            progress != null && progress.currentFileHash == sha -> ContentStatus.Extracting
            sha != null && sha in queued -> ContentStatus.Queued(queued.getValue(sha))
            // Text read before its extractor was turned off stays.
            stored == null && !extraction.supports(file.type, file.extension) -> ContentStatus.TurnedOff
            stored == null -> ContentStatus.NotExtracted
            stored.error != null -> ContentStatus.Unreadable(stored.error!!)
            needsOcr(stored) -> ContentStatus.NeedsOcr(stored.ocrPages.size, stored.pageCount, stored.chars)
            else -> ContentStatus.Extracted(stored.chars, stored.pageCount)
        }
    }

    /** Pages are marked and an OCR step exists to read them (its result would be [stored] otherwise). */
    private fun needsOcr(stored: ExtractionStatus) = stored.ocrPages.isNotEmpty() && extraction.followUpFor(stored.method) != null

    /** The step reading the file now, else how its stored result was read, else how it would be. */
    private fun method(file: ScannedFile, stored: ExtractionStatus?, progress: ExtractionProgress?): ExtractionMethod? {
        return progress?.currentMethod?.takeIf { progress.currentFileHash != null && progress.currentFileHash == file.fileHash }
            ?: stored?.method
            ?: extraction.methodsFor(file.type, file.extension).firstOrNull()
    }

    private fun ScannedFile.toRow(status: ContentStatus, method: ExtractionMethod?, leftOut: Boolean) = ContentRow(
        id = id,
        name = name,
        relPath = relPath,
        type = type,
        extension = extension,
        extensionMismatch = extensionMismatch,
        fileHash = fileHash!!,
        size = size,
        modifiedAt = modifiedAt,
        modifiedLabel = labels.dateTime(modifiedAt),
        kind = kind(type, extension, extensionMismatch),
        status = status,
        method = method,
        leftOut = leftOut,
    )

    /**
     * A PDF shows its pages and an image itself, unless T asked for the text; any other file, and a
     * PDF that can't be read, its extracted text (a text file not extracted yet: its start).
     */
    fun quickLook(rows: List<ContentRow>, detail: ContentDetail, ui: ExtractionUi, details: Details): QuickLook {
        val row = detail.row
        val original: QuickLookContent? = when {
            row.type == FileType.PDF -> {
                val read = details.pdf?.takeIf { it.fileId == row.id }
                when {
                    read == null -> QuickLookContent.Loading
                    read.value == null -> null
                    else -> QuickLookContent.Pdf(
                        read.value.mapIndexed { i, page -> QuickLookPage(page.width / page.height.coerceAtLeast(1f), details.images.of(row.id.toString())[i], marks = emptyList()) },
                    )
                }
            }
            detail.preview is Thumbnail.Image -> QuickLookContent.Image(detail.preview.bitmap)
            row.kind == FileKind.IMAGE && detail.preview is Thumbnail.Loading -> QuickLookContent.Loading
            else -> null
        }
        val text: QuickLookContent = when (val t = detail.text) {
            is DetailText.Loaded -> QuickLookContent.Page(t.text.split('\n').map { QuickLookLine(it) }, truncated = t.cutForDisplay)
            DetailText.Loading -> QuickLookContent.Loading
            is DetailText.Failed -> QuickLookContent.None
            null -> (detail.preview as? Thumbnail.Text)?.let { p -> QuickLookContent.Page(p.text.split('\n').map { QuickLookLine(it) }, truncated = true) }
                ?: QuickLookContent.None
        }
        // Only a file with extracted text has a text to switch to.
        val switchable = original != null && detail.text != null
        val showingText = original == null || (switchable && ui.quickLookText)
        return QuickLook(
            name = row.name,
            position = rows.indexOfFirst { it.id == row.id } + 1,
            count = rows.size,
            content = if (showingText) text else original,
            switchable = switchable,
            showingText = showingText,
        )
    }
}

/** A folder's files with what is stored for them, as [ExtractionStates] reads them. */
internal typealias ExtractionFolder = ExtractionStates.FolderData

internal val ScannedFile.type: FileType get() = detectedType ?: FileType.UNKNOWN

internal data class ExtractionUi(
    val filter: FileFilter = FileFilter.All,
    val sort: Sort<ContentSortColumn>? = null,
    /** Null: the first row of the filter. */
    val selectedId: Long? = null,
    /** File id and why opening it failed. */
    val openError: Pair<Long, String>? = null,
    /** The row last checked or unchecked: Shift-click checks from there. */
    val anchorId: Long? = null,
    /** The large preview over the table is open (Space). */
    val quickLook: Boolean = false,
    /** It shows the extracted text rather than the file itself (T). */
    val quickLookText: Boolean = false,
)

internal class Loaded<T>(val fileId: Long, val value: T)

/** What is read from the selected file: its preview, its text, and for the quick look its PDF pages. */
internal class Details(
    val preview: Loaded<Thumbnail>?,
    val text: Loaded<DetailText>?,
    val pdf: Loaded<List<PdfPage>?>?,
    val images: QuickLookPages.Rendered,
)

internal fun passes(file: ScannedFile, filter: FileFilter, leftOut: Set<FileHash>): Boolean = when (filter) {
    FileFilter.All -> true
    FileFilter.LeftOut -> file.fileHash in leftOut
    FileFilter.Mismatches -> file.extensionMismatch
    is FileFilter.Category -> category(file.type, file.extension, file.extensionMismatch) == filter.category
}

/** [this] ordered by [sort]; ties keep the name order. Without a sort the order is left as it is. */
internal fun List<ContentRow>.sortedBy(sort: Sort<ContentSortColumn>?): List<ContentRow> {
    if (sort == null) return this
    val byName = compareBy<ContentRow, String>(String.CASE_INSENSITIVE_ORDER) { it.relPath }
    val column: Comparator<ContentRow> = when (sort.column) {
        ContentSortColumn.Name -> byName
        ContentSortColumn.Content -> compareBy { statusRank(it.status) }
        ContentSortColumn.DetectedAs -> compareBy(String.CASE_INSENSITIVE_ORDER) { "${it.kind.label} ${it.extension}" }
        ContentSortColumn.Size -> compareBy { it.size }
        ContentSortColumn.Modified -> compareBy { it.modifiedAt }
    }
    return sortedWith((if (sort.descending) column.reversed() else column).thenComparing(byName))
}

internal fun statusRank(status: ContentStatus): Int = when (status) {
    ContentStatus.NotSupported -> 0
    ContentStatus.TurnedOff -> 1
    ContentStatus.NotExtracted -> 2
    is ContentStatus.Queued -> 3
    ContentStatus.Extracting -> 4
    is ContentStatus.NeedsOcr -> 5
    is ContentStatus.Extracted -> 6
    is ContentStatus.Unreadable -> 7
}
