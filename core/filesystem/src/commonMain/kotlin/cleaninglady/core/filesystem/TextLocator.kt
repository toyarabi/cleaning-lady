package cleaninglady.core.filesystem

/**
 * Finds where the text is on a picture of a page (an image file, a scanned PDF page): the found
 * dates are framed on it as they are on a PDF with a text layer. The extraction's OCR model
 * gives the text only, not where it is.
 */
interface TextLocator {
    /**
     * The text read from the encoded [image] (PNG, JPEG, …) with a box per character, as a [PdfPage]
     * whose width, height and boxes are in the image's pixels. [dpi]: the image's resolution when
     * known. Null when it can't be read, or no locator is installed.
     */
    suspend fun locate(image: ByteArray, dpi: Int? = null): PdfPage?
}
