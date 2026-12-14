package cleaninglady.core.extraction

import org.apache.pdfbox.pdmodel.PDDocument

/** The pages of a PDF that are scans or photos rather than text, by the same check text extraction uses ([PageCheck]). */
object ScannedPdfPages {
    /** 1-based numbers of [document]'s pages that need OCR. Blocking. */
    fun of(document: PDDocument): List<Int> {
        val reader = PdfPageReader()
        return (1..document.numberOfPages).filter { reader.read(document, it).needsOcr }
    }
}
