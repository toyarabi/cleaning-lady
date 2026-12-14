package cleaninglady.core.filesystem

import kotlinx.coroutines.runBlocking
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PdfBoxPagesTest {

    private val root: Path = Files.createTempDirectory("pages")
    private val pages = PdfBoxPages()

    @AfterTest
    fun tearDown() {
        root.toFile().deleteRecursively()
    }

    /** Page 1: two lines of 12pt text, the first 100pt from the left and 100pt from the top. Page 2: empty (a scan). */
    private fun letter(rotation: Int = 0) {
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4).also { it.rotation = rotation }
            doc.addPage(page)
            PDPageContentStream(doc, page).use { s ->
                s.beginText()
                s.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 12f)
                s.newLineAtOffset(100f, PDRectangle.A4.height - 100f)
                s.showText("Wroclaw, dnia 04.03.2026")
                s.newLineAtOffset(0f, -20f)
                s.showText("Suma 100 zl")
                s.endText()
            }
            doc.addPage(PDPage(PDRectangle.A4))
            doc.save(root.resolve("letter.pdf").toFile())
        }
    }

    @Test
    fun `each page has its size and text with where each character is`() {
        letter()

        val read = runBlocking { pages.read(root.toString(), "letter.pdf") }

        assertEquals(2, read.size)
        val page = read[0]
        assertEquals(PDRectangle.A4.width to PDRectangle.A4.height, page.width to page.height)
        assertEquals("Wroclaw, dnia 04.03.2026\nSuma 100 zl", page.text.trim())
        assertEquals(page.text.length, page.boxes.size)
        val w = page.boxes[page.text.indexOf('W')]!!
        assertEquals(100f, w.left, 0.5f)
        assertEquals(100f, w.bottom, 0.5f)
        assertTrue(w.top in 88f..99f, "top ${w.top}")
        val suma = page.boxes[page.text.indexOf("Suma")]!!
        assertEquals(120f, suma.bottom, 0.5f)
        // Spaces the reader put in have no box.
        assertEquals(null, page.boxes[page.text.indexOf('\n')])
        assertEquals("", read[1].text.trim())
    }

    @Test
    fun `a turned page is measured turned`() {
        letter(rotation = 90)

        val page = runBlocking { pages.read(root.toString(), "letter.pdf") }[0]

        assertEquals(PDRectangle.A4.height to PDRectangle.A4.width, page.width to page.height)
        val w = page.boxes[page.text.indexOf('W')]!!
        assertTrue(w.left in 0f..page.width && w.bottom in 0f..page.height, "$w on ${page.width}×${page.height}")
    }

    @Test
    fun `a page renders at the asked width`() {
        letter()

        val png = runBlocking { pages.render(root.toString(), "letter.pdf", index = 1, widthPx = 400) }

        val image = ImageIO.read(ByteArrayInputStream(png))
        assertEquals(400, image.width)
        assertTrue(image.height > image.width, "A4 portrait")
    }

    @Test
    fun `nothing outside the folder is read`() {
        assertFailsWith<IllegalArgumentException> { runBlocking { pages.read(root.toString(), "../x.pdf") } }
    }
}
