package cleaninglady.core.rotation

import cleaninglady.core.filesystem.resolveInside
import cleaninglady.core.filesystem.FileTrash
import cleaninglady.core.model.FileType
import cleaninglady.core.model.PageRotation
import org.apache.pdfbox.Loader
import java.awt.image.BufferedImage
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/**
 * [FileRotator] with PDFBox and ImageIO.
 *
 * A PDF page gets its rotation flag turned: lossless, every viewer honours it, but PDFBox saves the
 * whole file again (incremental updates and signatures don't survive). An image is turned pixel by
 * pixel (exact quarter turns, no resampling) and saved in its format; a JPEG is encoded again at
 * quality [JPEG_QUALITY] and keeps its EXIF (capture date) with the orientation set to upright.
 * Either way the original goes to the Trash and can be restored. The new file is written next to
 * the original with its permissions, and only takes its place once the original is in the Trash,
 * so a failure before that leaves the original as it was.
 */
class JvmFileRotator(private val trash: FileTrash) : FileRotator {

    override fun rotate(root: String, relPath: String, type: FileType, turns: Map<Int, Int>): Boolean {
        // Never anything outside the folder.
        val path = resolveInside(root, relPath)
        if (!Files.isRegularFile(path)) throw IOException("Is missing")
        if (!Files.isWritable(path)) throw IOException("Read-only, left unchanged")
        return if (type == FileType.PDF) {
            rotatePdf(root, relPath, path, turns)
            true
        } else {
            val degrees = turns[PageRotation.IMAGE] ?: return false
            rotateImage(root, relPath, path, type, degrees)
            true
        }
    }

    private fun rotatePdf(root: String, relPath: String, path: Path, turns: Map<Int, Int>) {
        if (!trash.isAvailable) throw IOException("No Trash to keep the original in")
        val temp = Files.createTempFile(path.parent, ".cleaninglady-", ".pdf")
        try {
            Loader.loadPDF(path.toFile()).use { document ->
                if (document.isEncrypted) throw IOException("The PDF is protected, left unchanged")
                for ((page, degrees) in turns) {
                    if (page !in 1..document.numberOfPages) continue
                    val p = document.getPage(page - 1)
                    p.rotation = ((p.rotation + degrees) % 360 + 360) % 360
                }
                document.save(temp.toFile())
            }
            replace(root, relPath, path, temp)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun rotateImage(root: String, relPath: String, path: Path, type: FileType, degrees: Int) {
        val format = FORMATS[type] ?: throw IOException("Can't rotate ${type.label}s")
        if (!trash.isAvailable) throw IOException("No Trash to keep the original in")
        val source = ImageIO.read(path.toFile()) ?: throw IOException("Can't read this image")
        val turned = turn(source, degrees)
        val ext = relPath.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        val temp = Files.createTempFile(path.parent, ".cleaninglady-", ext)
        try {
            write(turned, format, temp)
            if (type == FileType.JPEG) JpegExif.copy(from = path, to = temp)
            replace(root, relPath, path, temp)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    /** [temp] takes the place of the original at [path], with its permissions, once the original is in the Trash. */
    private fun replace(root: String, relPath: String, path: Path, temp: Path) {
        // A temp file is rw------- : the rotated file would no longer be readable by others.
        try {
            Files.setPosixFilePermissions(temp, Files.getPosixFilePermissions(path))
        } catch (_: UnsupportedOperationException) {
            // Not a POSIX file system: nothing to keep.
        }
        trash.moveToTrash(root, relPath)
        try {
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            throw IOException("The original is in the Trash, but the turned copy couldn't take its place: ${e.message}", e)
        }
    }

    private fun write(image: BufferedImage, format: String, target: Path) {
        val writer = ImageIO.getImageWritersByFormatName(format).asSequence().firstOrNull()
            ?: throw IOException("Can't write $format images")
        try {
            ImageIO.createImageOutputStream(target.toFile()).use { out ->
                writer.output = out
                val param = writer.defaultWriteParam
                if (format == "jpeg") {
                    param.compressionMode = ImageWriteParam.MODE_EXPLICIT
                    param.compressionQuality = JPEG_QUALITY
                }
                writer.write(null, IIOImage(image, null, null), param)
            }
        } finally {
            writer.dispose()
        }
    }

    companion object {
        const val JPEG_QUALITY = 0.95f

        private val FORMATS = mapOf(FileType.JPEG to "jpeg", FileType.PNG to "png", FileType.BMP to "bmp", FileType.TIFF to "tiff")

        /** [image] turned [degrees] clockwise (a multiple of 90): every pixel moved, none blended, same colour model. */
        fun turn(image: BufferedImage, degrees: Int): BufferedImage {
            val quarters = ((degrees / 90) % 4 + 4) % 4
            if (quarters == 0) return image
            val w = image.width
            val h = image.height
            val (dw, dh) = if (quarters % 2 == 1) h to w else w to h
            val cm = image.colorModel
            val target = BufferedImage(cm, cm.createCompatibleWritableRaster(dw, dh), cm.isAlphaPremultiplied, null)
            // Pixel by pixel in the image's own layout: AffineTransformOp refuses some layouts ImageIO reads (3-byte BGR, gray).
            val from = image.raster
            val to = target.raster
            var pixel: Any? = null
            for (y in 0 until h) {
                for (x in 0 until w) {
                    pixel = from.getDataElements(x, y, pixel)
                    when (quarters) {
                        1 -> to.setDataElements(h - 1 - y, x, pixel)
                        2 -> to.setDataElements(w - 1 - x, h - 1 - y, pixel)
                        else -> to.setDataElements(y, w - 1 - x, pixel)
                    }
                }
            }
            return target
        }
    }
}
