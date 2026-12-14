package cleaninglady.core.extraction

import cleaninglady.core.testing.fakeHash
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.ollama.OllamaConnectionLostException
import cleaninglady.core.ollama.OllamaUnavailableException
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PdfOcrExtractorTest {

    private val root: Path = Files.createTempDirectory("pdfs")

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    private fun target(rel: String): ExtractionTarget {
        val path = root.resolve(rel)
        return ExtractionTarget(fakeHash("1"), rel, Files.size(path), Files.getLastModifiedTime(path).toMillis())
    }

    private val invoice = "Invoice 2026-0417 from Example Supplies Ltd\nTotal amount due 131,97 EUR by 30 September 2026"

    @Test
    fun onlyPagesThatNeedOcrAreReadTheOthersKeepTheirTextInPageOrder() = runBlocking {
        writeImagePdf(root.resolve("mixed.pdf"), ImagePage(imageShare = 0f, text = invoice), ImagePage(imageShare = 1f), ImagePage(imageShare = 0f, text = "Terms: $invoice"))
        val ollama = FakeOllama(reply = listOf("Delivery note ", "4711"))

        val result = assertIs<TextExtraction.Text>(PdfOcrExtractor(GlmOcr(ollama)).extract(root.toString(), target("mixed.pdf")))

        assertEquals(1, ollama.calls.size)
        assertEquals(3, result.pageCount)
        assertFalse(result.truncated)
        val invoiceAt = result.text.indexOf("Invoice 2026-0417")
        val ocrAt = result.text.indexOf("Delivery note 4711")
        val termsAt = result.text.indexOf("Terms:")
        assertTrue(invoiceAt in 0 until ocrAt && ocrAt < termsAt, result.text)
    }

    @Test
    fun theRenderedPageIsAPngOfAtMostTheMaximumSize() = runBlocking {
        writeImagePdf(root.resolve("scan.pdf"), ImagePage(imageShare = 1f))
        val ollama = FakeOllama(reply = listOf("text"))

        PdfOcrExtractor(GlmOcr(ollama), maxSide = { 1000 }).extract(root.toString(), target("scan.pdf"))

        val image = ImageIO.read(ByteArrayInputStream(ollama.calls.single().images.single()))
        assertEquals(1000, maxOf(image.width, image.height))
    }

    @Test
    fun textInAFontWithoutACharacterMapIsReadWithOcr() = runBlocking {
        writeUnmappedFontPdf(root.resolve("fop.pdf"), invoice)
        val ollama = FakeOllama(reply = listOf("Invoice 2026-0417"))

        val result = assertIs<TextExtraction.Text>(PdfOcrExtractor(GlmOcr(ollama)).extract(root.toString(), target("fop.pdf")))

        assertEquals("Invoice 2026-0417", result.text)
    }

    @Test
    fun aLongScanIsReadOnlyOnItsFirstFiveAndLastTwoPagesAndIsIncomplete() = runBlocking {
        writeImagePdf(root.resolve("long scan.pdf"), *Array(10) { ImagePage(1f) })
        val ollama = FakeOllama(reply = listOf("page"))

        val result = assertIs<TextExtraction.Text>(PdfOcrExtractor(GlmOcr(ollama)).extract(root.toString(), target("long scan.pdf")))

        assertEquals(7, ollama.calls.size)
        assertEquals(10, result.pageCount)
        assertTrue(result.truncated)
    }

    @Test
    fun aScanOfSevenPagesIsReadWhole() = runBlocking {
        writeImagePdf(root.resolve("scan.pdf"), *Array(7) { ImagePage(1f) })
        val ollama = FakeOllama(reply = listOf("page"))

        val result = assertIs<TextExtraction.Text>(PdfOcrExtractor(GlmOcr(ollama)).extract(root.toString(), target("scan.pdf")))

        assertEquals(7, ollama.calls.size)
        assertFalse(result.truncated)
    }

    @Test
    fun theFirstAndLastPagesOverlapInShortDocuments() {
        assertEquals(emptySet(), PdfOcrExtractor.ocrPages(0))
        assertEquals(setOf(1), PdfOcrExtractor.ocrPages(1))
        assertEquals(setOf(1, 2, 3), PdfOcrExtractor.ocrPages(3))
        assertEquals((1..6).toSet(), PdfOcrExtractor.ocrPages(6))
        assertEquals((1..7).toSet(), PdfOcrExtractor.ocrPages(7))
        assertEquals(setOf(1, 2, 3, 4, 5, 7, 8), PdfOcrExtractor.ocrPages(8))
        assertEquals(setOf(1, 2, 3, 4, 5, 299, 300), PdfOcrExtractor.ocrPages(300))
    }

    @Test
    fun withoutOllamaNothingIsRenderedAndTheFileIsSkipped() {
        writeImagePdf(root.resolve("scan.pdf"), ImagePage(1f))
        val ollama = FakeOllama(reply = listOf("x"), unavailable = true)

        assertFailsWith<OllamaUnavailableException> { runBlocking { PdfOcrExtractor(GlmOcr(ollama)).extract(root.toString(), target("scan.pdf")) } }
        assertEquals(0, ollama.calls.size)
    }

    @Test
    fun aConnectionLostMidPageIsNotADamagedPdfAndTheFileIsTriedAgain() {
        // Bug: the plain IOException was caught as "Damaged or not a valid PDF" and stored for good.
        writeImagePdf(root.resolve("scan.pdf"), ImagePage(1f))
        val ollama = FakeOllama(reply = listOf("half a pa"), connectionLost = true)

        assertFailsWith<OllamaConnectionLostException> { runBlocking { PdfOcrExtractor(GlmOcr(ollama)).extract(root.toString(), target("scan.pdf")) } }
    }

    @Test
    fun aDamagedPdfIsUnreadable() = runBlocking {
        Files.writeString(root.resolve("broken.pdf"), "%PDF-1.7 not really")

        assertIs<TextExtraction.Unreadable>(PdfOcrExtractor(GlmOcr(FakeOllama(reply = listOf("x")))).extract(root.toString(), target("broken.pdf")))
        Unit
    }
}
