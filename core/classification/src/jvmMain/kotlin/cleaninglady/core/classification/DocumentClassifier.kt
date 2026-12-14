package cleaninglady.core.classification

import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.DocumentTypes
import cleaninglady.core.model.FoundDate
import cleaninglady.core.model.defaultDescription
import cleaninglady.core.ollama.JsonReply
import cleaninglady.core.ollama.InstalledModel
import cleaninglady.core.ollama.OllamaClient
import cleaninglady.core.ollama.OllamaContextExceededException
import cleaninglady.core.ollama.OllamaException
import cleaninglady.core.ollama.TokenLogprob
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.exp
import kotlin.time.TimeSource

private val log = KotlinLogging.logger {}

/**
 * Sorts one document into a [DocumentType] and picks its date, with a model running in Ollama
 * ([client]). The app doesn't start Ollama; when it isn't running, or [model] isn't installed,
 * [classify] throws [OllamaException].
 *
 * One request per document, and a second one with less text when the first didn't fit in the
 * context ([CONTEXT_TOKENS]). The model answers JSON that must follow a schema: the type (one of
 * the [DocumentType]s), the document's date copied from the dates [DateFinder] found (or "none"), and a short
 * reason. (With the date's number in the list instead, the model often answered 0 for a date it
 * had found.)
 *
 * The confidence isn't the model's own claim (small models say 95% whatever happens): it is the
 * probability the model gave the chosen type when it wrote it (Ollama's logprobs).
 */
