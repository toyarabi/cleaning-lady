package cleaninglady.core.extraction

import cleaninglady.core.ollama.OllamaClient
import cleaninglady.core.ollama.OllamaConnectionLostException
import cleaninglady.core.ollama.OllamaException
import cleaninglady.core.ollama.OllamaReplyCutOffException
import cleaninglady.core.ollama.OllamaUnavailableException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Ollama answering every chat with [reply], piece by piece. */
internal class FakeOllama(
    private val models: List<String> = listOf("qwen3:8b", "glm-ocr:q8_0"),
    private val reply: List<String>,
    private val unavailable: Boolean = false,
    /** Ends the reply as Ollama does when it hits the token limit. */
    private val cutOff: Boolean = false,
    /** Ends the reply with this error, as Ollama sends it mid-stream. */
    private val errorAtEnd: String? = null,
    /** The connection breaks after the reply's pieces, as when Ollama quits mid-answer. */
    private val connectionLost: Boolean = false,
) : OllamaClient {
    override val baseUrl = "http://localhost:11434"
    val calls = mutableListOf<Call>()
    var piecesSent = 0

    override suspend fun models(): List<String> {
        if (unavailable) throw OllamaUnavailableException(baseUrl)
        return models
    }

    override suspend fun version(): String {
        if (unavailable) throw OllamaUnavailableException(baseUrl)
        return "0.33.3"
    }

    override fun chat(
        model: String,
        prompt: String,
        images: List<ByteArray>,
        maxTokens: Int?,
        contextTokens: Int?,
    ): Flow<String> = flow {
        if (unavailable) throw OllamaUnavailableException(baseUrl)
        calls += Call(model, prompt, images, contextTokens)
        for (piece in reply) {
            piecesSent++
            emit(piece)
        }
        if (cutOff) throw OllamaReplyCutOffException()
        errorAtEnd?.let { throw OllamaException(it) }
        if (connectionLost) throw OllamaConnectionLostException(baseUrl, java.io.IOException("Connection reset"))
    }

    override suspend fun chatJson(model: String, system: String, prompt: String, schema: String, maxTokens: Int, contextTokens: Int, topLogprobs: Int) =
        error("Extraction never asks for JSON")

    class Call(val model: String, val prompt: String, val images: List<ByteArray>, val contextTokens: Int?)
}
