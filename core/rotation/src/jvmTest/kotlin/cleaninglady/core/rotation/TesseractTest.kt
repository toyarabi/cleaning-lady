package cleaninglady.core.rotation

import org.junit.Assume.assumeTrue
import cleaninglady.core.model.FileType
import cleaninglady.core.model.PageRotation
import cleaninglady.core.model.RotationTarget
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TesseractTest {
    @Test
    fun readsTheOrientationAnswer() {
        val output = """
            Estimating resolution as 301
            Page number: 0
            Orientation in degrees: 270
            Rotate: 90
            Orientation confidence: 14.51
            Script: Latin
            Script confidence: 5.02
        """.trimIndent()
        assertEquals(Osd(90, 14.51), Tesseract.parse(output))
        assertNull(Tesseract.parse("Estimating resolution as 122\nToo few characters. Skipping this page\nError during processing."))
    }

    @Test
    fun flagsOnlyTurnedPagesAndTrustsOnlySureAnswers() {
        assertNull(flag("0000000000000000000000000000000000000000000000000000000000000000", 1, 3, null))
        assertNull(flag("0000000000000000000000000000000000000000000000000000000000000000", 1, 3, Osd(0, 12.0)))
        assertEquals(PageRotation(FileHash("0000000000000000000000000000000000000000000000000000000000000000"), 2, 3, suggested = 90, guess = 90, confidence = 14.5), flag("0000000000000000000000000000000000000000000000000000000000000000", 2, 3, Osd(90, 14.5)))
        // The car registration scanned upside down: Tesseract said 90 with 2.81, wrong. Listed as not sure.
        assertEquals(PageRotation(FileHash("0000000000000000000000000000000000000000000000000000000000000000"), 0, null, suggested = null, guess = 90, confidence = 2.81), flag("0000000000000000000000000000000000000000000000000000000000000000", 0, null, Osd(90, 2.81)))
    }

    @Test
    fun findsASidewaysTextImage() = runBlocking<Unit> {
        val check = TesseractOrientationCheck()
        // Reported as skipped, not passed, where Tesseract (with its osd data) isn't installed.
        assumeTrue("Tesseract with osd data not installed", check.available())
        val dir = Files.createTempDirectory("rotation")
        try {
            ImageIO.write(JvmFileRotator.turn(textPage(), 90), "png", dir.resolve("letter.png").toFile())
            val flagged = check.check(dir.toString(), RotationTarget(1, FileHash("0000000000000000000000000000000000000000000000000000000000000000"), "letter.png", FileType.PNG))
            // Turned 90° clockwise, so 270° more makes it upright.
            assertEquals(listOf(270), flagged.map { it.suggested })
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    /** An A4 page at 150 dpi with lines of text. */
    private fun textPage(): BufferedImage {
        val image = BufferedImage(1240, 1754, BufferedImage.TYPE_BYTE_GRAY)
        val g = image.createGraphics()
        g.color = Color.WHITE
        g.fillRect(0, 0, image.width, image.height)
        g.color = Color.BLACK
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.font = Font(Font.SERIF, Font.PLAIN, 34)
        val line = "The tax office confirms the registration of the taxpayer for VAT."
        for (i in 0 until 30) g.drawString(line, 90, 140 + i * 50)
        g.dispose()
        return image
    }
}
