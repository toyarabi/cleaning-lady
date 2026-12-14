package cleaninglady.core.extraction

import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Straightens a slightly tilted page before OCR: GLM-OCR misses lines on crooked scans. Only
 * small tilts, up to [MAX_TILT]° either way: which way is up is the Rotation tab's job (quarter
 * turns, by the user), and done before the text is read. A page upside down has lines as straight
 * as upright, so it is never turned over here.
 *
 * The tilt is where the text lines line up best: the page is reduced to its dark pixels, and for
 * each angle they are counted per row as if the page were turned that much. Straight lines give
 * sharp steps between rows of text and the gaps between them ([sharpness]). Whole degrees first,
 * then tenths around the best. A page whose rows are fullest beyond ±[MAX_TILT]° ([fullness]) is
 * sideways: left as it is.
 */
internal object Deskew {
    /** The widest tilt straightened, either way. Past 45° a page is sideways, the Rotation tab's call. */
    const val MAX_TILT = 44

    /** Tilts smaller than this are left: no visible gain, and a turn softens the picture. */
    private const val MIN_TILT = 0.5

    /**
     * The best angle must line the rows up this many times better than as is. Text tilted a little
     * scores 4–60 times better; a page without clear lines of text hardly better.
     */
    private const val MIN_GAIN = 2.0

    /** The page is measured at this size: plenty for text lines, quick. */
    private const val MEASURE_SIDE = 1000

    /** Fewer dark pixels: hardly any text to go by. */
    private const val MIN_DARK_PIXELS = 200

    /** More of the page dark than this: a photo or a dark background, not a page of text. */
    private const val MAX_DARK_SHARE = 0.4

    /**
     * How far to turn [image] clockwise to straighten it, in degrees (negative: anticlockwise);
     * null when it is straight, or there is no clear text to tell by.
     */
    fun tilt(image: BufferedImage): Double? {
        val scale = minOf(1.0, MEASURE_SIDE.toDouble() / max(image.width, image.height))
        val width = max(1, (image.width * scale).roundToInt())
        val height = max(1, (image.height * scale).roundToInt())
        val gray = BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY)
        gray.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(image, 0, 0, width, height, Color.WHITE, null)
            dispose()
        }
        val pixels = ByteArray(width * height)
        gray.raster.getDataElements(0, 0, width, height, pixels)
        val threshold = otsu(pixels)
        val dark = pixels.count { (it.toInt() and 0xFF) <= threshold }
        if (dark < MIN_DARK_PIXELS || dark > pixels.size * MAX_DARK_SHARE) return null
        val xs = FloatArray(dark)
        val ys = FloatArray(dark)
        var k = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                if ((pixels[y * width + x].toInt() and 0xFF) <= threshold) {
                    xs[k] = x.toFloat()
                    ys[k] = y.toFloat()
                    k++
                }
            }
        }
        val reach = ceil(hypot(width.toDouble(), height.toDouble())).toInt()
        val rows = IntArray(2 * reach + 2)
        val project = { degrees: Double -> project(xs, ys, degrees, rows, reach) }
        // Sideways: the lines run beyond the range. The Rotation tab turns those, by the user.
        var upright = 0.0
        var sideways = 0.0
        for (degrees in -89..90) {
            val full = fullness(project(degrees.toDouble()))
            if (abs(degrees) <= MAX_TILT) upright = max(upright, full) else sideways = max(sideways, full)
        }
        if (sideways > upright) return null
        var best = 0.0
        var bestScore = -1.0
        for (degrees in -MAX_TILT..MAX_TILT) {
            val s = sharpness(project(degrees.toDouble()))
            if (s > bestScore) {
                bestScore = s
                best = degrees.toDouble()
            }
        }
        val coarse = best
        for (tenth in -10..10) {
            val degrees = coarse + tenth / 10.0
            val s = sharpness(project(degrees))
            if (s > bestScore) {
                bestScore = s
                best = degrees
            }
        }
        val asIs = sharpness(project(0.0))
        if (abs(best) < MIN_TILT || bestScore < asIs * MIN_GAIN) return null
        return (best * 10).roundToInt() / 10.0
    }

    /**
     * [image] turned [degrees] clockwise on a white page large enough to hold it, and scaled down
     * to [maxSide] pixels on the longer side. With 0 degrees: only scaled (transparency on white).
     */
    fun turned(image: BufferedImage, degrees: Double, maxSide: Int): BufferedImage {
        val radians = Math.toRadians(degrees)
        val sin = abs(sin(radians))
        val cos = abs(cos(radians))
        val turnedWidth = image.width * cos + image.height * sin
        val turnedHeight = image.width * sin + image.height * cos
        val scale = minOf(1.0, maxSide / max(turnedWidth, turnedHeight))
        val width = max(1, (turnedWidth * scale).roundToInt())
        val height = max(1, (turnedHeight * scale).roundToInt())
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply {
            color = Color.WHITE
            fillRect(0, 0, width, height)
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            translate(width / 2.0, height / 2.0)
            rotate(radians)
            scale(scale, scale)
            translate(-image.width / 2.0, -image.height / 2.0)
            drawImage(image, 0, 0, Color.WHITE, null)
            dispose()
        }
        return out
    }

    /** [rows] filled with the dark pixels per row, the page turned [degrees] clockwise. */
    private fun project(xs: FloatArray, ys: FloatArray, degrees: Double, rows: IntArray, reach: Int): IntArray {
        rows.fill(0)
        val radians = Math.toRadians(degrees)
        val sin = sin(radians)
        val cos = cos(radians)
        // Where each pixel lands vertically once turned (as Graphics2D.rotate turns it).
        for (i in xs.indices) rows[floor(xs[i] * sin + ys[i] * cos).toInt() + reach]++
        return rows
    }

    /**
     * How sharply rows of ink and gaps alternate: the sum of squared differences between
     * neighbouring rows. Finds the exact angle; a large dark area only counts along its edge.
     */
    private fun sharpness(rows: IntArray): Double {
        var sum = 0.0
        for (i in 1 until rows.size) {
            val step = (rows[i] - rows[i - 1]).toDouble()
            sum += step * step
        }
        return sum
    }

    /**
     * How unevenly the ink fills the rows: the sum of squared row counts. Tells lines from columns,
     * where [sharpness] also rewards the upright strokes of letters.
     */
    private fun fullness(rows: IntArray): Double {
        var sum = 0.0
        for (count in rows) sum += count.toDouble() * count
        return sum
    }

    /** Otsu's threshold: the grey level that best splits ink from paper. */
    private fun otsu(pixels: ByteArray): Int {
        val histogram = IntArray(256)
        for (p in pixels) histogram[p.toInt() and 0xFF]++
        val total = pixels.size
        var sum = 0.0
        for (i in 0..255) sum += i.toDouble() * histogram[i]
        var sumBelow = 0.0
        var below = 0
        var bestSpread = -1.0
        var threshold = 127
        for (i in 0..255) {
            below += histogram[i]
            if (below == 0) continue
            val above = total - below
            if (above == 0) break
            sumBelow += i.toDouble() * histogram[i]
            val meanBelow = sumBelow / below
            val meanAbove = (sum - sumBelow) / above
            val spread = below.toDouble() * above * (meanBelow - meanAbove) * (meanBelow - meanAbove)
            if (spread > bestSpread) {
                bestSpread = spread
                threshold = i
            }
        }
        return threshold
    }
}
