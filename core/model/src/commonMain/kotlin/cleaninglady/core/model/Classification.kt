package cleaninglady.core.model

import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

/**
 * What kind of document a file is: one of [entries], the types of the document types file (see
 * [DocumentTypes]), so the list is the user's, not the app's. Stored by [name], so the order can change.
 * Three are built in, the app treats them on its own: [UNCLASSIFIED], [PHOTO] and [EBOOK].
 */
class DocumentType(val name: String) {
    /** As shown, from the types file; a type it doesn't have (any more) shows its name. */
    val label: String get() = DocumentTypes.current.definition(this)?.label ?: name

    override fun equals(other: Any?): Boolean = other is DocumentType && other.name == name
    override fun hashCode(): Int = name.hashCode()
    override fun toString(): String = name

    companion object {
        /** Anything that fits no other type. */
        val UNCLASSIFIED = DocumentType("UNCLASSIFIED")

        /**
         * A picture that isn't a document: an image file (never a PDF) whose OCR found no text, or
         * that the model calls a photo from the little text it has. Dated by its EXIF.
         */
        val PHOTO = DocumentType("PHOTO")

        /** Books; an EPUB or MOBI file is one without asking the model. */
        val EBOOK = DocumentType("EBOOK")

        /** The types the app itself relies on, last in [entries] in this order. */
        val BUILT_IN: List<DocumentType> = listOf(UNCLASSIFIED, PHOTO, EBOOK)

        /**
         * The types in use, in the types file's order, then [BUILT_IN]: the keyboard order on the
         * Classification screen (1-9, then 0, then P for Photo, E for Ebook).
         */
        val entries: List<DocumentType> get() = DocumentTypes.current.types
    }
}

/** A date written in a document's text, with the text around it. */
data class FoundDate(
    val date: LocalDate,
    /** The line it was found on, shortened around the date, e.g. "Data wystawienia: 04.03.2026". */
    val context: String,
)

/**
 * What is stored for one content (by hash, so copies share it): the model's answer and the user's
 * review. The model's part is replaced when it runs again; the user's part stays.
 */
/** Where a [DocumentClassification] came from. */
enum class ClassificationOrigin {
    /** The model read the document's text. */
    MODEL,

    /** An image whose OCR found no text: a photo, without asking the model. */
    PHOTO_WITHOUT_TEXT,

    /** An ebook told by its magic bytes. */
    FILE_FORMAT,

    /** No text to read: the user picked the type. */
    BY_HAND,
}

data class DocumentClassification(
    val fileHash: FileHash,
    /** The model's type. */
    val type: DocumentType,
    /** 0..1, how sure the model was of [type]; null when Ollama sent no probabilities. */
    val confidence: Double?,
    /** The model's one-sentence reason. */
    val reason: String,
    /** The model's pick among [dates], null when none fits. */
    val date: LocalDate?,
    /** Dates found in the text, in order. */
    val dates: List<FoundDate>,
    /** The Ollama model that answered. */
    val model: String,
    /** Which extracted text it read; null when it was told by the file format alone (an ebook file). */
    val sourceMethod: ExtractionMethod?,
    /** Only the start and end of a long text were sent. */
    val trimmed: Boolean,
    /** The prompt filled the model's context: the start of the text may have been lost. */
    val overflow: Boolean,
    /** Epoch millis. */
    val classifiedAt: Long,
    /** The user's type, null when they kept the model's. */
    val userType: DocumentType? = null,
    /** The user's date, null when they kept the model's. */
    val userDate: LocalDate? = null,
    /** The user confirmed or corrected it. */
    val reviewed: Boolean = false,
    /** Who found [type]: the model, or the app without it. */
    val origin: ClassificationOrigin = ClassificationOrigin.MODEL,
) {
    val finalType: DocumentType get() = userType ?: type
    val finalDate: LocalDate? get() = userDate ?: date
    val corrected: Boolean get() = (userType != null && userType != type) || (userDate != null && userDate != date)

    /** Unsure (or cut) and nobody has looked at it yet. */
    val needsReview: Boolean get() = !reviewed && ((confidence ?: 0.0) < REVIEW_BELOW || overflow)

    companion object {
        /** Below this confidence a document needs review (the design's rule). */
        const val REVIEW_BELOW = 0.7
    }
}

/** A file whose content has extracted text to classify, or is an ebook. Only one file per hash is listed. */
data class ClassificationTarget(val fileHash: FileHash, val relPath: String, val fileType: FileType? = null)

/** Storage port for classifications. Blocking I/O: call it off the main thread. */
interface ClassificationRepository {
    /** One file per content in [folderId] that has readable extracted text or is an ebook ([FileType.EPUB], [FileType.MOBI]), by path. */
    fun targets(folderId: Long): List<ClassificationTarget>

    /** Like [targets], only contents not classified yet. */
    fun pending(folderId: Long): List<ClassificationTarget>

    /**
     * Stores the model's part of [result]; the user's type, date and review of that hash stay, unless [startOver]:
     * then they are dropped in the same transaction, so a run stopped or failed before the answer leaves them as they were.
     */
    fun saveResult(result: DocumentClassification, startOver: Boolean = false)

    fun find(fileHash: FileHash): DocumentClassification?

    /** The classifications of [folderId]'s contents; emits again whenever they change. */
    fun observe(folderId: Long): Flow<List<DocumentClassification>>

    /** The user's type (null: back to the model's). Leaves [confirm] to the user: a correction isn't a review. */
    fun setUserType(fileHash: FileHash, type: DocumentType?)

    /** The user's date (null: back to the model's). Leaves [confirm] to the user, as [setUserType]. */
    fun setUserDate(fileHash: FileHash, date: LocalDate?)

    /** The user confirmed type and date as they are: the only way a document is reviewed. */
    fun confirm(fileHash: FileHash)
}

/**
 * One classification run: every content queued while it lasts. A request made during a run adds
 * to [total]; the run ends when the queue is empty or it is stopped.
 */
data class ClassificationProgress(
    /** The folder of the content being classified, or of the first one queued. */
    val folderId: Long,
    /** Distinct contents in this run. */
    override val total: Int,
    override val done: Int = 0,
    /** Contents that couldn't be classified now (no text any more, an unusable answer); tried again next run. */
    override val skipped: Int = 0,
    /** Hash of the content being classified, null between documents. */
    val currentFileHash: FileHash? = null,
    /** Relative path being classified, null between documents. */
    val currentFile: String? = null,
    /** Hashes waiting their turn, in order. */
    val queued: List<FileHash> = emptyList(),
    /** Why the last skipped document couldn't be classified. */
    val problem: String? = null,
    /** The model was found available in this run. */
    val modelChecked: Boolean = false,
) : QueueProgress
