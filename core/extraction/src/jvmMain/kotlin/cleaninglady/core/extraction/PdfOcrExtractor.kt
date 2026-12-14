package cleaninglady.core.extraction

import cleaninglady.core.filesystem.toPng
import cleaninglady.core.filesystem.pdfPageScale
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.FileType
import cleaninglady.core.model.OcrImageQuality
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.IOUtils
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException

private val log = KotlinLogging.logger {}

/**
 * The OCR step for PDFs: runs after [ExtractionMethod.PDF_TEXT_LAYER] marked pages that need OCR
 * ([PageCheck]), only for those PDFs. Checks the pages again, renders each one that needs OCR at
 * up to [maxDpi] and [maxSide] pixels, straightens it when slightly tilted ([Deskew]) and reads it
 * with GLM-OCR ([ocr]); the other pages keep their
 * text layer. The result is the whole document in page order. Only the first [HEAD_PAGES] and the
 * last [TAIL_PAGES] pages are read by OCR (a scanned book took far too long, and
 * the classifier reads only the start and end of a text anyway); pages in between keep their text
 * layer and the result is marked truncated. The image limits are read once per document, so a
 * changed setting applies to the next one.
 *
 * When Ollama isn't running, or the model isn't installed, it throws before rendering anything, so
 * the PDF stays marked and is tried again next run.
 */
class PdfOcrExtractor(
    private val ocr: GlmOcr,
    private val maxSide: () -> Int = { OcrImageQuality.STANDARD.maxSide },
    private val maxDpi: () -> Int = { OcrImageQuality.STANDARD.maxDpi },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TextExtractor {
    override val method = ExtractionMethod.PDF_OCR
    override val fileTypes = setOf(FileType.PDF)
    override val followUpOf = ExtractionMethod.PDF_TEXT_LAYER

    override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
        ocr.ensureAvailable()
        return try {
            withContext(ioDispatcher) {
                Loader.loadPDF(scannedFile(root, target).toFile(), IOUtils.createTempFileOnlyStreamCache()).use { read(it, target) }
            }
        } catch (_: InvalidPasswordException) {
            TextExtraction.Unreadable(UnreadableKind.PASSWORD_PROTECTED)
        } catch (e: IOException) {
            if (e is NoSuchFileException || e is FileNotFoundException || e is AccessDeniedException) throw e
            TextExtraction.Unreadable(UnreadableKind.DAMAGED_PDF)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            TextExtraction.Unreadable(UnreadableKind.DAMAGED_PDF)
        }
    }

    private suspend fun read(document: PDDocument, target: ExtractionTarget): TextExtraction.Text {
        val pages = document.numberOfPages
        val reader = PdfPageReader()
        val renderer = PDFRenderer(document)
        val maxSide = maxSide()
        val maxDpi = maxDpi()
        val text = StringBuilder()
        var ocrDone = 0
        val ocrRange = ocrPages(pages)
        var truncated = false
        for (page in 1..pages) {
            currentCoroutineContext().ensureActive()
            val read = reader.read(document, page)
            val pageText = if (read.needsOcr && page in ocrRange) {
                ocrDone++
                val started = System.currentTimeMillis()
                val label = "${target.relPath} page $page"
                val reply = ocr.read(render(renderer, document, page, maxSide, maxDpi, label), label)
                log.debug { "${target.relPath}: page $page read by GLM-OCR: ${reply.text.length} chars in ${System.currentTimeMillis() - started} ms" }
                if (reply.truncated) truncated = true
                // Nothing recognised: what the text layer had is better than nothing.
                reply.text.ifBlank { read.text }
            } else {
                if (read.needsOcr) truncated = true
                read.text
            }
            if (pageText.isNotBlank()) text.append(pageText.trimEnd()).append("\n\n")
        }
        log.info { "${target.relPath}: $ocrDone of $pages page(s) read by GLM-OCR" + if (truncated) ", incomplete" else "" }
        return TextExtraction.Text(text.trimEnd().toString(), pages, truncated)
    }

    /**
     * The page as PNG, at most [maxSide] pixels on the longer side and at most [maxDpi]; a tilted
     * page straightened, on a page a little larger and scaled to fit [maxSide] again.
     */
    private fun render(renderer: PDFRenderer, document: PDDocument, page: Int, maxSide: Int, maxDpi: Int, label: String): ByteArray {
        val rendered = renderer.renderImage(page - 1, pdfPageScale(document.getPage(page - 1), maxSide.toFloat(), maxDpi.toFloat()), ImageType.RGB)
        val tilt = Deskew.tilt(rendered)
        if (tilt != null) log.info { "$label: tilted, straightened by $tilt° for OCR" }
        val image = if (tilt == null) rendered else Deskew.turned(rendered, tilt, maxSide)
        return image.toPng()
    }

    companion object {
        /** Pages from the start of a PDF read by OCR. */
        const val HEAD_PAGES = 5

        /** Pages from the end of a PDF read by OCR. */
        const val TAIL_PAGES = 2

        /**
         * The pages (1-based) of a PDF of [pages] pages that may be read by OCR: the first
         * [HEAD_PAGES] and the last [TAIL_PAGES], each page once where they overlap (a PDF of up to
         * 7 pages is read whole).
         */
        fun ocrPages(pages: Int): Set<Int> =
            ((1..minOf(HEAD_PAGES, pages)) + (maxOf(1, pages - TAIL_PAGES + 1)..pages)).toSortedSet()
    }
}
