package cleaninglady.core.ollama

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** Against a stub server that answers like Ollama. */
class HttpOllamaClientTest {

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val client = HttpOllamaClient("http://127.0.0.1:${server.address.port}")
    private val requests = mutableListOf<String>()

    @AfterTest
    fun tearDown() = server.stop(0)

    private fun answer(path: String, status: Int = 200, vararg lines: String) {
        server.createContext(path) { exchange ->
            synchronized(requests) { requests += exchange.requestBody.readBytes().decodeToString() }
            exchange.respond(status, lines.joinToString("") { "$it\n" })
        }
    }

    private fun HttpExchange.respond(status: Int, body: String) {
        val bytes = body.encodeToByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    @Test
    fun listsInstalledModels() = runBlocking {
        answer("/api/tags", 200, """{"models":[{"name":"glm-ocr:q8_0","size":1},{"name":"qwen3:8b"}]}""")

        assertEquals(listOf("glm-ocr:q8_0", "qwen3:8b"), client.models())
    }

    @Test
    fun readsTheVersion() = runBlocking {
        answer("/api/version", 200, """{"version":"0.33.3"}""")

        assertEquals("0.33.3", client.version())
    }

    @Test
    fun aServerWithoutVersionIsNotOllama() = runBlocking {
        answer("/api/version", 200, """{"name":"something else"}""")

        assertFailsWith<OllamaException> { client.version() }
        Unit
    }

    @Test
    fun aChangedUrlAppliesToTheNextRequest() = runBlocking {
        answer("/api/version", 200, """{"version":"0.33.3"}""")
        val closedPort = ServerSocket(0).use { it.localPort }
        var url = "http://127.0.0.1:$closedPort"
        val switching = HttpOllamaClient({ url })

        assertFailsWith<OllamaUnavailableException> { switching.version() }
        url = "http://127.0.0.1:${server.address.port}"
        assertEquals("0.33.3", switching.version())
    }

    @Test
    fun chatStreamsThePiecesAndSendsPromptImagesAndLimit() = runBlocking {
        answer(
            "/api/chat", 200,
            """{"message":{"role":"assistant","content":"Invoice"},"done":false}""",
            """{"message":{"role":"assistant","content":" 2026"},"done":false}""",
            """{"message":{"role":"assistant","content":""},"done":true,"eval_count":2}""",
        )

        val pieces = client.chat("glm-ocr:q8_0", "Text Recognition:", listOf(byteArrayOf(1, 2, 3)), maxTokens = 100, contextTokens = 16384).toList()

        assertEquals(listOf("Invoice", " 2026"), pieces)
        val sent = Json.parseToJsonElement(requests.single()).jsonObject
        assertEquals("glm-ocr:q8_0", sent["model"]!!.jsonPrimitive.content)
        val message = sent["messages"]!!.jsonArray.single().jsonObject
        assertEquals("Text Recognition:", message["content"]!!.jsonPrimitive.content)
        assertEquals(Base64.encode(byteArrayOf(1, 2, 3)), message["images"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals(100, sent["options"]!!.jsonObject["num_predict"]!!.jsonPrimitive.int)
        assertEquals(16384, sent["options"]!!.jsonObject["num_ctx"]!!.jsonPrimitive.int)
    }

    @Test
    fun aReplyStoppedByTheTokenLimitFailsAfterItsPieces() = runBlocking {
        answer(
            "/api/chat", 200,
            """{"message":{"content":"w"},"done":false}""",
            """{"message":{"content":" dniu"},"done":false}""",
            """{"message":{"content":""},"done":true,"done_reason":"length"}""",
        )
        val pieces = mutableListOf<String>()

        // A slow collector: the reply is read to its end before the first piece is handled.
        assertFailsWith<OllamaReplyCutOffException> { client.chat("m", "p").collect { delay(200); pieces += it } }
        assertEquals(listOf("w", " dniu"), pieces)
    }

    @Test
    fun aReplyCanBeStoppedEarly() = runBlocking {
        answer("/api/chat", 200, *Array(50) { """{"message":{"content":"x"},"done":false}""" })

        assertEquals(listOf("x", "x"), client.chat("m", "p").take(2).toList())
    }

    @Test
    fun anErrorAnswerBecomesOllamaException() = runBlocking {
        answer("/api/chat", 404, """{"error":"model \"glm-ocr\" not found, try pulling it first"}""")

        val e = assertFailsWith<OllamaException> { client.chat("glm-ocr", "p").toList() }
        assertEquals("model \"glm-ocr\" not found, try pulling it first", e.message)
    }

    @Test
    fun anErrorInTheStreamBecomesOllamaException() = runBlocking {
        answer("/api/chat", 200, """{"message":{"content":"a"},"done":false}""", """{"error":"out of memory"}""")

        assertEquals("out of memory", assertFailsWith<OllamaException> { client.chat("m", "p").toList() }.message)
    }

    @Test
    fun aConnectionCutMidReplyIsConnectionLostNotAPlainIoException() = runBlocking {
        server.createContext("/api/chat") { exchange ->
            val line = """{"message":{"content":"a"},"done":false}""" + "\n"
            // Promises more than it sends, then closes: the reply ends mid-way, as when Ollama quits.
            exchange.sendResponseHeaders(200, line.length + 1000L)
            exchange.responseBody.write(line.encodeToByteArray())
            exchange.responseBody.flush()
            exchange.close()
        }

        assertFailsWith<OllamaConnectionLostException> { client.chat("m", "p").toList() }
        assertFailsWith<OllamaConnectionLostException> { client.chatJson("m", "s", "p", "{}", 10, 100, 0) }
        Unit
    }

    @Test
    fun aReplyThatStopsMidWayTimesOutInsteadOfHanging() = runBlocking {
        val hold = java.util.concurrent.CountDownLatch(1)
        server.createContext("/api/chat") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write(("""{"message":{"content":"a"},"done":false}""" + "\n").encodeToByteArray())
            exchange.responseBody.flush()
            // Ollama hangs: nothing more until the test ends.
            hold.await(10, java.util.concurrent.TimeUnit.SECONDS)
            exchange.close()
        }
        val impatient = HttpOllamaClient("http://127.0.0.1:${server.address.port}", idleTimeout = 300.milliseconds)
        val started = System.currentTimeMillis()

        val pieces = mutableListOf<String>()
        assertFailsWith<OllamaTimeoutException> { impatient.chat("m", "p").collect { pieces += it } }

        assertEquals(listOf("a"), pieces)
        assertTrue(System.currentTimeMillis() - started < 5_000, "took ${System.currentTimeMillis() - started} ms")
        hold.countDown()
    }

    @Test
    fun stoppingWhileOllamaHangsEndsAtOnce() = runBlocking {
        val hold = java.util.concurrent.CountDownLatch(1)
        server.createContext("/api/chat") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write(("""{"message":{"content":"a"},"done":false}""" + "\n").encodeToByteArray())
            exchange.responseBody.flush()
            hold.await(10, java.util.concurrent.TimeUnit.SECONDS)
            exchange.close()
        }
        val started = System.currentTimeMillis()

        val job = launch(kotlinx.coroutines.Dispatchers.Default) { client.chat("m", "p").collect {} }
        kotlinx.coroutines.delay(300)
        job.cancel()
        job.join()

        assertTrue(System.currentTimeMillis() - started < 5_000, "took ${System.currentTimeMillis() - started} ms")
        hold.countDown()
    }

    @Test
    fun aReplyThatNeverStartsTimesOut() = runBlocking {
        val hold = java.util.concurrent.CountDownLatch(1)
        server.createContext("/api/chat") { exchange ->
            hold.await(10, java.util.concurrent.TimeUnit.SECONDS)
            exchange.close()
        }
        val impatient = HttpOllamaClient("http://127.0.0.1:${server.address.port}", firstReplyTimeout = 300.milliseconds)

        assertFailsWith<OllamaTimeoutException> { impatient.chatJson("m", "s", "p", "{}", 10, 100, 0) }
        hold.countDown()
    }

    @Test
    fun aLineCutOffMidJsonIsConnectionLost() = runBlocking {
        answer("/api/chat", 200, """{"message":{"content":"a"},"done":false}""", """{"message":{"cont""")

        assertFailsWith<OllamaConnectionLostException> { client.chat("m", "p").toList() }
        Unit
    }

    @Test
    fun chatJsonSendsSchemaAndOptionsAndCollectsTheLogprobs() = runBlocking {
        answer(
            "/api/chat", 200,
            """{"message":{"content":"{\"type\":"},"done":false,"logprobs":[{"token":"{\"type\":","logprob":-0.01,"top_logprobs":[{"token":"{\"type\":","logprob":-0.01}]}]}""",
            """{"message":{"content":"\"medical\"}"},"done":false,"logprobs":[{"token":"\"medical\"}","logprob":-0.5,"top_logprobs":[{"token":"\"medical\"}","logprob":-0.5},{"token":"\"off","logprob":-1.2}]}]}""",
            """{"message":{"content":""},"done":true,"done_reason":"stop","prompt_eval_count":812}""",
        )

        val reply = client.chatJson("qwen3:4b", "You classify.", "Wynik badania krwi", """{"type":"object"}""", maxTokens = 300, contextTokens = 8192, topLogprobs = 5)

        assertEquals("""{"type":"medical"}""", reply.content)
        assertEquals(reply.content, reply.tokens.joinToString("") { it.token })
        assertEquals(listOf("\"medical\"}", "\"off"), reply.tokens[1].top.map { it.token })
        assertEquals(-1.2, reply.tokens[1].top[1].logprob)
        assertEquals(812, reply.promptTokens)
        val sent = Json.parseToJsonElement(requests.single()).jsonObject
        assertEquals("object", sent["format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("false", sent["think"]!!.jsonPrimitive.content)
        assertEquals(5, sent["top_logprobs"]!!.jsonPrimitive.int)
        assertEquals(listOf("system", "user"), sent["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content })
        val options = sent["options"]!!.jsonObject
        assertEquals(0, options["temperature"]!!.jsonPrimitive.int)
        assertEquals(8192, options["num_ctx"]!!.jsonPrimitive.int)
    }

    @Test
    fun chatJsonWithoutLogprobsAsksForNone() = runBlocking {
        answer("/api/chat", 200, """{"message":{"content":"{}"},"done":true}""")

        val reply = client.chatJson("m", "s", "p", "{}", maxTokens = 10, contextTokens = 100)

        assertEquals("{}", reply.content)
        assertEquals(emptyList(), reply.tokens)
        assertEquals(null, Json.parseToJsonElement(requests.single()).jsonObject["logprobs"])
    }

    @Test
    fun chatJsonCutOffFails() = runBlocking {
        answer("/api/chat", 200, """{"message":{"content":"{\"reason\":\"aaa"},"done":true,"done_reason":"length"}""")

        assertFailsWith<OllamaReplyCutOffException> { client.chatJson("m", "s", "p", "{}", maxTokens = 10, contextTokens = 100) }
        Unit
    }

    @Test
    fun aPromptTooLongForTheContextSaysHowManyTokensItTook() = runBlocking {
        answer(
            "/api/chat", 400,
            """{"error":"{\"error\":{\"code\":400,\"message\":\"request (9759 tokens) exceeds the available context size (8192 tokens), try increasing it\",\"type\":\"exceed_context_size_error\",\"n_prompt_tokens\":9759,\"n_ctx\":8192}}"}""",
        )

        val e = assertFailsWith<OllamaContextExceededException> { client.chatJson("m", "s", "p", "{}", maxTokens = 10, contextTokens = 8192) }
        assertEquals(9759, e.promptTokens)
    }

    @Test
    fun nothingListeningMeansUnavailable() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val closed = HttpOllamaClient("http://127.0.0.1:$port")

        val e = assertFailsWith<OllamaUnavailableException> { closed.models() }
        assertEquals("Ollama isn’t running at http://127.0.0.1:$port", e.message)
        assertFailsWith<OllamaUnavailableException> { closed.chat("m", "p").toList() }
        assertFailsWith<OllamaUnavailableException> { closed.version() }
        Unit
    }

    @Test
    fun anApiKeyGoesAsBearerHeaderOnEveryRequest() = runBlocking {
        val auth = mutableListOf<String?>()
        for (path in listOf("/api/tags", "/api/version", "/api/chat")) {
            server.createContext(path) { exchange ->
                synchronized(auth) { auth += exchange.requestHeaders.getFirst("Authorization") }
                exchange.respond(
                    200,
                    when (path) {
                        "/api/tags" -> """{"models":[]}"""
                        "/api/version" -> """{"version":"0.33.3"}"""
                        else -> """{"message":{"content":"{}"},"done":true,"done_reason":"stop"}""" + "\n"
                    },
                )
            }
        }
        val keyed = HttpOllamaClient({ "http://127.0.0.1:${server.address.port}" }, apiKey = { " sk-test.123 " })

        keyed.models()
        keyed.version()
        keyed.chat("m", "p").toList()
        keyed.chatJson("m", "s", "p", "{}", maxTokens = 10, contextTokens = 100)

        assertEquals<List<String?>>(List(4) { "Bearer sk-test.123" }, auth)
    }

    @Test
    fun withoutApiKeyNoAuthorizationHeader() = runBlocking {
        var auth: String? = "not asked"
        server.createContext("/api/tags") { exchange ->
            auth = exchange.requestHeaders.getFirst("Authorization")
            exchange.respond(200, """{"models":[]}""")
        }
        HttpOllamaClient({ "http://127.0.0.1:${server.address.port}" }, apiKey = { "  " }).models()

        assertNull(auth)
    }

    @Test
    fun a401Or403MeansAccessDeniedWithoutTheKeyInTheMessage() = runBlocking {
        answer("/api/tags", 401, """{"error":"missing API key"}""")
        answer("/api/chat", 403, """{"error":"forbidden"}""")
        val keyed = HttpOllamaClient({ "http://127.0.0.1:${server.address.port}" }, apiKey = { "secret-key" })

        val tags = assertFailsWith<OllamaAccessDeniedException> { keyed.models() }
        assertEquals(401, tags.status)
        assertEquals(
            "The server at http://127.0.0.1:${server.address.port} refused access (HTTP 401): check the API key in Settings",
            tags.message,
        )
        val chat = assertFailsWith<OllamaAccessDeniedException> { keyed.chat("m", "p").toList() }
        assertEquals(403, chat.status)
        assertFalse("secret-key" in chat.message.orEmpty())
    }
}