class DocumentClassifier(
    private val client: OllamaClient,
    /**
     * The model's name, read for every document so a changed setting applies to the next one. Without a tag any
     * installed tag of it is used ("qwen3" → "qwen3:8b"), as for GLM-OCR.
     */
    private val model: () -> String = { DEFAULT_MODEL },
    /** What the model reads about each type (Settings → Classification), read for every document too. */
    private val descriptions: () -> Map<DocumentType, String> = { DocumentType.entries.associateWith { it.defaultDescription } },
) : Classifier {
    private val installed = InstalledModel(client, model)

    /**
     * @throws OllamaException when Ollama isn't running, the model isn't installed, or its answer
     *   isn't usable.
     */
    override suspend fun classify(text: String, label: String, image: Boolean): Classifier.Result {
        require(text.isNotBlank()) { "Nothing to classify: $label has no text" }
        val model = installed.tag()
        val types = types(image)
        val dates = DateFinder.find(text)
        var sent = trim(text)
        val started = TimeSource.Monotonic.markNow()
        suspend fun ask() = client.chatJson(
            model = model,
            system = systemPrompt(descriptions(), types),
            prompt = prompt(sent, dates),
            schema = schema(dates, types),
            maxTokens = MAX_TOKENS,
            contextTokens = CONTEXT_TOKENS,
            topLogprobs = TOP_LOGPROBS,
        )
        val reply = try {
            ask()
        } catch (e: OllamaContextExceededException) {
            // Text dense in tokens, e.g. a table of numbers (every digit is a token): send less of it, once.
            val shorter = trim(text, shrunk(sent.length, e.promptTokens))
            log.warn { "CLASSIFY: $label didn't fit the context (${e.promptTokens ?: "?"} tokens): trying again with ${shorter.length} of ${sent.length} chars" }
            sent = shorter
            ask()
        }
        val answer = try {
            Json.parseToJsonElement(reply.content).jsonObject
        } catch (_: IllegalArgumentException) {
            throw OllamaException("$model answered something that isn’t JSON: ${reply.content.take(200)}")
        }
        val typeName = answer["type"]?.jsonPrimitive?.contentOrNull
        val type = types.firstOrNull { it.key == typeName }
            ?: throw OllamaException("$model answered an unknown document type: $typeName")
        val date = answer["date"]?.jsonPrimitive?.contentOrNull?.let { picked -> dates.firstOrNull { it.date.toString() == picked } }?.date
        val overflow = reply.promptTokens?.let { it + MAX_TOKENS >= CONTEXT_TOKENS } == true
        val result = Classifier.Result(
            type = type,
            confidence = typeConfidence(reply, type),
            reason = answer["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            dates = dates,
            date = date,
            trimmed = sent.length < text.length,
            overflow = overflow,
            model = model,
        )
        log.info {
            "CLASSIFY: $label → ${type.key} ${result.confidence?.let { "${(it * 100).toInt()}%" } ?: "(no confidence)"}, " +
                "date ${date ?: "none"} of ${dates.size}, ${text.length} chars${if (result.trimmed) " (trimmed)" else ""}, " +
                "prompt ${reply.promptTokens ?: "?"} tokens, ${started.elapsedNow().inWholeMilliseconds} ms, $model"
        }
        if (overflow) log.warn { "CLASSIFY: $label filled the context (${reply.promptTokens} of $CONTEXT_TOKENS tokens): the start of its text may be lost" }
        return result
    }

    override suspend fun ensureAvailable() {
        // Looked up again for each run: the model may have been removed since.
        installed.forget()
        installed.tag()
    }

    companion object {
        /** A small instruct model without thinking: quick, and it follows the schema. */
        const val DEFAULT_MODEL = "qwen3:4b-instruct-2507-q4_K_M"

        /** Characters from the start and from the end of a long text that are sent. */
        const val HEAD_CHARS = 8_000
        const val TAIL_CHARS = 2_000

        /**
         * Context window per request. Polish text is about 1.8 characters per token, but a table of
         * numbers only about 1 (every digit is a token), so the trimmed text can take up to ~10.000
         * tokens; with the instructions and dates it fits with room for the answer. Ollama reserves
         * memory for the whole window (~2.4 GB for the default model), whatever the prompt's length.
         * Fixed on purpose: a different size for a request makes Ollama reload the model.
         */
        const val CONTEXT_TOKENS = 16_384

        /** Share of the context the prompt is aimed at when a text is sent again shorter. */
        private const val RETRY_FILL = 0.8

        /** The answer is a short JSON object; the reason is at most 300 characters. */
        const val MAX_TOKENS = 300

        /** Alternatives asked for per token: enough to see the other types when the model hesitates. */
        private const val TOP_LOGPROBS = 10

        /** The answer when no found date is the document's date. */
        private const val NO_DATE = "none"

        /** The JSON name of a type, e.g. "medical". */
        val DocumentType.key: String get() = name.lowercase()

        /** The types the model may answer: [DocumentType.PHOTO] only for an image. */
        internal fun types(image: Boolean): List<DocumentType> =
            if (image) DocumentType.entries else DocumentType.entries - DocumentType.PHOTO

        /**
         * The instructions: one line per type from [descriptions] (defaults:
         * [DocumentType.defaultDescription], the tested ones), then how to pick the date. Settings
         * can't save an empty description; one missing anyway gets the default rather than nothing.
         */
        internal fun systemPrompt(descriptions: Map<DocumentType, String>, types: List<DocumentType> = types(image = false)): String = buildString {
            // The document types file's intro, e.g. "You sort personal documents … choose one type:".
            append(DocumentTypes.current.intro.trim()).append('\n')
            for (type in types) {
                val description = descriptions[type]?.trim()?.takeIf { it.isNotEmpty() } ?: type.defaultDescription
                append("- ${type.key}: ").append(description.replace(Regex("\\s*\n\\s*"), " ")).append('\n')
            }
            append('\n').append(PROMPT_END)
        }

        private val PROMPT_END = """
            date: the document's own date, copied from the list of dates found in the text: the date it was issued, written or signed, or the date of the visit or test. Not a birth date, a payment deadline or the end of a validity period. "none" when none of them is the document's date.

            reason: one short sentence why.

            Answer in JSON.
        """.trimIndent()

        /**
         * [text] as sent: whole, or its start and end, [max] characters together, split like
         * [HEAD_CHARS] and [TAIL_CHARS].
         */
        internal fun trim(text: String, max: Int = HEAD_CHARS + TAIL_CHARS): String {
            if (text.length <= max) return text
            val head = max * HEAD_CHARS / (HEAD_CHARS + TAIL_CHARS)
            return text.take(head) + "\n[…]\n" + text.takeLast(max - head)
        }

        /**
         * How many characters to send again after [chars] made a prompt of [promptTokens], too many
         * for the context: scaled down to fill [RETRY_FILL] of it, or halved when the count is unknown.
         */
        internal fun shrunk(chars: Int, promptTokens: Int?): Int {
            if (promptTokens == null || promptTokens <= 0) return chars / 2
            val target = (CONTEXT_TOKENS - MAX_TOKENS) * RETRY_FILL
            return minOf((chars * target / promptTokens).toInt(), chars - 1).coerceAtLeast(1)
        }

        internal fun prompt(text: String, dates: List<FoundDate>): String = buildString {
            append("Document text:\n\"\"\"\n").append(text).append("\n\"\"\"\n\n")
            append("Dates found in the text:\n")
            if (dates.isEmpty()) append("(none)\n")
            dates.forEach { append("- ${it.date} — ${it.context}\n") }
        }

        /** The answer's JSON Schema. The type comes first so its probability isn't swayed by a reason. */
        internal fun schema(dates: List<FoundDate>, types: List<DocumentType> = types(image = false)): String = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("type") {
                    put("type", "string")
                    putJsonArray("enum") { types.forEach { add(JsonPrimitive(it.key)) } }
                }
                putJsonObject("date") {
                    put("type", "string")
                    putJsonArray("enum") {
                        dates.forEach { add(JsonPrimitive(it.date.toString())) }
                        add(JsonPrimitive(NO_DATE))
                    }
                }
                putJsonObject("reason") {
                    put("type", "string")
                    put("maxLength", 300)
                }
            }
            putJsonArray("required") { listOf("type", "date", "reason").forEach { add(JsonPrimitive(it)) } }
        }.toString()

        private val typeValue = Regex(""""type"\s*:\s*"""")

        /**
         * How likely the model found [type] where it wrote the type's value: the alternatives at the
         * value's first token that start a type, their probabilities shared out and scaled to 1.
         * Null when the reply has no probabilities or the value can't be found in its tokens.
         */
        internal fun typeConfidence(reply: JsonReply, type: DocumentType): Double? {
            val content = reply.tokens.joinToString("") { it.token }
            if (content.isEmpty()) return null
            val valueStart = typeValue.find(content)?.let { it.range.last + 1 } ?: return null
            var start = 0
            val token = reply.tokens.firstOrNull { t ->
                val end = start + t.token.length
                (valueStart < end).also { if (!it) start = end }
            } ?: return null
            // Part of the token already written before the value, e.g. the opening quote.
            val before = content.substring(start, valueStart)
            val mass = DocumentType.entries.associateWith { 0.0 }.toMutableMap()
            for (alternative in token.top.ifEmpty { listOf(TokenLogprob.Alternative(token.token, token.logprob)) }) {
                if (!alternative.token.startsWith(before)) continue
                val rest = alternative.token.substring(before.length)
                if (rest.isEmpty()) continue
                val matches = DocumentType.entries.filter { it.key.startsWith(rest) || rest.startsWith(it.key) }
                matches.forEach { mass[it] = mass.getValue(it) + exp(alternative.logprob) / matches.size }
            }
            val total = mass.values.sum()
            if (total <= 0.0) return null
            return mass.getValue(type) / total
        }
    }
}
