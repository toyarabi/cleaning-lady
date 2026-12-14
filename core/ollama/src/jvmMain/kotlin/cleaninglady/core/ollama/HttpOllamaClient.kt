package cleaninglady.core.ollama

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration
import kotlin.time.toKotlinDuration

/**
 * [OllamaClient] over the JDK's HTTP client. Replies are streamed (Ollama's NDJSON), so a long
 * answer can be stopped part-way. A chat waits up to [firstReplyTimeout] for the reply to start (the
 * model loads and reads the prompt first: minutes on a slow CPU) and up to [idleTimeout] for each next
 * piece; then it fails with [OllamaTimeoutException] instead of hanging the run.
 *
 * [url] and [apiKey] are read for every request, so a changed setting applies to the next one.
 * With an API key, every request carries it as `Authorization: Bearer <key>`, the header servers
 * behind an authenticating proxy expect. The key is never logged nor put in an exception message.
 */
class HttpOllamaClient(
    private val url: () -> String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Null or blank: no Authorization header (a plain Ollama needs none). */
    private val apiKey: () -> String? = { null },
    private val firstReplyTimeout: kotlin.time.Duration = 10.minutes,
    private val idleTimeout: kotlin.time.Duration = 2.minutes,
) : OllamaClient {

    constructor(
        baseUrl: String = DEFAULT_URL,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        apiKey: String? = null,
        firstReplyTimeout: kotlin.time.Duration = 10.minutes,
        idleTimeout: kotlin.time.Duration = 2.minutes,
    ) : this({ baseUrl }, ioDispatcher, { apiKey }, firstReplyTimeout, idleTimeout)

    override val baseUrl: String get() = url()

    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3))
        // Ollama is local: never through a proxy.
        .proxy(HttpClient.Builder.NO_PROXY)
        .build()

    override suspend fun models(): List<String> {
        val request = request("/api/tags").timeout(Duration.ofSeconds(10)).GET().build()
        val body = onConnection { runInterruptible(ioDispatcher) { send(request).use { it.readBytes().decodeToString() } } }
        return Json.parseToJsonElement(body).jsonObject["models"]?.jsonArray.orEmpty()
            .mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
    }

    override suspend fun version(): String {
        val request = request("/api/version").timeout(Duration.ofSeconds(10)).GET().build()
        val body = onConnection { runInterruptible(ioDispatcher) { send(request).use { it.readBytes().decodeToString() } } }
        return Json.parseToJsonElement(body).jsonObject["version"]?.jsonPrimitive?.contentOrNull
            ?: throw OllamaException("Not an Ollama server: no version in its answer")
    }

    override fun chat(
        model: String,
        prompt: String,
        images: List<ByteArray>,
        maxTokens: Int?,
        contextTokens: Int?,
    ): Flow<String> = flow {
        val body = buildJsonObject {
            put("model", model)
            put("stream", true)
            putJsonArray("messages") {
                add(
                    buildJsonObject {
                        put("role", "user")
                        put("content", prompt)
                        if (images.isNotEmpty()) put("images", buildJsonArray { images.forEach { add(JsonPrimitive(Base64.encode(it))) } })
                    },
                )
            }
            if (maxTokens != null || contextTokens != null) {
                putJsonObject("options") {
                    if (maxTokens != null) put("num_predict", maxTokens)
                    if (contextTokens != null) put("num_ctx", contextTokens)
                }
            }
        }
        // Not flowOn: the pieces would pass through a buffer, and the cut-off exception would cancel it before
        // its last pieces are delivered. streamChat switches to the IO dispatcher only for the blocking calls.
        streamChat(body) { chunk -> chunk.content()?.takeIf { it.isNotEmpty() }?.let { emit(it) } }
    }

    override suspend fun chatJson(
        model: String,
        system: String,
        prompt: String,
        schema: String,
        maxTokens: Int,
        contextTokens: Int,
        topLogprobs: Int,
    ): JsonReply {
        val body = buildJsonObject {
            put("model", model)
            // Streamed: Ollama 0.33.3 sometimes answers a non-streamed request with done:false and no stats.
            put("stream", true)
            put("think", false)
            put("format", Json.parseToJsonElement(schema))
            if (topLogprobs > 0) {
                put("logprobs", true)
                put("top_logprobs", topLogprobs)
            }
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "system"); put("content", system) })
                add(buildJsonObject { put("role", "user"); put("content", prompt) })
            }
            putJsonObject("options") {
                put("temperature", 0)
                put("seed", 0)
                put("num_predict", maxTokens)
                put("num_ctx", contextTokens)
            }
        }
        val content = StringBuilder()
        val tokens = mutableListOf<TokenLogprob>()
        val done = streamChat(body) { chunk ->
            chunk.content()?.let { content.append(it) }
            chunk["logprobs"]?.let { if (it is JsonArray) it.mapTo(tokens) { t -> t.jsonObject.toTokenLogprob() } }
        }
        return JsonReply(content.toString(), tokens, done?.get("prompt_eval_count")?.jsonPrimitive?.intOrNull)
    }

    /**
     * Posts [body] to /api/chat and reads the streamed reply, giving every chunk to [onChunk]. Returns the last
     * ("done") chunk, with the stats; null when the reply just ended. Closing the stream (done, error, cancel, or
     * the caller stopping early) ends the request.
     * @throws OllamaReplyCutOffException when the reply stopped at the token or context limit.
     */
    private suspend fun streamChat(body: JsonObject, onChunk: suspend (JsonObject) -> Unit): JsonObject? {
        val request = request("/api/chat")
            .timeout(firstReplyTimeout.toJavaDuration())
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()
        val stream = runInterruptible(ioDispatcher) { send(request) }
        stream.bufferedReader().use { reader ->
            while (true) {
                val line = nextLine(stream, reader) ?: return null
                if (line.isBlank()) continue
                val chunk = chunk(line)
                chunk.error()?.let { throw ollamaError(it) }
                onChunk(chunk)
                if (chunk["done"]?.jsonPrimitive?.booleanOrNull == true) {
                    // "stop" when the model finished, "length" when num_predict or num_ctx ran out.
                    if (chunk["done_reason"]?.jsonPrimitive?.contentOrNull == "length") throw OllamaReplyCutOffException()
                    return chunk
                }
            }
        }
    }

    /** The text piece of a chat chunk. */
    private fun JsonObject.content(): String? = this["message"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull

    private fun JsonObject.toTokenLogprob(): TokenLogprob {
        fun JsonObject.token() = this["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
        fun JsonObject.logprob() = this["logprob"]?.jsonPrimitive?.doubleOrNull ?: Double.NEGATIVE_INFINITY
        val top = (this["top_logprobs"] as? JsonArray).orEmpty().map { it.jsonObject.let { a -> TokenLogprob.Alternative(a.token(), a.logprob()) } }
        return TokenLogprob(token(), logprob(), top)
    }

    /** [block] reads Ollama's reply: a broken connection becomes [OllamaConnectionLostException], not a plain IOException. */
    private inline fun <T> onConnection(block: () -> T): T = try {
        block()
    } catch (e: OllamaException) {
        throw e
    } catch (e: IOException) {
        throw OllamaConnectionLostException(baseUrl, e)
    }

    /**
     * The next line of [reader] (over [stream]), null at the reply's end; [OllamaTimeoutException] after [idleTimeout]
     * without one. The JDK's response stream ignores interrupts, so a watchdog closes [stream] to end the blocked read,
     * on the timeout and when the caller is cancelled (Stop, app exit) while reading (not [reader]: its close waits
     * for the lock readLine holds).
     */
    private suspend fun nextLine(stream: InputStream, reader: BufferedReader): String? = coroutineScope {
        val timedOut = AtomicBoolean(false)
        val read = AtomicBoolean(false)
        val watchdog = launch {
            try {
                delay(idleTimeout)
                timedOut.set(true)
            } finally {
                if (!read.get()) runCatching { stream.close() }
            }
        }
        val line = try {
            // Not runInterruptible: an interrupt doesn't end this read; the watchdog's close does.
            onConnection { withContext(ioDispatcher) { reader.readLine() } }.also { read.set(true) }
        } catch (e: OllamaConnectionLostException) {
            // Closed by the watchdog because the caller was cancelled: that's the cancellation, not a lost connection.
            ensureActive()
            if (!timedOut.get()) throw e
            null
        } finally {
            watchdog.cancel()
        }
        // A closed stream may also just end: either way it was the watchdog.
        if (timedOut.get()) throw OllamaTimeoutException(baseUrl, "stopped answering for $idleTimeout")
        line
    }

    /** One line of a streamed reply; a line cut off mid-way isn't JSON. */
    private fun chunk(line: String): JsonObject = try {
        Json.parseToJsonElement(line).jsonObject
    } catch (e: IllegalArgumentException) {
        // SerializationException, or not an object.
        throw OllamaConnectionLostException(baseUrl, e)
    }

    /** Blocking. The body of a successful response; the caller closes it. */
    private fun send(request: HttpRequest): InputStream {
        val response = try {
            http.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: ConnectException) {
            throw OllamaUnavailableException(baseUrl, e)
        } catch (e: HttpConnectTimeoutException) {
            throw OllamaUnavailableException(baseUrl, e)
        } catch (_: HttpTimeoutException) {
            throw OllamaTimeoutException(baseUrl, "didn't start answering in ${request.timeout().map { it.toKotlinDuration() }.orElse(null)}")
        } catch (e: IOException) {
            // The JDK wraps a refused connection in a plain IOException on some platforms.
            if (e.cause is ConnectException) throw OllamaUnavailableException(baseUrl, e)
            throw OllamaConnectionLostException(baseUrl, e)
        }
        if (response.statusCode() == 200) return response.body()
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            response.body().close()
            throw OllamaAccessDeniedException(baseUrl, response.statusCode())
        }
        val text = response.body().use { it.readBytes().decodeToString() }
        val message = runCatching { Json.parseToJsonElement(text).jsonObject.error() }.getOrNull()
        throw message?.let(::ollamaError) ?: OllamaException("Ollama answered HTTP ${response.statusCode()}")
    }

    /** A request to [path] at the current URL, with the API key when there is one. */
    private fun request(path: String): HttpRequest.Builder {
        val builder = HttpRequest.newBuilder(URI.create(baseUrl.trimEnd('/') + path))
        apiKey()?.trim()?.takeIf { it.isNotEmpty() }?.let { builder.header("Authorization", "Bearer $it") }
        return builder
    }

    private fun JsonObject.error(): String? = this["error"]?.jsonPrimitive?.contentOrNull

    /**
     * The exception for Ollama's error [message]. A prompt too long for the context comes as e.g.
     * `{"error":{"code":400,"message":"request (9759 tokens) exceeds the available context size
     * (8192 tokens), …","type":"exceed_context_size_error","n_prompt_tokens":9759,"n_ctx":8192}}`.
     */
    private fun ollamaError(message: String): OllamaException {
        if ("exceed_context_size_error" !in message && "exceeds the available context size" !in message) return OllamaException(message)
        val promptTokens = (promptTokensField.find(message) ?: requestTokens.find(message))?.groupValues?.get(1)?.toIntOrNull()
        return OllamaContextExceededException(message, promptTokens)
    }

    companion object {
        private val promptTokensField = Regex(""""n_prompt_tokens"\s*:\s*(\d+)""")
        private val requestTokens = Regex("""request \((\d+) tokens\)""")

        const val DEFAULT_URL = "http://localhost:11434"
    }
}
