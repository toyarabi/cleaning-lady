package cleaninglady.core.extraction

import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.FileType
import kotlinx.coroutines.CancellationException
import org.apache.tika.exception.EncryptedDocumentException
import org.apache.tika.exception.TikaException
import org.apache.tika.exception.WriteLimitReachedException
import org.apache.tika.io.TikaInputStream
import org.apache.tika.metadata.Metadata
import org.apache.tika.metadata.PagedText
import org.apache.tika.parser.AutoDetectParser
import org.apache.tika.parser.ParseContext
import org.apache.tika.parser.Parser
import org.apache.tika.sax.BodyContentHandler
import org.xml.sax.SAXException
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException

/**
 * Reads Office documents with Apache Tika: Word, Excel, PowerPoint, Outlook `.msg` (with its
 * attachments), Visio, Publisher, RTF and OpenDocument. Tika tells the format from the content,
 * so only the extension picks the file (an OLE2 or ZIP file can also be an installer or a JAR).
 * Spreadsheets come out sheet by sheet, one row per line, cells separated by tabs. Stops after
 * [maxChars] characters. Reads on [ioDispatcher] (`Dispatchers.IO`) itself (main-safe).
 */
class OfficeDocumentExtractor(
    private val maxChars: Int = 1_000_000,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TextExtractor {
    override val method = ExtractionMethod.OFFICE_DOCUMENT
    override val fileTypes = setOf(FileType.OLE2, FileType.ZIP, FileType.RTF)
    override val extensions = setOf(
        "doc", "docx", "docm", "xls", "xlsx", "xlsm", "xlsb", "ppt", "pptx", "pptm",
        "msg", "vsd", "pub", "rtf", "odt", "ods", "odp",
    )

    /** Thread-safe; finds its parsers once. */
    private val parser = AutoDetectParser()

    override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction = withContext(ioDispatcher) { extractOnIo(root, target) }

    private suspend fun extractOnIo(root: String, target: ExtractionTarget): TextExtraction {
        val path = scannedFile(root, target)
        val metadata = Metadata()
        val handler = BodyContentHandler(maxChars)
        // Documents inside the document (a mail's attachments, a chart's workbook) are read too.
        val context = ParseContext().apply { set(Parser::class.java, parser) }
        var truncated = false
        try {
            TikaInputStream.get(path, metadata).use { stream ->
                val type = parser.detector.detect(stream, metadata).baseType
                if (type !in parser.getSupportedTypes(context)) return TextExtraction.Unreadable(UnreadableKind.NOT_OFFICE, detail = type.toString())
                try {
                    parser.parse(stream, handler, metadata, context)
                } catch (e: SAXException) {
                    if (!WriteLimitReachedException.isWriteLimitReached(e)) throw e
                    truncated = true
                }
            }
        } catch (_: EncryptedDocumentException) {
            return TextExtraction.Unreadable(UnreadableKind.PASSWORD_PROTECTED)
        } catch (e: IOException) {
            // Reading the file failed: try again next time. Anything else is the content itself.
            if (e is NoSuchFileException || e is FileNotFoundException || e is AccessDeniedException) throw e
            return TextExtraction.Unreadable(UnreadableKind.DAMAGED_OFFICE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TikaException) {
            return TextExtraction.Unreadable(if (e.cause is EncryptedDocumentException) UnreadableKind.PASSWORD_PROTECTED else UnreadableKind.DAMAGED_OFFICE)
        } catch (e: SAXException) {
            return TextExtraction.Unreadable(UnreadableKind.DAMAGED_OFFICE)
        } catch (e: RuntimeException) {
            // POI throws these too on some broken files.
            return TextExtraction.Unreadable(UnreadableKind.DAMAGED_OFFICE)
        }
        return TextExtraction.Text(tidy(handler.toString()), metadata.getInt(PagedText.N_PAGES), truncated)
    }

    /** Without trailing spaces and runs of blank lines, which Tika leaves between paragraphs and cells. */
    private fun tidy(text: String): String =
        text.lineSequence().map { it.trimEnd() }.joinToString("\n").replace(BLANK_LINES, "\n\n").trim()

    private companion object {
        val BLANK_LINES = Regex("\n{3,}")
    }
}
