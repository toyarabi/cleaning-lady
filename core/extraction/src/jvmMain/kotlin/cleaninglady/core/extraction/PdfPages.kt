package cleaninglady.core.extraction

import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import org.apache.pdfbox.util.Matrix
import org.apache.pdfbox.util.Vector
import java.awt.geom.Rectangle2D

/**
 * One page's text layer and whether it needs OCR instead.
 * @property text what the text layer gives, "" when nothing.
 */
internal class PdfPageText(val number: Int, val text: String, val check: PageCheck) {
    val needsOcr: Boolean get() = check.needsOcr
}

/**
 * What the text layer check measured on a page. A page needs OCR when something is on it that the
 * text layer doesn't give as readable text:
 * - glyphs are drawn but can't be turned into characters (fonts without a character map, as some
 *   generators write them), or the text is mostly junk characters, while the page isn't empty; or
 * - an image covers much of the page and there is little text (a scan, a photo of a document).
 *
 * A scan with a proper text layer ("searchable PDF") has plenty of text and is read as it is.
 * A page with only vector drawings, or blank, doesn't need OCR.
 */
internal data class PageCheck(
    /** Glyphs the page draws. */
    val glyphs: Int,
    /** Of those, glyphs without a character: the font has no map to Unicode. */
    val unmappedGlyphs: Int,
    /** Letters and digits in the page's text. */
    val readableChars: Int,
    /** Control characters, U+FFFD and private-use characters in the page's text. */
    val junkChars: Int,
    /** Share of the page (0..1) that images cover, overlaps counted once at most up to 1. */
    val imageCoverage: Double,
) {
    val textReadable: Boolean
        get() = readableChars >= MIN_READABLE_CHARS &&
            junkChars * 10 <= readableChars &&
            unmappedGlyphs * 5 <= glyphs

    val needsOcr: Boolean
        get() {
            val somethingUnreadable = unmappedGlyphs >= MIN_READABLE_CHARS || junkChars >= MIN_READABLE_CHARS || imageCoverage >= MIN_IMAGE_COVERAGE
            val mostlyPicture = imageCoverage >= PICTURE_COVERAGE && readableChars < PICTURE_MAX_CHARS
            return (!textReadable && somethingUnreadable) || mostlyPicture
        }

    /** For the log: "no characters for 812 of 812 glyphs", "images cover 97%, 0 letters". */
    val reason: String
        get() = when {
            unmappedGlyphs * 5 > glyphs && glyphs > 0 -> "no characters for $unmappedGlyphs of $glyphs glyphs"
            junkChars * 10 > readableChars && junkChars > 0 -> "$junkChars junk characters"
            else -> "images cover ${(imageCoverage * 100).toInt()}%, $readableChars letters"
        }

    companion object {
        /** Fewer letters and digits than this is no real text: a page number, a stamp. */
        const val MIN_READABLE_CHARS = 20

        /** An image this large with no readable text is worth reading. */
        const val MIN_IMAGE_COVERAGE = 0.05

        /** An image this large with less text than [PICTURE_MAX_CHARS] is a scan or a photo of a document. */
        const val PICTURE_COVERAGE = 0.4
        const val PICTURE_MAX_CHARS = 200
    }
}

/**
 * Reads [document]'s text layer page by page and checks each page ([PageCheck]). Blocking. Not
 * thread-safe: one instance per document read.
 */
internal class PdfPageReader {
    private val stripper = CheckingStripper()

    fun read(document: PDDocument, page: Int): PdfPageText {
        stripper.startPage = page
        stripper.endPage = page
        stripper.reset()
        val text = stripper.getText(document).replace("\r\n", "\n")
        var readable = 0
        var junk = 0
        for (c in text) {
            when {
                c.isLetterOrDigit() && !isPrivateUse(c) -> readable++
                c == '\n' || c == '\t' || c == '\r' || c == '\u000C' -> Unit
                c.isISOControl() || c == '�' || isPrivateUse(c) -> junk++
            }
        }
        val check = PageCheck(stripper.glyphs, stripper.glyphs - stripper.mapped, readable, junk, stripper.imageCoverage())
        return PdfPageText(page, text, check)
    }

    private fun isPrivateUse(c: Char) = c in ''..''

    /** Counts glyphs with and without characters, and where images are drawn, while stripping the text. */
    private class CheckingStripper : PDFTextStripper() {
        var glyphs = 0
        var mapped = 0
        private val images = mutableListOf<Rectangle2D>()

        fun reset() {
            glyphs = 0
            mapped = 0
            images.clear()
        }

        override fun showGlyph(textRenderingMatrix: Matrix, font: PDFont, code: Int, displacement: Vector) {
            glyphs++
            // The stripper drops a glyph it can't turn into a character before processTextPosition.
            super.showGlyph(textRenderingMatrix, font, code, displacement)
        }

        override fun processTextPosition(text: TextPosition) {
            mapped++
            super.processTextPosition(text)
        }

        // operands is null when PDFBox runs an operator itself (ShowTextLine calls Tj with none).
        override fun processOperator(operator: Operator, operands: MutableList<COSBase>?) {
            when (operator.name) {
                // An image XObject; forms are processed by the stripper and come back through here.
                "Do" -> {
                    val name = operands?.firstOrNull() as? COSName
                    val xObject = name?.let { runCatching { resources?.getXObject(it) }.getOrNull() }
                    if (xObject is PDImageXObject) images += imageBounds()
                }
                // An inline image.
                "BI" -> images += imageBounds()
            }
            super.processOperator(operator, operands)
        }

        /** Images are drawn into the unit square of the current transformation. */
        private fun imageBounds(): Rectangle2D =
            graphicsState.currentTransformationMatrix.createAffineTransform().createTransformedShape(Rectangle2D.Double(0.0, 0.0, 1.0, 1.0)).bounds2D

        /** Share of the page the images cover: summed, each clipped to the page, at most 1. */
        fun imageCoverage(): Double {
            val box = currentPage?.cropBox ?: return 0.0
            val page = Rectangle2D.Double(box.lowerLeftX.toDouble(), box.lowerLeftY.toDouble(), box.width.toDouble(), box.height.toDouble())
            val area = page.width * page.height
            if (area <= 0) return 0.0
            val covered = images.sumOf { image ->
                val clipped = image.createIntersection(page)
                if (clipped.isEmpty) 0.0 else clipped.width * clipped.height
            }
            return (covered / area).coerceIn(0.0, 1.0)
        }
    }
}
