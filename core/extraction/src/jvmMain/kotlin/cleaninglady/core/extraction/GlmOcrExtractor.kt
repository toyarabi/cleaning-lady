package cleaninglady.core.extraction

import cleaninglady.core.filesystem.toPng
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.FileType
import cleaninglady.core.model.OcrImageQuality
import cleaninglady.core.ollama.OllamaClient
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.math.max

private val log = KotlinLogging.logger {}

/**
 * Reads the text in images with GLM-OCR ([ocr]). When Ollama isn't running, or the model isn't
 * installed, every image is skipped with that reason and tried again next run.
 *
 * Images are sent as PNG or JPEG, scaled down to [maxSide] pixels on the longer side (read for
 * every image, so a changed setting applies to the next one). A slightly tilted image is
 * straightened first ([Deskew]); the file itself is left as it is.
 */
class GlmOcrExtractor(
    private val ocr: GlmOcr,
    private val maxSide: () -> Int = { OcrImageQuality.STANDARD.maxSide },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TextExtractor {
    constructor(client: OllamaClient, maxSide: () -> Int = { OcrImageQuality.STANDARD.maxSide }) : this(GlmOcr(client), maxSide)

    override val method = ExtractionMethod.GLM_OCR

    /** What the JDK decodes. HEIC and WebP aren't, and Ollama only takes PNG and JPEG anyway. */
    override val fileTypes = setOf(FileType.PNG, FileType.JPEG, FileType.GIF, FileType.BMP, FileType.TIFF)

    override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
        val image = withContext(ioDispatcher) {
            val path = scannedFile(root, target)
            if (Files.size(path) > MAX_FILE_BYTES) return@withContext null
            prepare(Files.readAllBytes(path), target.relPath, maxSide())
        } ?: return TextExtraction.Unreadable(UnreadableKind.NOT_AN_IMAGE)
        val reply = ocr.read(image, target.relPath)
        return TextExtraction.Text(reply.text, pageCount = null, truncated = reply.truncated)
    }

    /**
     * PNG or JPEG bytes no larger than [maxSide]: the file itself when it already is one and isn't
     * tilted, otherwise decoded, straightened, scaled and encoded as PNG. Null when it can't be decoded.
     */
    private fun prepare(bytes: ByteArray, relPath: String, maxSide: Int): ByteArray? {
        val passThrough = isPng(bytes) || isJpeg(bytes)
        val image = try {
            ImageIO.read(ByteArrayInputStream(bytes))
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        // The JDK can't decode e.g. CMYK JPEGs; Ollama can, so they go as they are.
        if (image == null) return bytes.takeIf { passThrough }
        val tilt = Deskew.tilt(image)
        if (tilt != null) log.info { "$relPath: tilted, straightened by $tilt° for OCR" }
        if (tilt == null && passThrough && max(image.width, image.height) <= maxSide) return bytes
        // Transparent areas become white, as on paper.
        val out = Deskew.turned(image, tilt ?: 0.0, maxSide)
        return out.toPng()
            .also { log.debug { "$relPath: ${image.width}×${image.height} sent as ${out.width}×${out.height}" } }
    }

    private fun isPng(b: ByteArray) = b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte()
    private fun isJpeg(b: ByteArray) = b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()

    private companion object {
        const val MAX_FILE_BYTES = 100L * 1024 * 1024
    }
}
