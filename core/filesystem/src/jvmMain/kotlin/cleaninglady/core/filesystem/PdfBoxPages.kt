package cleaninglady.core.filesystem

import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import java.nio.file.Path

/** [PdfPages] with PDFBox, on [ioDispatcher] (`Dispatchers.IO`, main-safe). */
class PdfBoxPages(private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) : PdfPages {

    override suspend fun read(root: String, relPath: String): List<PdfPage> = withContext(ioDispatcher) { readBlocking(root, relPath) }

    private fun readBlocking(root: String, relPath: String): List<PdfPage> = load(root, relPath) { document ->
        val stripper = PositionStripper()
        (0 until document.numberOfPages).map { index ->
            val page = document.getPage(index)
            val box = page.cropBox
            val turned = page.rotation % 180 != 0
            stripper.readPage(document, index + 1)
            PdfPage(
                width = if (turned) box.height else box.width,
                height = if (turned) box.width else box.height,
                text = stripper.text.toString(),
                boxes = stripper.boxes.toList(),
            )
        }
    }

    override suspend fun render(root: String, relPath: String, index: Int, widthPx: Int): ByteArray = withContext(ioDispatcher) { renderBlocking(root, relPath, index, widthPx) }

    private fun renderBlocking(root: String, relPath: String, index: Int, widthPx: Int): ByteArray = load(root, relPath) { document ->
        val page = document.getPage(index)
        val width = if (page.rotation % 180 != 0) page.cropBox.height else page.cropBox.width
        val scale = (widthPx / width.coerceAtLeast(1f)).coerceAtMost(4f)
        val image = PDFRenderer(document).renderImage(index, scale, ImageType.RGB)
        image.toPng()
    }

    private fun <T> load(root: String, relPath: String, block: (PDDocument) -> T): T =
        Loader.loadPDF(resolve(root, relPath).toFile()).use(block)

    private fun resolve(root: String, relPath: String): Path {
        // Never anything outside the folder.
        val path = resolveInside(root, relPath)
        return path
    }

    /** Collects a page's text character by character with where each is, in reading order. */
    private class PositionStripper : PDFTextStripper() {
        val text = StringBuilder()
        val boxes = mutableListOf<TextBox?>()

        init {
            sortByPosition = true
        }

        fun readPage(document: PDDocument, number: Int) {
            text.clear()
            boxes.clear()
            startPage = number
            endPage = number
            getText(document)
        }

        override fun writeString(string: String, textPositions: List<TextPosition>) {
            for (p in textPositions) {
                // X and Y are turned with the page; Y is the baseline, from the top.
                val box = TextBox(p.x, p.y - p.height, p.x + p.width, p.y)
                // A ligature ("ﬁ") comes out as more than one character: each gets its box.
                p.unicode.forEach { c ->
                    text.append(c)
                    boxes += box
                }
            }
        }

        override fun writeWordSeparator() = separator(' ')

        override fun writeLineSeparator() = separator('\n')

        private fun separator(c: Char) {
            text.append(c)
            boxes += null
        }
    }
}
