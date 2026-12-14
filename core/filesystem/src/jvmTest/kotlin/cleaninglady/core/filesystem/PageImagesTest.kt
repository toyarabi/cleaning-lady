package cleaninglady.core.filesystem

import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

class PageImagesTest {
    @Test
    fun theScaleFitsTheCropBoxNotTheMediaBox() {
        // A scan with a wide white margin cut off: the crop box is what PDFRenderer draws.
        val page = PDPage(PDRectangle(0f, 0f, 1200f, 1600f)).apply { cropBox = PDRectangle(100f, 100f, 600f, 800f) }

        assertEquals(2f, pdfPageScale(page, maxSide = 1600f))
        // 300 dpi is 300/72 pixels per point, less than what fits.
        assertEquals(300f / 72f, pdfPageScale(page, maxSide = 10_000f, maxDpi = 300f))
    }

    @Test
    fun anImageBecomesAPng() {
        val png = BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB).toPng()
        val back = ImageIO.read(png.inputStream())
        assertEquals(3 to 2, back.width to back.height)
    }
}
