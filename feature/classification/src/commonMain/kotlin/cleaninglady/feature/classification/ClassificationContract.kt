package cleaninglady.feature.classification

import cleaninglady.core.model.FileKind
import cleaninglady.core.model.CheckAction
import cleaninglady.core.model.DocumentClassification
import cleaninglady.core.designsystem.component.QuickLook
import cleaninglady.core.designsystem.component.SelectMenuGroup
import cleaninglady.core.designsystem.component.Sort
import cleaninglady.core.designsystem.component.Thumbnail
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FileType
import kotlinx.datetime.LocalDate
import cleaninglady.core.model.value.FileHash

/**
 * Classification screen (design screen 4): the selected folder's documents that have extracted
 * text, the type and date the model gave each, and the user's review of them.
 */
data class ClassificationState(
    /** Null when no folder is selected; the app keeps the tab unavailable then. */
    val folderPath: String? = null,
    /** Documents listed (one per content): those with extracted text, and those without it ([noTextCount]). */
    val documentCount: Int = 0,
    val classifiedCount: Int = 0,
    /** Classified documents that need review, for the sidebar and the top bar's count. */
    val reviewCount: Int = 0,
    /** Documents left out of every step. */
    val leftOutCount: Int = 0,
    /** Documents not classified yet that classification would take: not the left-out ones. */
    val remainingCount: Int = 0,
    /**
     * Documents the app could read but has no text for (not extracted, or it failed) and nobody has
     * typed yet, without the left-out ones: the model can't classify them, the user can by hand.
     */
    val noTextCount: Int = 0,
    val correctedCount: Int = 0,
    /** Classified documents not confirmed yet (also those that need review), without the left-out ones. */
    val toConfirmCount: Int = 0,
    /** Classified documents per type (by the final type), in [DocumentType] order. */
    val typeCounts: Map<DocumentType, Int> = emptyMap(),
    val filter: DocumentFilter = DocumentFilter.All,
    /** The column the list is sorted by; null shows the folder's own order. */
    val sort: Sort<DocumentColumn>? = null,
    /** The documents that pass [filter], in [sort] order. */
    val rows: List<DocumentRow> = emptyList(),
    /** The selected document; the first row when nothing else was chosen. Null without rows. */
    val detail: DocumentDetail? = null,
    /** Set while classification runs for this folder. */
    val run: RunProgress? = null,
    /** The card's ring: documents classification can take (not left out, with text or typed by hand). */
    val overall: OverallProgress = OverallProgress(),
    /** Why the last run of this folder failed ("Ollama isn’t running at …"), or why documents were skipped. */
    val problem: Problem? = null,
    /** The selected document shown over the list (Space); null when closed. */
    val quickLook: QuickLook? = null,
    /** "Re-run classification" asks first when it would drop corrections or confirmations; null when not asking. */
    val rerunConfirmation: RerunConfirmation? = null,
    /** Hashes of the documents checked in this folder, also those the filter hides. */
    val checkedFileHashes: Set<FileHash> = emptySet(),
    /** Checked documents the filter doesn't show. */
    val checkedOutside: Int = 0,
    /** Of the checked documents, those already classified. */
    val checkedClassified: Int = 0,
    /** The "Select…" menu, counted over the documents the filter shows. */
    val selectMenu: List<SelectMenuGroup> = emptyList(),
)

/** What "Re-run classification" drops: documents with the user's type or date, and confirmed ones. */
data class RerunConfirmation(val corrected: Int, val confirmed: Int)

enum class DocumentColumn { Name, Type, Size, Date, Confidence, Review }

sealed interface DocumentFilter {
    data object All : DocumentFilter
    data class Type(val type: DocumentType) : DocumentFilter
    data object NeedsReview : DocumentFilter

    /** Documents with text the model hasn't classified yet, without the left-out ones. */
    data object NotClassified : DocumentFilter
    data object Corrected : DocumentFilter

    /** Classified documents the user hasn't confirmed. */
    data object ToConfirm : DocumentFilter

