package cleaninglady.core.extraction

import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.FileType
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.IOUtils
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException

private val log = KotlinLogging.logger {}

/**
 * Reads the text a PDF already contains with PDFBox, page by page. No OCR itself: pages without a
 * readable text layer (scans, fonts without a character map; see [PageCheck]) are returned as
 * [TextExtraction.Text.ocrPages] for [PdfOcrExtractor]. Stops after [maxChars] characters.
 * Reads on [ioDispatcher] (`Dispatchers.IO`) itself (main-safe).
 */
class PdfTextLayerExtractor(
    private val maxChars: Int = 1_000_000,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TextExtractor {
    override val method = ExtractionMethod.PDF_TEXT_LAYER
    override val fileTypes = setOf(FileType.PDF)

    override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction = withContext(ioDispatcher) { extractOnIo(root, target) }

    private suspend fun extractOnIo(root: String, target: ExtractionTarget): TextExtraction {
        val path = scannedFile(root, target)
        return try {
            // Temp files instead of heap for the PDF's streams: large PDFs don't fill the app's memory.
            Loader.loadPDF(path.toFile(), IOUtils.createTempFileOnlyStreamCache()).use { document ->
                val pages = document.numberOfPages
                val reader = PdfPageReader()
                val text = StringBuilder()
                val ocrPages = mutableListOf<Int>()
                var truncated = false
                for (page in 1..pages) {
                    currentCoroutineContext().ensureActive()
                    val read = reader.read(document, page)
                    if (read.needsOcr) {
                        ocrPages += page
                        log.debug { "${target.relPath}: page $page needs OCR: ${read.check.reason}" }
                    }
                    text.append(read.text)
                    if (text.length > maxChars) {
                        text.setLength(maxChars)
                        truncated = true
                        break
                    }
                }
                if (ocrPages.isNotEmpty()) log.info { "${target.relPath}: ${ocrPages.size} of $pages page(s) need OCR: $ocrPages" }
                TextExtraction.Text(text.trimEnd().toString(), pages, truncated, ocrPages)
            }
        } catch (_: InvalidPasswordException) {
            TextExtraction.Unreadable(UnreadableKind.PASSWORD_PROTECTED)
        } catch (e: IOException) {
            // Reading the file failed: try again next time. Anything else is the content itself.
            if (e is NoSuchFileException || e is FileNotFoundException || e is AccessDeniedException) throw e
            TextExtraction.Unreadable(UnreadableKind.DAMAGED_PDF)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            // PDFBox throws these too on some broken files.
            TextExtraction.Unreadable(UnreadableKind.DAMAGED_PDF)
        }
    }
}
