package cleaninglady.feature.extraction

import cleaninglady.core.model.value.FileHash
import cleaninglady.core.model.FileKind
import cleaninglady.core.model.CheckAction
import cleaninglady.core.designsystem.component.QuickLook
import cleaninglady.core.designsystem.component.SelectMenuGroup
import cleaninglady.core.designsystem.component.Sort
import cleaninglady.core.designsystem.component.Thumbnail
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.FileType

/**
 * Content Extraction screen (design screen 3): the selected folder's files by detected type, what
 * extraction read from each, and the extraction queue. Only supported types can be extracted.
 */
data class ExtractionState(
    /** For display. Null when no folder is selected; the app keeps the tab unavailable then. */
    val folderPath: String? = null,
    /** Every readable file of the folder, for the tab's count. */
    val fileCount: Int = 0,
    /** One entry per [FileCategory], in order, with its count; "All files" comes first. */
    val categories: List<CategoryCount> = emptyList(),
    val mismatchCount: Int = 0,
    /** Files left out of every step. */
    val leftOutCount: Int = 0,
    val filter: FileFilter = FileFilter.All,
    /** The column the table is sorted by; null shows the folder's own order. */
    val sort: Sort<ContentSortColumn>? = null,
    /** The files that pass [filter], in [sort] order. */
    val rows: List<ContentRow> = emptyList(),
    /** The selected file; the first row when nothing else was chosen. Null without rows. */
    val detail: ContentDetail? = null,
    val panel: ExtractionPanel = ExtractionPanel(),
    /** The selected file large over the table (Space); null when closed. */
    val quickLook: QuickLook? = null,
    /** Ids of the files checked in this folder, also those the filter hides. */
    val checkedIds: Set<Long> = emptySet(),
    /** Checked files the filter doesn't show. */
    val checkedOutside: Int = 0,
    /** The "Select…" menu, counted over the files the filter shows. */
    val selectMenu: List<SelectMenuGroup> = emptyList(),
)

sealed interface FileFilter {
    data object All : FileFilter
    data class Category(val category: FileCategory) : FileFilter
    data object Mismatches : FileFilter

    /** Files the user left out. */
    data object LeftOut : FileFilter
}

enum class ContentSortColumn { Name, Content, DetectedAs, Size, Modified }

data class CategoryCount(val filter: FileFilter, val label: String, val count: Int)

data class ContentRow(
    val id: Long,
    val name: String,
    /** Relative to the folder, `/`-separated. */
    val relPath: String,
    val type: FileType,
    /** Lowercase, without the dot. */
    val extension: String,
    val extensionMismatch: Boolean,
    val fileHash: FileHash,
    val size: Long,
    val modifiedAt: Long,
    /** "09-02 14:12". */
    val modifiedLabel: String,
    val kind: FileKind,
    val status: ContentStatus,
    /** How its content is (being) read; null when no extractor reads its type. */
    val method: ExtractionMethod? = null,
    /** Left out of every step: dimmed, can't be checked, skipped by extraction. */
    val leftOut: Boolean = false,
)

/** Where a file stands with content extraction. */
sealed interface ContentStatus {
    /** No extractor reads this type (yet): no Extract button. */
    data object NotSupported : ContentStatus

    /** An extractor reads this type, but it is turned off in Settings: no Extract button. */
    data object TurnedOff : ContentStatus
    data object NotExtracted : ContentStatus
    /** Waiting its turn: [position] 1 is read next. */
    data class Queued(val position: Int) : ContentStatus
    data object Extracting : ContentStatus

    /** Read; [chars] is 0 when the file has no text (a blank PDF). */
    data class Extracted(val chars: Long, val pageCount: Int?) : ContentStatus

    /**
     * A PDF's text layer was read, but [pages] of its [pageCount] pages have no readable text (a
     * scan, or fonts without a character map); the OCR step hasn't read them yet. [chars]: what
     * the text layer gave.
     */
    data class NeedsOcr(val pages: Int, val pageCount: Int?, val chars: Long) : ContentStatus

    /** The content can't be read: "Password-protected". */
    data class Unreadable(val reason: String) : ContentStatus

    /** Extraction has run for it; Re-run is offered. */
    val done: Boolean get() = this is Extracted || this is Unreadable
}

data class ContentDetail(
    val row: ContentRow,
    /** Full path as shown to the user: "~/Documents/Inbox/bank/statement.pdf". */
    val path: String,
    val mimeType: String,
    /** "Magic bytes · 25 50 44 46 (%PDF)". */
    val detectedBy: String,
    /** "2026-09-02 14:12". */
    val modifiedLabel: String,
    val preview: Thumbnail,
    /** The extracted text, when [ContentRow.status] is [ContentStatus.Extracted] or [ContentStatus.NeedsOcr] with text. */
    val text: DetailText? = null,
    /** Why "Open" or "Show in folder" didn't work; cleared when another file is selected. */
    val openError: String? = null,
)

