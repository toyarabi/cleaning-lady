package cleaninglady.core.filesystem

/**
 * A PDF's pages for a large preview: each page's size and text layer with where every character is,
 * and a page rendered to an image.
 */
interface PdfPages {
    /**
     * Every page of the PDF, first page first. A page without a text layer (a scan) has no text.
     * @throws Exception when the file cannot be read (missing, damaged, password-protected).
     */
    suspend fun read(root: String, relPath: String): List<PdfPage>

    /**
     * Page [index] (0-based) rendered [widthPx] pixels wide, as PNG.
     * @throws Exception when the file cannot be read.
     */
    suspend fun render(root: String, relPath: String, index: Int, widthPx: Int): ByteArray
}

/**
 * A page as shown ([width] × [height] in points, turned as the page says). [boxes] has an entry per
 * character of [text]: where it is written, or null for a space or line break the reader put in.
 */
data class PdfPage(val width: Float, val height: Float, val text: String, val boxes: List<TextBox?>)

/** A rectangle on a page in points from its top-left corner. */
data class TextBox(val left: Float, val top: Float, val right: Float, val bottom: Float)
