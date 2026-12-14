package cleaninglady.core.rotation

import kotlinx.coroutines.Dispatchers
import cleaninglady.core.filesystem.POINTS_PER_INCH
import cleaninglady.core.filesystem.toPng
import cleaninglady.core.filesystem.pdfPageScale
import cleaninglady.core.filesystem.resolveInside
import cleaninglady.core.extraction.ScannedPdfPages
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.model.FileType
import cleaninglady.core.model.PageRotation
import cleaninglady.core.model.RotationTarget
import cleaninglady.core.filesystem.Tesseract as TesseractProgram
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.runInterruptible
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.io.IOException
import java.nio.file.Files

private val log = KotlinLogging.logger {}

/**
 * [OrientationCheck] with Tesseract's orientation detection (`--psm 0`), run as a separate
 * program the user installs (Homebrew on macOS, the UB Mannheim installer on Windows). Needs its
 * "osd" data, which the usual installs include.
 *
 * Tesseract needs about print resolution: images are sent as they are, scanned PDF pages are
 * rendered at [PDF_DPI]. A small preview is not enough (tested 2026-09-30: 2 of 22 right at
 * 768 px, 17 of 17 sure answers right at full size).
 */
class TesseractOrientationCheck(
    /** The program to run; found in PATH and the usual install folders when null. */
    private val executable: () -> String? = { Tesseract.find() },
) : OrientationCheck {

    override suspend fun available(): Boolean = runInterruptible(Dispatchers.IO) {
        val exe = executable() ?: return@runInterruptible false
        val langs = Tesseract.run(exe, listOf("--list-langs"), stdin = null, timeoutSeconds = 20) ?: return@runInterruptible false
        ("osd" in langs.lines().map { it.trim() }).also { if (!it) log.warn { "Tesseract at $exe has no \"osd\" data: rotation can't be checked" } }
    }

    override suspend fun check(root: String, target: RotationTarget): List<PageRotation> = runInterruptible(Dispatchers.IO) {
        val exe = executable() ?: throw IOException("Tesseract not found")
        val path = resolveInside(root, target.relPath)
        if (target.type == FileType.PDF) {
            Loader.loadPDF(path.toFile()).use { document ->
                val count = document.numberOfPages
                val renderer = PDFRenderer(document)
                ScannedPdfPages.of(document).mapNotNull { page ->
                    // Big pages are kept under MAX_SIDE pixels. From the crop box, as rendered (was the media box).
                    val scale = pdfPageScale(document.getPage(page - 1), MAX_SIDE, PDF_DPI)
                    val png = renderer.renderImage(page - 1, scale, ImageType.GRAY).toPng()
                    flag(target.fileHash.value, page, count, Tesseract.osd(exe, png, (POINTS_PER_INCH * scale).toInt()))
                }
            }
        } else {
            listOfNotNull(flag(target.fileHash.value, PageRotation.IMAGE, null, Tesseract.osd(exe, Files.readAllBytes(path), dpi = null)))
        }
    }

    private companion object {
        const val PDF_DPI = 300f
        const val MAX_SIDE = 3600f
    }
}

/** Tesseract's orientation answer: turn the page [rotate] degrees clockwise to make it upright. */
internal data class Osd(val rotate: Int, val confidence: Double)

/** A flagged page from an answer: none when upright or unanswered; not sure below [PageRotation.SURE]. */
internal fun flag(sha256: String, page: Int, pageCount: Int?, osd: Osd?): PageRotation? {
    if (osd == null || osd.rotate % 360 == 0) return null
    return PageRotation(FileHash(sha256), page, pageCount, suggested = osd.rotate.takeIf { osd.confidence >= PageRotation.SURE }, guess = osd.rotate, confidence = osd.confidence)
}

internal object Tesseract {
    private val rotateLine = Regex("""Rotate:\s*(\d+)""")
    private val confidenceLine = Regex("""Orientation confidence:\s*([\d.]+)""")

    /** The answer in Tesseract's `--psm 0` output, null when it couldn't tell ("Too few characters"). */
    fun parse(output: String): Osd? {
        val rotate = rotateLine.find(output)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val confidence = confidenceLine.find(output)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        return Osd(rotate, confidence)
    }

    /** Runs orientation detection on an encoded image given on standard input. */
    fun osd(exe: String, image: ByteArray, dpi: Int?): Osd? {
        // Without a resolution Tesseract guesses one from the image and warns; a scan is about 300 dpi.
        val args = listOf("stdin", "stdout", "--psm", "0", "--dpi", (dpi ?: 300).toString())
        return run(exe, args, image, timeoutSeconds = 60)?.let(::parse)
    }

    /** Output and errors together, null when it couldn't be run or ran too long. */
    fun run(exe: String, args: List<String>, stdin: ByteArray?, timeoutSeconds: Long): String? =
        TesseractProgram.run(exe, args, stdin, timeoutSeconds)
            ?: null.also { log.warn { "$exe ${args.joinToString(" ")} couldn't be run or took over $timeoutSeconds s" } }

    /** The program in PATH or the usual install folders (a Finder-started app has a short PATH). */
    fun find(): String? = TesseractProgram.find()
}
