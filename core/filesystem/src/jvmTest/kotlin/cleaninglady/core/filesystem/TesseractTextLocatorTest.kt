package cleaninglady.core.filesystem

import org.junit.Assume.assumeTrue
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesseractTextLocatorTest {

    @Test
    fun wordsBecomeLinesWithABoxPerCharacter() {
        val tsv = listOf(
            "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext",
            "1\t1\t0\t0\t0\t0\t0\t0\t1000\t2000\t-1\t",
            "4\t1\t1\t1\t1\t0\t10\t20\t300\t30\t-1\t",
            "5\t1\t1\t1\t1\t1\t10\t20\t40\t30\t95\tdnia",
            "5\t1\t1\t1\t1\t2\t60\t20\t100\t30\t96\t22.07.2024",
            "5\t1\t1\t1\t2\t1\t10\t60\t20\t30\t90\tOK",
        ).joinToString("\n")

        val page = parseTesseractTsv(tsv)!!

        assertEquals("dnia 22.07.2024\nOK", page.text)
        assertEquals(1000f to 2000f, page.width to page.height)
        assertNull(page.boxes[4])
        assertEquals(TextBox(60f, 20f, 70f, 50f), page.boxes[5])
        assertEquals(TextBox(150f, 20f, 160f, 50f), page.boxes[14])
        assertEquals(TextBox(20f, 60f, 30f, 90f), page.boxes[17])
    }

    @Test
    fun withoutAPageThereIsNothing() {
        assertNull(parseTesseractTsv(""))
        assertNull(parseTesseractTsv("Error: no image"))
    }

    @Test
    fun aDateIsFoundOnAnImage() = runBlocking {
        // Reported as skipped, not passed, where Tesseract isn't installed.
        assumeTrue("Tesseract not installed", Tesseract.find() != null)
        val image = BufferedImage(1200, 300, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            color = Color.WHITE
            fillRect(0, 0, 1200, 300)
            color = Color.BLACK
            font = Font(Font.SANS_SERIF, Font.PLAIN, 48)
            drawString("Wroclaw, dnia 22.07.2024 r.", 60, 160)
            dispose()
        }
        val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()

        val page = TesseractTextLocator().locate(png, dpi = 300)!!

        val at = page.text.indexOf("22.07.2024")
        assertTrue(at >= 0, page.text)
        val box = page.boxes[at]!!
        assertTrue(box.left > 200f && box.top in 100f..160f, box.toString())
    }
}