sealed interface DetailText {
    data object Loading : DetailText

    data class Loaded(
        /** Up to the display limit; [cutForDisplay] when the stored text is longer. */
        val text: String,
        /** The whole stored text, for "Copy text". */
        val fullText: String,
        val method: ExtractionMethod,
        val truncated: Boolean,
        val cutForDisplay: Boolean,
    ) : DetailText

    data class Failed(val message: String) : DetailText
}

/** The extraction card. Counts and the buttons cover only the files the selected filter shows. */
data class ExtractionPanel(
    /** Readable files the filter shows. */
    val totalFiles: Int = 0,
    /** Of those, files of a type extraction reads. */
    val supportedFiles: Int = 0,
    /** Supported files whose content was extracted (with or without text, or found unreadable); not ones that need OCR. */
    val extractedFiles: Int = 0,
    /** Supported files not extracted yet that are being read or wait in the queue: the ring's second arc. */
    val pendingFiles: Int = 0,
    /** The filter's name ("Images", "Extension mismatch"); null for "All files". */
    val filterLabel: String? = null,
    /** "PDF". */
    val supportedTypes: String = "",
    /** Set while extraction runs. */
    val run: RunProgress? = null,
    /** Why files of this folder were skipped in the current or last run: "Ollama isn’t running at …". */
    val problem: String? = null,
    /** Files checked in this folder (all of them, whatever the filter shows). */
    val checkedFiles: Int = 0,
    /** Of those, files of a type extraction reads. */
    val checkedSupported: Int = 0,
    /** Of those, files without a result yet. */
    val checkedRemaining: Int = 0,
    /** Of those, large PDFs and images whose OCR takes long: "3 are large". */
    val checkedLarge: Int = 0,
) {
    val remainingFiles: Int get() = supportedFiles - extractedFiles
}

data class RunProgress(
    /** 1-based number of the content being read, "Extracting 2 of 5". */
    val position: Int,
    val total: Int,
    val fraction: Float,
    /** Folder name plus relative path of the file being read, null between files. */
    val currentFile: String?,
    /** Name of the file read after it, when one of this folder's waits in the queue. */
    val nextFile: String? = null,
    /** The row of the file being read, when the filter shows it: "Jump to current" scrolls to it. */
    val currentId: Long? = null,
)

sealed interface ExtractionAction {
    /** Navigation into the screen, e.g. the dashboard's mismatch "Review →"; with [fileId] that file is selected. */
    data class Open(val filter: FileFilter = FileFilter.All, val fileId: Long? = null) : ExtractionAction
    data class SelectFile(val fileId: Long) : ExtractionAction

    /** A column header: sorts by it ascending, then descending, then back to the folder's order. */
    data class SortBy(val column: ContentSortColumn) : ExtractionAction

    /** ↑ / ↓ in the table. */
    data object SelectPrevious : ExtractionAction
    data object SelectNext : ExtractionAction

    /** The row's Extract button and the detail panel's "Extract content": queues this file. */
    data class Extract(val fileId: Long) : ExtractionAction

    /** The detail panel's "Re-run": reads the file again, replacing what was stored. */
    data class ExtractAgain(val fileId: Long) : ExtractionAction

    /** "Start extraction" / "Extract remaining N": every supported file the filter shows without a result yet, and OCR of marked PDFs. */
    data object ExtractAll : ExtractionAction

    /** "Re-run extraction": every supported file the filter shows, again. */
    data object ExtractAllAgain : ExtractionAction
    data object Stop : ExtractionAction

    /** L and a row's "Include again": leaves the file out of every step, or takes it back in. */
    data class ToggleLeftOut(val fileId: Long) : ExtractionAction

    /** The selection bar's "Leave out": every checked file. */
    data object LeaveOutChecked : ExtractionAction

    /** Checkboxes, Shift-ranges, Select… and their keys: the same on both screens' lists. */
    data class Check(val action: CheckAction<Long>) : ExtractionAction

    data object OpenFile : ExtractionAction
    data object ShowInFolder : ExtractionAction

    /** Space: opens or closes the quick look on the selected file. */
    data object ToggleQuickLook : ExtractionAction

    /** Esc, the close button or a click beside the quick look. */
    data object CloseQuickLook : ExtractionAction

    /** T: the quick look shows the extracted text instead of the file, or back. */
    data object ToggleQuickLookText : ExtractionAction

    /** The quick look needs PDF page [index] (0-based) rendered: it came into view. */
    data class ShowQuickLookPage(val index: Int) : ExtractionAction
}
