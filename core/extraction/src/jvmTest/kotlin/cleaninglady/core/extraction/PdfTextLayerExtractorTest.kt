package cleaninglady.core.extraction

import cleaninglady.core.testing.fakeHash
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PdfTextLayerExtractorTest {

    private val root: Path = Files.createTempDirectory("pdfs")
    private val extractor = PdfTextLayerExtractor()

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    /** The file as a scan would have seen it. */
    private fun target(rel: String): ExtractionTarget {
        val path = root.resolve(rel)
        return ExtractionTarget(fakeHash("1"), rel, Files.size(path), Files.getLastModifiedTime(path).toMillis())
    }

    private suspend fun extract(rel: String, with: PdfTextLayerExtractor = extractor) = with.extract(root.toString(), target(rel))

    @Test
    fun readsTheTextOfEveryPage() = runTest {
        writePdf(root.resolve("bank/statement.pdf"), "Account statement\nAugust 2026", "Closing balance 987.10")

        val result = assertIs<TextExtraction.Text>(extract("bank/statement.pdf"))

        assertEquals("Account statement\nAugust 2026\nClosing balance 987.10", result.text)
        assertEquals(2, result.pageCount)
        assertEquals(false, result.truncated)
    }

    @Test
    fun aPdfWithoutATextLayerGivesNoText() = runTest {
        writePdf(root.resolve("scan.pdf"), "", "")

        assertEquals(TextExtraction.Text("", pageCount = 2, truncated = false), extract("scan.pdf"))
    }

    @Test
    fun aPasswordProtectedPdfIsUnreadable() = runTest {
        writePdf(root.resolve("locked.pdf"), "Secret", userPassword = "pw")

        assertEquals(TextExtraction.Unreadable(UnreadableKind.PASSWORD_PROTECTED), extract("locked.pdf"))
    }

    @Test
    fun aDamagedPdfIsUnreadable() = runTest {
        root.resolve("broken.pdf").writeText("%PDF-1.7\nthis is not really a PDF")

        assertEquals(TextExtraction.Unreadable(UnreadableKind.DAMAGED_PDF), extract("broken.pdf"))
    }

    @Test
    fun longTextStopsAtTheLimit() = runTest {
        writePdf(root.resolve("long.pdf"), "first page text", "second page text", "third page text")

        val result = assertIs<TextExtraction.Text>(extract("long.pdf", PdfTextLayerExtractor(maxChars = 20)))

        assertEquals("first page text\nseco", result.text)
        assertTrue(result.truncated)
        assertEquals(3, result.pageCount)
    }

    @Test
    fun aFileChangedSinceTheScanIsNotRead() = runTest {
        writePdf(root.resolve("a.pdf"), "Before")
        val seen = target("a.pdf")
        Files.setLastModifiedTime(root.resolve("a.pdf"), FileTime.fromMillis(seen.modifiedAt + 5_000))

        assertFailsWith<FileChangedException> { extractor.extract(root.toString(), seen) }
    }

    @Test
    fun aMissingFileThrowsInsteadOfBeingStored() = runTest {
        assertFailsWith<NoSuchFileException> { extractor.extract(root.toString(), ExtractionTarget(fakeHash("1"), "gone.pdf", 1, 1)) }
    }

    @Test
    fun pathsOutsideTheFolderAreRefused() = runTest {
        assertFailsWith<IllegalArgumentException> { extractor.extract(root.toString(), ExtractionTarget(fakeHash("1"), "../x.pdf", 1, 1)) }
    }

    // --- Pages that need OCR ---

    private val invoice = "Invoice 2026-0417 from Example Supplies Ltd\nDelivery of printer paper and toner, 12 boxes\nTotal amount due 131,97 EUR by 30 September 2026"

    @Test
    fun pagesWithReadableTextNeedNoOcr() = runTest {
        writePdf(root.resolve("text.pdf"), invoice, "Page two has enough readable text on it to count as real text")

        assertEquals(emptyList(), assertIs<TextExtraction.Text>(extract("text.pdf")).ocrPages)
    }

    @Test
    fun aScannedPageNeedsOcr() = runTest {
        writeImagePdf(root.resolve("scan.pdf"), ImagePage(imageShare = 1f), ImagePage(imageShare = 0.8f, text = "Page 2"))

        val result = assertIs<TextExtraction.Text>(extract("scan.pdf"))
        assertEquals(listOf(1, 2), result.ocrPages)
        assertEquals(2, result.pageCount)
    }

    @Test
    fun aScanWithATextLayerIsReadAsItIs() = runTest {
        writeImagePdf(root.resolve("searchable.pdf"), ImagePage(imageShare = 1f, text = invoice + "\n" + invoice))

        val result = assertIs<TextExtraction.Text>(extract("searchable.pdf"))
        assertEquals(emptyList(), result.ocrPages)
        assertTrue("Total amount due" in result.text)
    }

    @Test
    fun aPhotoWithAShortCaptionNeedsOcrButASmallLogoDoesNot() = runTest {
        writeImagePdf(
            root.resolve("mixed.pdf"),
            ImagePage(imageShare = 0.5f, text = "Receipt photographed on 2 September"),
            ImagePage(imageShare = 0.03f, text = invoice),
        )

        assertEquals(listOf(1), assertIs<TextExtraction.Text>(extract("mixed.pdf")).ocrPages)
    }

    @Test
    fun blankPagesNeedNoOcr() = runTest {
        writePdf(root.resolve("blank.pdf"), "", "")

        assertEquals(emptyList(), assertIs<TextExtraction.Text>(extract("blank.pdf")).ocrPages)
    }

    @Test
    fun textInAFontWithoutACharacterMapNeedsOcr() = runTest {
        writeUnmappedFontPdf(root.resolve("fop.pdf"), invoice)

        val result = assertIs<TextExtraction.Text>(extract("fop.pdf"))
        assertEquals(listOf(1), result.ocrPages)
        assertTrue("Total amount due" !in result.text)
    }

    @Test
    fun theSameTextWithItsCharacterMapNeedsNoOcr() = runTest {
        writePdf(root.resolve("mapped.pdf"), invoice)

        assertEquals(emptyList(), assertIs<TextExtraction.Text>(extract("mapped.pdf")).ocrPages)
    }
}
