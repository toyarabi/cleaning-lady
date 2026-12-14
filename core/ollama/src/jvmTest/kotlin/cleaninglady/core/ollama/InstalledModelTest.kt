package cleaninglady.core.ollama

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class InstalledModelTest {
    @Test
    fun theNameItselfThenLatestThenAnyTag() {
        assertEquals("glm-ocr", InstalledModel.find(listOf("glm-ocr:q8_0", "glm-ocr"), "glm-ocr"))
        assertEquals("glm-ocr:latest", InstalledModel.find(listOf("glm-ocr:q8_0", "glm-ocr:latest"), "glm-ocr"))
        assertEquals("glm-ocr:q8_0", InstalledModel.find(listOf("qwen3:8b", "glm-ocr:q8_0"), "glm-ocr"))
        assertEquals("qwen3:8b", InstalledModel.find(listOf("qwen3:8b"), "qwen3:8b"))
        // Not a prefix of another model's name.
        assertNull(InstalledModel.find(listOf("glm-ocr-large:latest"), "glm-ocr"))
    }

    private class Models(var installed: List<String>) : OllamaClient {
        var asked = 0
        override val baseUrl = "http://localhost:11434"
        override suspend fun models(): List<String> = installed.also { asked++ }
        override suspend fun version() = "0.33.3"
        override fun chat(model: String, prompt: String, images: List<ByteArray>, maxTokens: Int?, contextTokens: Int?): Flow<String> = emptyFlow()
        override suspend fun chatJson(model: String, system: String, prompt: String, schema: String, maxTokens: Int, contextTokens: Int, topLogprobs: Int) = error("not used")
    }

    @Test
    fun theTagIsLookedUpOncePerNameUntilForgotten() = runTest {
        val client = Models(listOf("glm-ocr:q8_0", "qwen3:8b"))
        var setting = "glm-ocr"
        val model = InstalledModel(client) { setting }

        assertEquals("glm-ocr:q8_0", model.tag())
        assertEquals("glm-ocr:q8_0", model.tag())
        assertEquals(1, client.asked)
        setting = "qwen3"
        assertEquals("qwen3:8b", model.tag())
        assertEquals(2, client.asked)

        client.installed = emptyList()
        model.forget()
        val e = assertFailsWith<OllamaException> { model.tag() }
        assertEquals("The qwen3 model isn’t installed in Ollama (install it with: ollama pull qwen3)", e.message)
    }
}
