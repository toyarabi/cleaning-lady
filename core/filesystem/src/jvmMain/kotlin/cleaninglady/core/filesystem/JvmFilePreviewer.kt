package cleaninglady.core.filesystem

import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import cleaninglady.core.model.FileType
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path

/**
 * [FilePreviewer] for the desktop: images are passed through for the UI to decode, a PDF's first
 * page is rendered with PDFBox, text files are read up to [textLimit] bytes. Reads on
 * `Dispatchers.IO` itself (main-safe).
 */
class JvmFilePreviewer(
    private val textLimit: Int = 64 * 1024,
    private val imageLimit: Long = 50L * 1024 * 1024,
    /** Width of the rendered PDF page in pixels. */
    private val pageWidth: Int = 1200,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FilePreviewer {

    override suspend fun preview(root: String, relPath: String, type: FileType): FilePreview = withContext(ioDispatcher) { previewOnIo(root, relPath, type) }

    private suspend fun previewOnIo(root: String, relPath: String, type: FileType): FilePreview {
        val path = resolve(root, relPath)
        return when (type) {
            FileType.PNG, FileType.JPEG, FileType.GIF, FileType.WEBP, FileType.BMP -> image(path)
            FileType.PDF -> pdf(path)
            FileType.TEXT -> text(path)
            FileType.EMPTY -> FilePreview.Text("", truncated = false)
            else -> FilePreview.Unsupported("No preview for ${type.label.lowercase()} files")
        }
    }

    private fun resolve(root: String, relPath: String): Path {
        // Never anything outside the folder.
        val path = resolveInside(root, relPath)
        return path
    }

    private fun image(path: Path): FilePreview {
        val size = Files.size(path)
        if (size > imageLimit) return FilePreview.Unsupported("Too large to preview")
        return FilePreview.Image(Files.readAllBytes(path))
    }

    private fun pdf(path: Path): FilePreview = try {
        Loader.loadPDF(path.toFile()).use { document ->
            if (document.numberOfPages == 0) return FilePreview.Unsupported("The PDF has no pages")
            val box = document.getPage(0).cropBox
            // Landscape and portrait pages both come out [pageWidth] wide.
            val scale = pageWidth / box.width.coerceAtLeast(1f)
            val image = PDFRenderer(document).renderImage(0, scale.coerceAtMost(4f), ImageType.RGB)
            FilePreview.Page(image.toPng(), document.numberOfPages)
        }
    } catch (_: InvalidPasswordException) {
        FilePreview.Unsupported("The PDF is password-protected")
    }

    private fun text(path: Path): FilePreview {
        val bytes = Files.newInputStream(path).use { it.readNBytes(textLimit + 1) }
        val truncated = bytes.size > textLimit
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val out = CharBuffer.allocate(textLimit)
        // Not flushing at the cut keeps a character split by the limit from turning into "�".
        decoder.decode(ByteBuffer.wrap(bytes, 0, minOf(bytes.size, textLimit)), out, !truncated)
        if (!truncated) decoder.flush(out)
        val text = out.flip().toString().removePrefix("﻿").replace("\r\n", "\n")
        return FilePreview.Text(text, truncated)
    }
}