    /** Documents without extracted text ([DocumentStatus.NoText]) and those typed by hand, without the left-out ones. */
    data object NoText : DocumentFilter

    /** Documents the user left out. */
    data object LeftOut : DocumentFilter
}

data class Problem(val message: String, val runFailed: Boolean)

data class DocumentRow(
    /** The content's hash: a row stands for one content, however many copies it has. */
    val fileHash: FileHash,
    val fileId: Long,
    val name: String,
    val relPath: String,
    val fileType: FileType,
    val extension: String,
    val extensionMismatch: Boolean,
    val size: Long,
    /** A document with text is a PDF or Office file (document), an image or a text file. */
    val kind: FileKind,
    val status: DocumentStatus,
    /** Left out of every step: dimmed, can't be checked, skipped by classification. */
    val leftOut: Boolean = false,
)

sealed interface DocumentStatus {
    data object NotClassified : DocumentStatus

    /**
     * No extracted text (not extracted yet, or it couldn't be read), so the model can't classify it;
     * the user picks its type by hand.
     */
    data object NoText : DocumentStatus
    /** Waiting its turn: [position] 1 is classified next. */
    data class Queued(val position: Int) : DocumentStatus
    data object Classifying : DocumentStatus

    data class Classified(
        /** The user's type if they changed it, else the model's. */
        val type: DocumentType,
        val modelType: DocumentType,
        /** 0..1; null when the model gave none. */
        val confidence: Double?,
        val date: LocalDate?,
        val modelDate: LocalDate?,
        val typeCorrected: Boolean,
        val dateCorrected: Boolean,
        val needsReview: Boolean,
        val reviewed: Boolean,
        /** The text didn't fit the model: its start may have been missed. */
        val overflow: Boolean,
        /**
         * Its type's folder (Settings → Classification) has a date in it, so it can't be confirmed without one;
         * otherwise the date isn't used and the date card is hidden.
         */
        val dateRequired: Boolean = true,
        /** An image without text, called a photo without asking the model. */
        val noText: Boolean = false,
        /** An ebook file (EPUB, MOBI, AZW), called an ebook by its format without asking the model. */
        val byFormat: Boolean = false,
        /** A document without extracted text that the user typed by hand: the model can't run on it. */
        val byHand: Boolean = false,
    ) : DocumentStatus {
        val corrected: Boolean get() = typeCorrected || dateCorrected
        val lowConfidence: Boolean get() = confidence == null || confidence < LOW_CONFIDENCE
    }
}

/** Below this the confidence is shown in orange and the document needs review: the model's own rule. */
const val LOW_CONFIDENCE = DocumentClassification.REVIEW_BELOW

data class DocumentDetail(
    val row: DocumentRow,
    val thumbnail: Thumbnail = Thumbnail.Loading,
    /** The model's one-sentence reason, when classified. */
    val reason: String? = null,
    /** Dates found in the text, in order. */
    val foundDates: List<FoundDateOption> = emptyList(),
    /**
     * "Goes to": the folder its type's template (Settings → Classification) gives with its date,
     * relative to the destination, ending in "/"; null when its type isn't sorted.
     */
    val destination: String? = null,
    /** What the date field shows: the user's typing, or the final date as YYYY-MM-DD. */
    val dateText: String = "",
    /** The date field holds something that isn't a date, or no date is set and its type needs one. */
    val dateInvalid: Boolean = false,
)

data class FoundDateOption(
    val date: LocalDate,
    /** The line it was found on. */
    val context: String,
    /** The model picked this one. */
    val modelPick: Boolean,
    /** It is the document's date now. */
    val chosen: Boolean,
    /** The text around [context], shown on hover; null until the text is read, or when not found in it. */
    val excerpt: DateExcerpt? = null,
)

/**
 * The lines around the line a date was found on ([line], number [lineNumber] of [lineCount], 1-based).
 * [moreBefore] / [moreAfter]: the text goes on past [before] / [after].
 */
data class DateExcerpt(
    val before: List<String>,
    val line: String,
    val after: List<String>,
    val moreBefore: Boolean,
    val moreAfter: Boolean,
    val lineNumber: Int,
    val lineCount: Int,
)

