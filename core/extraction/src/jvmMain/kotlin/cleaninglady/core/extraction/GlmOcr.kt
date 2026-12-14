package cleaninglady.core.extraction

import cleaninglady.core.ollama.InstalledModel
import cleaninglady.core.ollama.OllamaClient
import cleaninglady.core.ollama.OllamaException
import cleaninglady.core.ollama.OllamaReplyCutOffException
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlin.math.max

private val log = KotlinLogging.logger {}

/**
 * Reads the text in one PNG or JPEG image with the GLM-OCR model running in Ollama ([client]).
 * The app doesn't start Ollama; when it isn't running, or [model] isn't installed, [read] throws.
 * Shared by the image and the PDF page extractors.
 *
 * The model sometimes starts repeating itself after the text; that tail is cut off and the reply
 * stopped. A reply that runs out of tokens is kept, marked truncated. So is one Ollama aborts
 * because the model kept repeating itself (Ollama 0.40: "prediction aborted, token repeat limit
 * reached"): the text before the loop stays, the loop goes.
 */
class GlmOcr(
    private val client: OllamaClient,
    /**
     * The model's name, read for every page so a changed setting applies to the next one. Without
     * a tag any installed tag of it is used ("glm-ocr" → "glm-ocr:q8_0").
     */
    private val model: () -> String = { DEFAULT_MODEL },
    private val maxChars: Int = 200_000,
) {
    private val installed = InstalledModel(client, model)

    /** What [read] gives: the text and whether it is incomplete. */
    data class Reply(val text: String, val truncated: Boolean)

    /**
     * The text in [image] (PNG or JPEG bytes); [label] names it in the log.
     * @throws OllamaException when Ollama isn't running or the model isn't installed.
     */
    suspend fun read(image: ByteArray, label: String): Reply {
        val name = installed.tag()
        val reply = StringBuilder()
        var runaway = false
        var cutOff = false
        var repeatAborted = false
        try {
            client.chat(name, PROMPT, listOf(image), maxTokens = MAX_TOKENS, contextTokens = CONTEXT_TOKENS)
                .takeWhile { piece ->
                    reply.append(piece)
                    runaway = isRepeating(reply)
                    !runaway && reply.length <= maxChars
                }
                .collect()
        } catch (_: OllamaReplyCutOffException) {
            // The model ran out of tokens mid-text: keep what it read, marked incomplete.
            cutOff = true
            log.warn { "$label: GLM-OCR reply hit the token limit after ${reply.length} characters" }
        } catch (e: OllamaException) {
            if (!isRepeatAbort(e)) {
                // Removed from Ollama meanwhile: look it up again next time.
                installed.forget()
                throw e
            }
            repeatAborted = true
            log.warn { "$label: Ollama stopped GLM-OCR repeating itself after ${reply.length} characters; the text before the loop is kept" }
        }
        val tooLong = !runaway && reply.length > maxChars
        if (tooLong) reply.setLength(maxChars)
        val text = if (repeatAborted) cleanAborted(reply.toString()) else clean(reply.toString(), runaway)
        return Reply(text, truncated = tooLong || cutOff || repeatAborted)
    }

    /** Fails early, before any work, when Ollama or the model isn't there. */
    suspend fun ensureAvailable() {
        installed.tag()
    }

    companion object {
        const val DEFAULT_MODEL = "glm-ocr"

        /** GLM-OCR's prompt for plain text; it also knows "Table Recognition:" and "Formula Recognition:". */
        const val PROMPT = "Text Recognition:"

        /** A full page of dense text is a few thousand tokens. */
        private const val MAX_TOKENS = 8192

        /**
         * Context window per request. A page image at 2048 px takes about 3900 tokens, which left
         * only ~200 for the text under Ollama's default of 4096. This fits the image plus [MAX_TOKENS].
         */
        private const val CONTEXT_TOKENS = 16_384

        /** This many equal lines in a row at the end: the model is looping. */
        private const val REPEATS = 16

        /** Ollama's own loop guard stopped the reply: "prediction aborted, token repeat limit reached". */
        internal fun isRepeatAbort(e: OllamaException): Boolean = e.message.orEmpty().contains("token repeat limit")

        /**
         * The text of a reply Ollama aborted mid-loop. Its last line is where the model looped, cut
         * mid-way: dropped. Lines repeated at the end before it go as in [clean].
         */
        internal fun cleanAborted(text: String): String {
            val lines = text.lines()
            val whole = (if (text.endsWith("\n")) lines else lines.dropLast(1)).joinToString("\n").trimEnd()
            val last = whole.lines().filter { it.isNotBlank() }.takeLast(ABORT_REPEATS)
            val looping = last.size == ABORT_REPEATS && last.all { it == last[0] }
            return if (looping) clean(whole + "\n", runaway = true) else whole.trim()
        }

        /** After Ollama's abort, this many equal lines at the end are taken for the loop it caught. */
        private const val ABORT_REPEATS = 3

        /** Whether [text] ends in [REPEATS] identical non-blank lines. Looks only at the tail. */
        internal fun isRepeating(text: CharSequence): Boolean {
            val tail = text.subSequence(max(0, text.length - 4_000), text.length)
            val lines = tail.lines().dropLast(1).filter { it.isNotBlank() }.takeLast(REPEATS)
            return lines.size == REPEATS && lines.all { it == lines[0] }
        }

        /**
         * Drops a looping tail: the repeated lines, and when the loop began with a code fence (the
         * model restating the text in a ```markdown block), everything from that fence on.
         */
        internal fun clean(text: String, runaway: Boolean): String {
            if (!runaway) return text.trim()
            val lines = text.lines().toMutableList()
            // The last line may be cut mid-way; the one before it is whole.
            val repeated = lines.dropLast(1).lastOrNull { it.isNotBlank() } ?: return text.trim()
            while (lines.isNotEmpty() && lines.last().let { it.isBlank() || repeated.startsWith(it) }) lines.removeAt(lines.lastIndex)
            val fence = lines.indexOfFirst { it.trimStart().startsWith("```") }
            val kept = if (fence > 0 && lines.subList(0, fence).any { it.isNotBlank() }) lines.subList(0, fence) else lines
            return kept.joinToString("\n").trim()
        }
    }
}
