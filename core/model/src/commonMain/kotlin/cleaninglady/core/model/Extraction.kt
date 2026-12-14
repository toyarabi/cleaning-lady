package cleaninglady.core.model

import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.flow.Flow

/**
 * How a file's text was read. Each method is its own mechanism with its own stored result, so
 * two methods can be compared on the same file.
 */
enum class ExtractionMethod(val label: String) {
    /** The text a PDF already contains (not OCR): exact, fast, empty for scanned pages. */
    PDF_TEXT_LAYER("PDF text layer"),

    /** Text recognition (OCR) of an image by the GLM-OCR model in Ollama: slow, may misread. */
    GLM_OCR("GLM-OCR"),

    /**
     * A PDF whose text layer check marked pages for OCR: those pages rendered and read by GLM-OCR,
     * the others from the text layer, in page order. Runs only after [PDF_TEXT_LAYER] marked pages.
     */
    PDF_OCR("PDF text layer + GLM-OCR"),

    /** A text file read as it is (TXT, CSV, Markdown, HTML, source code…), its encoding guessed. */
    PLAIN_TEXT("Plain text"),

    /** Word, Excel, PowerPoint, Outlook, OpenDocument and RTF documents read by Apache Tika. */
    OFFICE_DOCUMENT("Office document"),
}

/**
 * The text one [method] read from the content with hash [fileHash]. Stored by hash, so copies of a
 * file share it and it survives a move or rename. Times are epoch millis.
 */
data class ExtractedText(
    val fileHash: FileHash,
    val method: ExtractionMethod,
    /** "" when the file has no text, e.g. a scanned PDF, or when [error] is set. */
    val text: String,
    val pageCount: Int?,
    /** The text was cut at the extractor's limit. */
    val truncated: Boolean,
    /** Why the content could not be read (password-protected, damaged), null when it was. */
    val error: String?,
    val extractedAt: Long,
    /**
     * 1-based pages whose text this method couldn't read and that need OCR (a scan, or fonts
     * without a character map). Empty when every page was read.
     */
    val ocrPages: List<Int> = emptyList(),
)

/** A file whose content has no text for a method yet. Only one file per hash is listed. */
data class ExtractionTarget(
    val fileHash: FileHash,
    val relPath: String,
    /** As the scan saw it; a file that changed since is left for the next scan. */
    val size: Long,
    val modifiedAt: Long,
)

/**
 * One extraction run: every content queued while it lasts. A request made during a run adds to
 * [total]; the run ends when the queue is empty or it is stopped.
 */
data class ExtractionProgress(
    /** The folder of the content being read, or of the first one queued. */
    val folderId: Long,
    /** Distinct contents in this run. */
    override val total: Int,
    override val done: Int = 0,
    /** Files that couldn't be read now (moved, changed, permission); tried again next run. */
    override val skipped: Int = 0,
    /** Hash of the content being read, null between files. */
    val currentFileHash: FileHash? = null,
    /** How it is being read, null between files. */
    val currentMethod: ExtractionMethod? = null,
    /** Relative path being read, null between files. */
    val currentFile: String? = null,
    /** Hashes waiting their turn, in order. */
    val queued: List<FileHash> = emptyList(),
    /** Why the last skipped file couldn't be read, e.g. "Ollama isn't running at …". */
    val problem: String? = null,
) : QueueProgress

/** What is stored for one content and method, without the text itself. */
data class ExtractionStatus(
    val fileHash: FileHash,
    val method: ExtractionMethod,
    /** Length of the stored text; 0 when there was none or [error] is set. */
    val chars: Long,
    val pageCount: Int?,
    val error: String?,
    /** See [ExtractedText.ocrPages]. */
    val ocrPages: List<Int> = emptyList(),
)

/** Storage port for extracted text. Blocking I/O: call it off the main thread. */
interface ExtractionRepository {
    /** One file per content in [folderId] of one of [types] that has no text for [method] yet, by path. */
    fun pending(folderId: Long, types: Set<FileType>, method: ExtractionMethod): List<ExtractionTarget>

    /** One file per content in [folderId] of one of [types], with or without text, by path. */
    fun targets(folderId: Long, types: Set<FileType>): List<ExtractionTarget>

    /**
     * One file per content in [folderId] of one of [types] whose [markedBy] result marked pages for
     * OCR and that has no text for [method] yet, by path.
     */
    fun pendingOcr(folderId: Long, types: Set<FileType>, markedBy: ExtractionMethod, method: ExtractionMethod): List<ExtractionTarget>

    /** Inserts or replaces the text for its hash and method. */
    fun save(text: ExtractedText)
    fun find(fileHash: FileHash, method: ExtractionMethod): ExtractedText?

    /** What is stored for the contents of [folderId]'s files; emits again whenever it changes. */
    fun observeStatuses(folderId: Long): Flow<List<ExtractionStatus>>
}
