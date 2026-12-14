package cleaninglady.core.rotation

import cleaninglady.core.model.FileType
import cleaninglady.core.model.PageRotation
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JvmPageThumbnailsTest {
    private val root: Path = Files.createTempDirectory("thumbs")
    private val thumbnails = JvmPageThumbnails()

    @AfterTest
    fun tearDown() {
        root.toFile().deleteRecursively()
    }

    private fun size(png: ByteArray): Pair<Int, Int> = ImageIO.read(ByteArrayInputStream(png)).let { it.width to it.height }

    @Test
    fun `a big image is scaled to fit, a small one stays as it is`() {
        ImageIO.write(BufferedImage(2000, 1000, BufferedImage.TYPE_INT_RGB), "jpg", root.resolve("wide.jpg").toFile())
        ImageIO.write(BufferedImage(40, 60, BufferedImage.TYPE_INT_RGB), "png", root.resolve("small.png").toFile())

        assertEquals(112 to 56, size(thumbnails.render(root.toString(), "wide.jpg", FileType.JPEG, PageRotation.IMAGE, 112)))
        assertEquals(40 to 60, size(thumbnails.render(root.toString(), "small.png", FileType.PNG, PageRotation.IMAGE, 112)))
    }

    @Test
    fun `a PDF page is drawn as it is shown, turned pages included`() {
        PDDocument().use { doc ->
            doc.addPage(PDPage(PDRectangle.A4))
            doc.addPage(PDPage(PDRectangle.A4).apply { rotation = 90 })
            doc.save(root.resolve("two.pdf").toFile())
        }

        val (w1, h1) = size(thumbnails.render(root.toString(), "two.pdf", FileType.PDF, 1, 200))
        val (w2, h2) = size(thumbnails.render(root.toString(), "two.pdf", FileType.PDF, 2, 200))

        assertEquals(200, h1)
        assert(w1 < h1) { "page 1 is portrait: $w1×$h1" }
        assertEquals(200, w2)
        assert(w2 > h2) { "page 2 is turned to landscape: $w2×$h2" }
        assertFailsWith<Exception> { thumbnails.render(root.toString(), "two.pdf", FileType.PDF, 3, 200) }
    }

    @Test
    fun `nothing outside the folder is read`() {
        assertFailsWith<IllegalArgumentException> { thumbnails.render(root.toString(), "../x.png", FileType.PNG, PageRotation.IMAGE, 100) }
    }
}
