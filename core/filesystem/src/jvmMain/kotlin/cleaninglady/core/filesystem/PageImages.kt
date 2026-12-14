package cleaninglady.core.filesystem

import org.apache.pdfbox.pdmodel.PDPage
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.max

/**
 * The scale (pixels per point) to render [page] at: its longer side at most [maxSide] pixels and at most [maxDpi]
 * dots per inch. From the crop box, as PDFRenderer renders it (the media box can be larger: the page came out
 * smaller than asked).
 */
fun pdfPageScale(page: PDPage, maxSide: Float, maxDpi: Float = Float.MAX_VALUE): Float {
    val box = page.cropBox
    val longest = max(box.width, box.height).coerceAtLeast(1f)
    return minOf(maxDpi / POINTS_PER_INCH, maxSide / longest)
}

/** The image encoded as PNG. */
fun BufferedImage.toPng(): ByteArray = ByteArrayOutputStream().also { ImageIO.write(this, "png", it) }.toByteArray()

/** PDF units: 72 points to the inch. */
const val POINTS_PER_INCH = 72f
