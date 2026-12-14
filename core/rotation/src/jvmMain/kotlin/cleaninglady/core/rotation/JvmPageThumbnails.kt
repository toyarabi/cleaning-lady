package cleaninglady.core.rotation

import cleaninglady.core.filesystem.toPng
import cleaninglady.core.filesystem.pdfPageScale
import cleaninglady.core.filesystem.resolveInside
import cleaninglady.core.model.FileType
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.IOException
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * [PageThumbnails] with PDFBox and ImageIO: the same readers the check and [JvmFileRotator] use,
 * so a thumbnail shows the pixels they see (ImageIO ignores a photo's EXIF orientation, as they do).
 */
class JvmPageThumbnails : PageThumbnails {

    override fun render(root: String, relPath: String, type: FileType, page: Int, maxSide: Int): ByteArray {
        val path = resolve(root, relPath)
        val image = if (type == FileType.PDF) pdfPage(path, page, maxSide) else image(path, maxSide)
        return image.toPng()
    }

    private fun resolve(root: String, relPath: String): Path {
        // Never anything outside the folder.
        val path = resolveInside(root, relPath)
        return path
    }

    private fun pdfPage(path: Path, page: Int, maxSide: Int): BufferedImage = Loader.loadPDF(path.toFile()).use { document ->
        if (page !in 1..document.numberOfPages) throw IOException("The PDF has no page $page")
        PDFRenderer(document).renderImage(page - 1, pdfPageScale(document.getPage(page - 1), maxSide.toFloat()), ImageType.RGB)
    }

    /** Big photos are read with every n-th pixel only, then scaled smoothly. */
    private fun image(path: Path, maxSide: Int): BufferedImage = ImageIO.createImageInputStream(path.toFile()).use { input ->
        val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: throw IOException("Can't read this image")
        try {
            reader.input = input
            val side = max(reader.getWidth(0), reader.getHeight(0))
            val step = (side / (maxSide * 2)).coerceAtLeast(1)
            val param = reader.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) }
            scaled(reader.read(0, param), maxSide)
        } finally {
            reader.dispose()
        }
    }

    private fun scaled(image: BufferedImage, maxSide: Int): BufferedImage {
        val side = max(image.width, image.height)
        if (side <= maxSide) return image
        val w = (image.width * maxSide.toFloat() / side).roundToInt().coerceAtLeast(1)
        val h = (image.height * maxSide.toFloat() / side).roundToInt().coerceAtLeast(1)
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(image, 0, 0, w, h, java.awt.Color.WHITE, null)
        } finally {
            g.dispose()
        }
        return out
    }
}
