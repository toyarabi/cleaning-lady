package cleaninglady.core.ollama

import kotlinx.coroutines.flow.Flow

/**
 * Talks to an Ollama server over its HTTP API. The app doesn't start Ollama: it must already be
 * running (the Ollama app does so at login), otherwise every call fails with
 * [OllamaUnavailableException].
 */
interface OllamaClient {
    /** Where Ollama listens, e.g. "http://localhost:11434". */
    val baseUrl: String

    /** Names of the installed models, e.g. "glm-ocr:q8_0". */
    suspend fun models(): List<String>

    /** The server's Ollama version, e.g. "0.33.3". */
    suspend fun version(): String

    /**
     * Sends [prompt] with [images] (PNG or JPEG bytes) to [model] as one user message and streams
     * the reply piece by piece. Stopping the collection early (cancel, `take`) ends the request,
     * which stops the model. [maxTokens] caps the reply's length. [contextTokens] is the context
     * window for this request (prompt, images and reply together); Ollama's default is only 4096,
     * which one page image nearly fills.
     *
     * When the reply hits either limit, the flow fails with [OllamaReplyCutOffException] after the
     * last piece, so the caller keeps what it received and knows it's incomplete.
     */
    fun chat(
        model: String,
        prompt: String,
        images: List<ByteArray> = emptyList(),
        maxTokens: Int? = null,
        contextTokens: Int? = null,
    ): Flow<String>

    /**
     * Asks [model] for a JSON answer that follows [schema] (a JSON Schema object, as JSON text):
     * Ollama constrains the reply to it. [system] and [prompt] go as the system and user message.
     * The answer is repeatable: temperature 0 and a fixed seed. Thinking is off.
     *
     * With [topLogprobs] > 0 each token of the reply comes with its probability and that many
     * alternatives the model weighed at that point (see [JsonReply.tokens]).
     *
     * @throws OllamaReplyCutOffException when the reply reached [maxTokens] or [contextTokens].
     * @throws OllamaContextExceededException when the prompt alone doesn't fit in [contextTokens].
     */
    suspend fun chatJson(
        model: String,
        system: String,
        prompt: String,
        schema: String,
        maxTokens: Int,
        contextTokens: Int,
        topLogprobs: Int = 0,
    ): JsonReply
}

/** What [OllamaClient.chatJson] gives. */
data class JsonReply(
    /** The JSON text. */
    val content: String,
    /** The reply's tokens in order; their [TokenLogprob.token]s joined are [content]. Empty without logprobs. */
    val tokens: List<TokenLogprob>,
    /** How many tokens the prompt took after Ollama fitted it into the context; null when not reported. */
    val promptTokens: Int?,
)

/** One token of a reply and how likely the model found it and its alternatives. */
data class TokenLogprob(
    val token: String,
    /** Natural log of its probability. */
    val logprob: Double,
    /** The most likely tokens at this point, this one included, most likely first. */
    val top: List<Alternative>,
) {
    data class Alternative(val token: String, val logprob: Double)
}

/** Nothing answers at [OllamaClient.baseUrl]: Ollama isn't installed or isn't running. */
class OllamaUnavailableException(baseUrl: String, cause: Throwable? = null) :
    Exception("Ollama isn’t running at $baseUrl", cause)

/** Ollama answered with an error, e.g. a model that isn't installed. */
open class OllamaException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Ollama didn't answer: no reply within the first-reply limit, or nothing more for the idle limit mid-reply.
 * Every further request would most likely wait the same way, so a run stops instead of waiting on each file.
 */
class OllamaTimeoutException(baseUrl: String, what: String) : OllamaException("Ollama at $baseUrl $what")

/**
 * The connection to Ollama broke during a request (Ollama quit or restarted, the reply was cut off, or it sent
 * something that isn't its JSON). Not a plain IOException, so a caller reading its own file doesn't take it for
 * a damaged file; nothing about the document is known, so it is tried again next run.
 */
class OllamaConnectionLostException(baseUrl: String, cause: Throwable) :
    OllamaException("Lost the connection to Ollama at $baseUrl: ${cause.message ?: cause::class.simpleName}", cause)

/**
 * The server answered HTTP 401 or 403: it wants an API key, or refused the one sent (Settings →
 * Ollama). Every further request would fail the same way, so a run stops instead of skipping files.
 */
class OllamaAccessDeniedException(baseUrl: String, val status: Int) :
    OllamaException("The server at $baseUrl refused access (HTTP $status): check the API key in Settings")

/** The model stopped because the reply reached the token or context limit, not because it was done. */
class OllamaReplyCutOffException : OllamaException("The reply reached the token limit and was cut off")

/**
 * The prompt doesn't fit in the context window asked for, so Ollama refused it. [promptTokens] is
 * how many tokens it took, when Ollama said so.
 */
class OllamaContextExceededException(message: String, val promptTokens: Int?) : OllamaException(message)