data class RunProgress(
    /** 1-based number of the document being classified: "Classifying 2 of 5". */
    val position: Int,
    val total: Int,
    val fraction: Float,
    /** Folder name plus relative path of the document being classified, null between documents. */
    val currentFile: String?,
    /** Name of the document classified after it, when one of this folder's waits in the queue. */
    val nextFile: String? = null,
    /** The row of the document being classified, when the filter shows it: "Jump to current" scrolls to it. */
    val current: FileHash? = null,
)

/** Of the documents classification can take: [done] classified, [pending] being classified or queued, of [total]. */
data class OverallProgress(val done: Int = 0, val pending: Int = 0, val total: Int = 0)

sealed interface ClassificationAction {
    /** Navigation into the screen (Cleaning's "Review"): the [filter], and the document [fileHash] selected when given. */
    data class Open(val filter: DocumentFilter = DocumentFilter.All, val fileHash: FileHash? = null) : ClassificationAction
    data class SelectDocument(val fileHash: FileHash) : ClassificationAction

    /** A column header: sorts by it ascending, then descending, then back to the folder's order. */
    data class SortBy(val column: DocumentColumn) : ClassificationAction

    /** ↑ / ↓. */
    data object SelectPrevious : ClassificationAction
    data object SelectNext : ClassificationAction

    /** "Classify documents" / "Classify remaining N": every document not classified yet. */
    data object ClassifyAll : ClassificationAction

    /**
     * "Re-run classification": every document again, back to the model's answers:
     * corrections and confirmations are dropped. Asks first ([ClassificationState.rerunConfirmation])
     * when there are any.
     */
    data object ClassifyAllAgain : ClassificationAction
    data object ConfirmRerun : ClassificationAction
    data object CancelRerun : ClassificationAction

    /**
     * The detail panel's "Classify document", or "Re-run this file" / R for a classified one, which
     * drops its corrections and review: the model's new answer shows, to be confirmed again.
     */
    data class Classify(val fileHash: FileHash) : ClassificationAction
    data object Stop : ClassificationAction

    /** L and a row's "Include again": leaves the document out of every step, or takes it back in. */
    data class ToggleLeftOut(val fileHash: FileHash) : ClassificationAction

    /** The selection bar's "Leave out": every checked document. */
    data object LeaveOutChecked : ClassificationAction

    /** Checkboxes, Shift-ranges, Select… and their keys: the same on both screens' lists. */
    data class Check(val action: CheckAction<FileHash>) : ClassificationAction

    /** A type button or its number key (1-9, 0), for the selected document. */
    data class PickType(val type: DocumentType) : ClassificationAction
    data object ResetType : ClassificationAction

    /** Typing in the date field. */
    data class EditDate(val text: String) : ClassificationAction

    /** Enter or Esc in the date field: it shows the stored date as YYYY-MM-DD again, whatever was typed. */
    data object DateTypingDone : ClassificationAction

    /** A date found in the text. */
    data class PickDate(val date: LocalDate) : ClassificationAction
    data object ResetDate : ClassificationAction

    /** "Confirm & next" or Enter: marks the selected document reviewed and moves to the next that needs it. */
    data object Confirm : ClassificationAction

    /** "View extracted text": opens the Content Extraction screen on this document. */
    data object ViewText : ClassificationAction

    /** Space: opens or closes the large preview of the selected document. */
    data object ToggleQuickLook : ClassificationAction

    /** Esc, the close button or a click beside the preview. */
    data object CloseQuickLook : ClassificationAction

    /** T: the quick look switches between the document itself and its text. */
    data object ToggleQuickLookText : ClassificationAction

    /** A PDF page of the quick look came into view: render it. */
    data class ShowQuickLookPage(val index: Int) : ClassificationAction
}

sealed interface ClassificationEffect {
    /** Show [fileId] on the Content Extraction screen. */
    data class ShowText(val fileId: Long) : ClassificationEffect
}
