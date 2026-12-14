package cleaninglady.core.extraction

import cleaninglady.core.testing.fakeHash
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.model.FileType
import kotlinx.coroutines.test.runTest
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.poifs.crypt.EncryptionInfo
import org.apache.poi.poifs.crypt.EncryptionMode
import org.apache.poi.poifs.filesystem.POIFSFileSystem
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.outputStream
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OfficeDocumentExtractorTest {

    private val root: Path = Files.createTempDirectory("office")
    private val extractor = OfficeDocumentExtractor()

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    private suspend fun extract(rel: String, with: OfficeDocumentExtractor = extractor): TextExtraction {
        val path = root.resolve(rel)
        return with.extract(root.toString(), ExtractionTarget(fakeHash("1"), rel, Files.size(path), Files.getLastModifiedTime(path).toMillis()))
    }

    /** Two sheets: an invoice with a formula and an empty row, and a notes sheet. */
    private fun Workbook.fill(): Workbook = apply {
        val invoice = createSheet("Invoice")
        invoice.createRow(0).apply { createCell(0).setCellValue("Item"); createCell(1).setCellValue("Price") }
        invoice.createRow(1).apply { createCell(0).setCellValue("Paper"); createCell(1).setCellValue(12.5) }
        invoice.createRow(3).apply { createCell(0).setCellValue("Total"); createCell(1).cellFormula = "B2*2" }
        creationHelper.createFormulaEvaluator().evaluateAll()
        createSheet("Notes").createRow(0).createCell(0).setCellValue("Paid on 2026-09-01")
    }

    private fun write(rel: String, workbook: Workbook) {
        root.resolve(rel).outputStream().use { out -> workbook.use { it.write(out) } }
    }

    private fun assertSpreadsheet(result: TextExtraction) {
        val text = assertIs<TextExtraction.Text>(result).text
        listOf("Invoice", "Item\tPrice", "Paper\t12.5", "Total\t25", "Notes", "Paid on 2026-09-01").forEach {
            assertTrue(it in text, "\"$it\" missing in:\n$text")
        }
        assertTrue(text.indexOf("Invoice") < text.indexOf("Notes"))
        assertFalse(result.truncated)
    }

    @Test
    fun readsAnOldXlsSheetBySheet() = runTest {
        write("invoice.xls", HSSFWorkbook().fill())

        assertSpreadsheet(extract("invoice.xls"))
    }

    @Test
    fun readsAnXlsx() = runTest {
        write("invoice.xlsx", XSSFWorkbook().fill())

        assertSpreadsheet(extract("invoice.xlsx"))
    }

    @Test
    fun readsADocx() = runTest {
        XWPFDocument().use { doc ->
            doc.createParagraph().createRun().setText("Rental agreement")
            doc.createParagraph().createRun().setText("Monthly rent: 15 000 Kč")
            root.resolve("lease.docx").outputStream().use { doc.write(it) }
        }

        val text = assertIs<TextExtraction.Text>(extract("lease.docx")).text

        assertEquals("Rental agreement\nMonthly rent: 15 000 Kč", text)
    }

    @Test
    fun readsRtf() = runTest {
        root.resolve("letter.rtf").writeText("{\\rtf1\\ansi{\\fonttbl\\f0 Arial;}\\f0 Dear customer,\\par Your order has shipped.\\par}")

        assertEquals("Dear customer,\nYour order has shipped.", assertIs<TextExtraction.Text>(extract("letter.rtf")).text)
    }

    @Test
    fun aPasswordProtectedWorkbookIsUnreadable() = runTest {
        val plain = ByteArrayOutputStream().also { out -> XSSFWorkbook().fill().use { it.write(out) } }.toByteArray()
        POIFSFileSystem().use { fs ->
            val encryptor = EncryptionInfo(EncryptionMode.agile).encryptor
            encryptor.confirmPassword("pw")
            encryptor.getDataStream(fs).use { it.write(plain) }
            root.resolve("locked.xlsx").outputStream().use { fs.writeFilesystem(it) }
        }

        assertEquals(TextExtraction.Unreadable(UnreadableKind.PASSWORD_PROTECTED), extract("locked.xlsx"))
    }

    @Test
    fun aZipNamedLikeAnOfficeDocumentIsUnreadable() = runTest {
        ZipOutputStream(root.resolve("fake.docx").outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("readme.txt"))
            zip.write("just a zip".toByteArray())
            zip.closeEntry()
        }

        // Tika goes by the name here and finds no Word document inside.
        assertEquals(TextExtraction.Unreadable(UnreadableKind.DAMAGED_OFFICE), extract("fake.docx"))
    }

    @Test
    fun aDamagedFileIsUnreadable() = runTest {
        // An OLE2 signature followed by garbage.
        root.resolve("broken.xls").writeBytes(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()) + ByteArray(600) { 7 })

        assertEquals(TextExtraction.Unreadable(UnreadableKind.DAMAGED_OFFICE), extract("broken.xls"))
    }

    @Test
    fun longTextStopsAtTheLimit() = runTest {
        write("invoice.xlsx", XSSFWorkbook().fill())

        val result = assertIs<TextExtraction.Text>(extract("invoice.xlsx", OfficeDocumentExtractor(maxChars = 10)))

        assertTrue(result.truncated)
        assertTrue(result.text.length <= 10, result.text)
    }

    @Test
    fun onlyOfficeExtensionsOfTheContainerTypesAreRead() {
        assertTrue(extractor.reads(FileType.OLE2, "xls"))
        assertTrue(extractor.reads(FileType.ZIP, "xlsx"))
        assertTrue(extractor.reads(FileType.RTF, "doc"))
        assertFalse(extractor.reads(FileType.OLE2, "msi"))
        assertFalse(extractor.reads(FileType.ZIP, "jar"))
        assertFalse(extractor.reads(FileType.ZIP, "zip"))
        assertFalse(extractor.reads(FileType.PDF, "docx"))
    }
}
