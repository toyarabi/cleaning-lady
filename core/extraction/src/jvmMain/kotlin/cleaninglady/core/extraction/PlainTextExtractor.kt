package cleaninglady.core.extraction

import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.FileType
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.file.Files

/**
 * Reads a text file (anything the scan detected as [FileType.TEXT]: TXT, CSV, Markdown, HTML,
 * source code…) as it is. The encoding comes from a byte-order mark, else strict UTF-8, else
 * [fallback] (windows-1250: older Central European files). Line endings become `\n`. Reads at
 * most [maxChars] characters. Reads on [ioDispatcher] (`Dispatchers.IO`) itself (main-safe).
 */
class PlainTextExtractor(
    private val maxChars: Int = 1_000_000,
    private val fallback: Charset = Charset.forName("windows-1250"),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TextExtractor {
    override val method = ExtractionMethod.PLAIN_TEXT
    override val fileTypes = setOf(FileType.TEXT)

    override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction = withContext(ioDispatcher) { extractOnIo(root, target) }

    private suspend fun extractOnIo(root: String, target: ExtractionTarget): TextExtraction {
        val path = scannedFile(root, target)
        // Up to 4 bytes per character: enough for maxChars in any of the encodings read here.
        val limit = maxChars.toLong() * 4
        val bytes = Files.newInputStream(path).use { it.readNBytes(minOf(target.size, limit).toInt()) }
        val complete = target.size <= limit
        val text = decode(bytes, complete).replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "")
        val truncated = !complete || text.length > maxChars
        return TextExtraction.Text(text.take(maxChars).trimEnd(), pageCount = null, truncated = truncated)
    }

    /** [complete]: [bytes] are the whole file; otherwise a character cut at the end is dropped. */
    private fun decode(bytes: ByteArray, complete: Boolean): String {
        val (charset, skip) = when {
            bytes.startsWith(0xEF, 0xBB, 0xBF) -> Charsets.UTF_8 to 3
            bytes.startsWith(0xFF, 0xFE) -> Charsets.UTF_16LE to 2
            bytes.startsWith(0xFE, 0xFF) -> Charsets.UTF_16BE to 2
            else -> return strict(bytes, Charsets.UTF_8, complete) ?: lenient(bytes, fallback, complete)
        }
        return lenient(bytes.copyOfRange(skip, bytes.size), charset, complete)
    }

    /** Null when [bytes] aren't valid [charset]. */
    private fun strict(bytes: ByteArray, charset: Charset, complete: Boolean): String? =
        decode(bytes, charset, CodingErrorAction.REPORT, complete)

    /** Invalid bytes become U+FFFD. */
    private fun lenient(bytes: ByteArray, charset: Charset, complete: Boolean): String =
        decode(bytes, charset, CodingErrorAction.REPLACE, complete)!!

    private fun decode(bytes: ByteArray, charset: Charset, onError: CodingErrorAction, complete: Boolean): String? {
        val decoder = charset.newDecoder().onMalformedInput(onError).onUnmappableCharacter(onError)
        val out = CharBuffer.allocate(bytes.size)
        // Not the end of input when the file goes on: a multi-byte character cut by the limit stays unread instead of failing.
        if (decoder.decode(ByteBuffer.wrap(bytes), out, complete).isError) return null
        if (complete && decoder.flush(out).isError) return null
        return out.flip().toString()
    }

    private fun ByteArray.startsWith(vararg prefix: Int): Boolean =
        size >= prefix.size && prefix.indices.all { (this[it].toInt() and 0xFF) == prefix[it] }
}
