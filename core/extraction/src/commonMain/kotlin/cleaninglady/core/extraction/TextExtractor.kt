package cleaninglady.core.extraction

import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.FileType

/**
 * One way of reading a file's text ([method]), for files whose detected type is in [fileTypes]
 * (and, when [extensions] is set, whose extension is one of them).
 * Each mechanism is its own implementation; [ExtractionService] runs every one it is given.
 */
interface TextExtractor {
    val method: ExtractionMethod
    val fileTypes: Set<FileType>

    /**
     * Null: every file of [fileTypes]. Otherwise only files with one of these lowercase extensions,
     * for containers the scan can't tell apart (an OLE2 or ZIP file is an Office document, or an
     * installer, JAR, archive…).
     */
    val extensions: Set<String>? get() = null

    /**
     * Set for an OCR step that only reads what another method's result marked
     * ([TextExtraction.Text.ocrPages]): it runs after that method, for those contents only.
     */
    val followUpOf: ExtractionMethod? get() = null

    /**
     * Reads the text of [target] inside [root]. What the content itself doesn't allow (password,
     * damaged file) comes back as [TextExtraction.Unreadable] and is stored.
     * @throws FileChangedException when the file isn't the one the scan saw any more.
     * @throws Exception when the file can't be read right now (gone, permission): nothing is stored.
     */
    suspend fun extract(root: String, target: ExtractionTarget): TextExtraction
}

/** Whether [this] reads a file of [type] with [extension] (lowercase, "" for none). */
fun TextExtractor.reads(type: FileType, extension: String): Boolean =
    type in fileTypes && extensions.let { it == null || extension in it }

sealed interface TextExtraction {
    /**
     * [text] is "" when there is none, e.g. a scanned PDF without a text layer. [ocrPages]: 1-based
     * pages this method couldn't read that an OCR step ([TextExtractor.followUpOf]) should.
     */
    data class Text(
        val text: String,
        val pageCount: Int?,
        val truncated: Boolean,
        val ocrPages: List<Int> = emptyList(),
    ) : TextExtraction

    /** Why the file has no text, by [kind]; [detail] completes some ("Not an Office document (image/png)"). */
    data class Unreadable(val kind: UnreadableKind, val pageCount: Int? = null, val detail: String? = null) : TextExtraction {
        /** What the screens show and the database keeps. */
        val reason: String
            get() = when (kind) {
                UnreadableKind.PASSWORD_PROTECTED -> "Password-protected"
                UnreadableKind.DAMAGED_PDF -> "Damaged or not a valid PDF"
                UnreadableKind.DAMAGED_OFFICE -> "Damaged or not a valid Office document"
                UnreadableKind.NOT_OFFICE -> "Not an Office document" + (detail?.let { " ($it)" } ?: "")
                UnreadableKind.NOT_AN_IMAGE -> "Not an image the app can read, or larger than 100 MB"
            }
    }
}

/** Why an extractor found a file unreadable: the extractors say what happened, [TextExtraction.Unreadable.reason] says it. */
enum class UnreadableKind {
    PASSWORD_PROTECTED,
    DAMAGED_PDF,
    DAMAGED_OFFICE,

    /** Named as an Office document, but its content is another type. */
    NOT_OFFICE,
    NOT_AN_IMAGE,
}

/** The file's size or modified time differ from the scan's: its hash may be stale. */
class FileChangedException(relPath: String) : Exception("$relPath changed since the last scan")
