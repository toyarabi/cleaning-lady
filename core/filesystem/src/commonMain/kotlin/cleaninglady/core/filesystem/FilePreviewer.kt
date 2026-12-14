package cleaninglady.core.filesystem

import cleaninglady.core.model.FileType

/** Reads what a quick look at a file shows: an image, a document's first page, or the start of a text. */
interface FilePreviewer {
    /**
     * [type] is the detected type, not the extension's.
     * @throws Exception when the file cannot be read (missing, permission, damaged).
     */
    suspend fun preview(root: String, relPath: String, type: FileType): FilePreview
}

sealed interface FilePreview {
    /** An encoded image the UI can decode as is (PNG, JPEG, GIF, WebP, BMP). */
    class Image(val encoded: ByteArray) : FilePreview

    /** A document's first page, rendered to PNG. */
    class Page(val png: ByteArray, val pageCount: Int) : FilePreview

    /** The start of a text file; [truncated] when the file goes on after it. */
    data class Text(val text: String, val truncated: Boolean) : FilePreview

    /** Nothing to show for this type, or the file is too large; [reason] says which. */
    data class Unsupported(val reason: String) : FilePreview
}
