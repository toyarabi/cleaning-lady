package cleaninglady.core.classification

import cleaninglady.core.classification.DocumentClassifier.Companion.key
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.defaultDescription
import cleaninglady.core.ollama.JsonReply
import cleaninglady.core.ollama.OllamaClient
import cleaninglady.core.ollama.OllamaContextExceededException
import cleaninglady.core.ollama.OllamaException
import cleaninglady.core.ollama.OllamaUnavailableException
import cleaninglady.core.ollama.TokenLogprob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DocumentClassifierTest {

    /** Ollama answering every JSON request with [reply]. */
    private class FakeOllama(
        private val reply: JsonReply = JsonReply("{}", emptyList(), null),
        private val models: List<String> = listOf(DocumentClassifier.DEFAULT_MODEL),
        private val unavailable: Boolean = false,
        /** Thrown instead of answering, one per request, before [reply] is given. */
        private val tooLong: MutableList<OllamaContextExceededException> = mutableListOf(),
    ) : OllamaClient {
        override val baseUrl = "http://localhost:11434"
        val calls = mutableListOf<Call>()

        override suspend fun models(): List<String> {
            if (unavailable) throw OllamaUnavailableException(baseUrl)
            return models
        }

        override suspend fun version() = "0.33.3"

        override fun chat(model: String, prompt: String, images: List<ByteArray>, maxTokens: Int?, contextTokens: Int?): Flow<String> = emptyFlow()

        override suspend fun chatJson(model: String, system: String, prompt: String, schema: String, maxTokens: Int, contextTokens: Int, topLogprobs: Int): JsonReply {
            if (unavailable) throw OllamaUnavailableException(baseUrl)
            calls += Call(model, system, prompt, schema, contextTokens)
            tooLong.removeFirstOrNull()?.let { throw it }
            return reply
        }

        class Call(val model: String, val system: String, val prompt: String, val schema: String, val contextTokens: Int)
    }

    /** A reply whose tokens spell [pieces]; the type value's first token has [alternatives] (token to probability). */
    private fun reply(vararg pieces: String, alternatives: Map<Int, Map<String, Double>> = emptyMap(), promptTokens: Int? = 900) = JsonReply(
        content = pieces.joinToString(""),
        tokens = pieces.mapIndexed { i, piece ->
            val top = alternatives[i]?.map { (t, p) -> TokenLogprob.Alternative(t, ln(p)) } ?: listOf(TokenLogprob.Alternative(piece, 0.0))
            TokenLogprob(piece, top.first().logprob, top)
        },
        promptTokens = promptTokens,
    )

    private val invoice = "Faktura VAT nr 12/03/2026\nData wystawienia: 04.03.2026\nTermin płatności: 18.03.2026\nLuxMed, konsultacja 250,00 zł"

    @Test
    fun classifiesAndReadsTypeDateReasonAndConfidence() = runTest {
        val ollama = FakeOllama(
            reply(
                "{\"type\": \"", "un", "classified\", \"date\": \"2026-03-04\", \"reason\": \"An invoice.\"}",
                alternatives = mapOf(1 to mapOf("un" to 0.58, "med" to 0.40, "x" to 0.02)),
            ),
        )

        val result = DocumentClassifier(ollama).classify(invoice, "faktura.pdf", image = false)

        assertEquals(DocumentType.UNCLASSIFIED, result.type)
        assertEquals(0.58 / 0.98, result.confidence!!, 1e-9)
        assertEquals(LocalDate(2026, 3, 4), result.date)
        assertEquals(listOf(LocalDate(2026, 3, 4), LocalDate(2026, 3, 18)), result.dates.map { it.date })
        assertEquals("An invoice.", result.reason)
        assertEquals(false, result.trimmed)
        assertEquals(false, result.overflow)
        assertEquals(DocumentClassifier.DEFAULT_MODEL, result.model)
    }

    @Test
    fun theSystemPromptHasTheSettingsDescriptionsOnOneLineEach() = runTest {
        val ollama = FakeOllama(reply("{\"type\":\"invoice\",\"date\":\"none\",\"reason\":\"\"}"))
        val descriptions = DocumentType.entries.associateWith { it.defaultDescription } +
            mapOf(DocumentType("INVOICE") to "invoices\n  and bills", DocumentType("MEDICAL") to " ")

        DocumentClassifier(ollama, descriptions = { descriptions }).classify(invoice, "faktura.pdf", image = false)

        val system = ollama.calls.single().system
        assertTrue("- invoice: invoices and bills\n" in system)
        // A blank description falls back to the default.
        assertTrue("- medical: ${DocumentType("MEDICAL").defaultDescription}\n" in system)
        assertTrue("Answer in JSON." in system)
    }

    @Test
    fun sendsTheTextTheNumberedDatesAndASchemaWithTypeFirst() = runTest {
        val ollama = FakeOllama(reply("{\"type\":\"medical\",\"date\":\"none\",\"reason\":\"\"}"), models = listOf("gemma3:4b"))

        DocumentClassifier(ollama, model = { "gemma3:4b" }).classify(invoice, "faktura.pdf", image = false)

        val call = ollama.calls.single()
        assertEquals("gemma3:4b", call.model)
        assertTrue(invoice in call.prompt)
        assertTrue("- 2026-03-04 — Data wystawienia: 04.03.2026" in call.prompt)
        assertTrue("- 2026-03-18 — Termin płatności: 18.03.2026" in call.prompt)
        assertTrue("- insurance: policies, certificates and claims from insurance companies.\n" in call.system)
        val schema = Json.parseToJsonElement(call.schema).jsonObject
        val properties = schema["properties"]!!.jsonObject
        assertEquals(listOf("type", "date", "reason"), properties.keys.toList())
        assertEquals((DocumentType.entries - DocumentType.PHOTO).map { it.key }, properties["type"]!!.jsonObject["enum"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("2026-03-04", "2026-03-18", "none"), properties["date"]!!.jsonObject["enum"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(DocumentClassifier.CONTEXT_TOKENS, call.contextTokens)
    }

    @Test
    fun aDocumentWithoutDatesSaysSoAndGetsNoDate() = runTest {
        val ollama = FakeOllama(reply("{\"type\":\"medical\",\"date\":\"2026-01-01\",\"reason\":\"\"}"))

        val result = DocumentClassifier(ollama).classify("Wynik badania krwi", "wynik.jpg", image = true)

        assertTrue("(none)" in ollama.calls.single().prompt)
        assertEquals(emptyList(), result.dates)
        assertNull(result.date)
    }

    @Test
    fun noneMeansNoDate() = runTest {
        val result = DocumentClassifier(FakeOllama(reply("{\"type\":\"official\",\"date\":\"none\",\"reason\":\"\"}"))).classify(invoice, "x", image = false)

        assertNull(result.date)
    }

    @Test
    fun aLongTextIsSentAsItsStartAndEnd() = runTest {
        val ollama = FakeOllama(reply("{\"type\":\"official\",\"date\":\"none\",\"reason\":\"\"}"))
        val text = "A".repeat(9_000) + "B".repeat(3_000) + "C".repeat(1_000)

        val result = DocumentClassifier(ollama).classify(text, "long.pdf", image = false)

        val prompt = ollama.calls.single().prompt
        assertTrue(result.trimmed)
        assertTrue("A".repeat(8_000) + "\n[…]\n" + "B".repeat(1_000) + "C".repeat(1_000) in prompt)
        assertTrue("A".repeat(8_001) !in prompt)
    }

    @Test
    fun aTextTooLongForTheContextIsSentAgainShorter() = runTest {
        val ollama = FakeOllama(
            reply("{\"type\":\"official\",\"date\":\"none\",\"reason\":\"\"}"),
            tooLong = mutableListOf(OllamaContextExceededException("too long", promptTokens = 20_000)),
        )
        val text = "1".repeat(10_000)

        val result = DocumentClassifier(ollama).classify(text, "table.pdf", image = false)

        assertEquals(DocumentType("OFFICIAL"), result.type)
        assertTrue(result.trimmed)
        val (first, second) = ollama.calls
        assertTrue("1".repeat(10_000) in first.prompt)
        val sent = DocumentClassifier.shrunk(10_000, 20_000)
        assertEquals((10_000 * (DocumentClassifier.CONTEXT_TOKENS - DocumentClassifier.MAX_TOKENS) * 0.8 / 20_000).toInt(), sent)
        assertTrue(DocumentClassifier.trim(text, sent) in second.prompt)
        assertTrue("1".repeat(sent) !in second.prompt)
    }

    @Test
    fun aTextStillTooLongIsGivenUpAfterOneRetry() = runTest {
        val tooLong = { OllamaContextExceededException("too long", promptTokens = null) }
        val ollama = FakeOllama(tooLong = mutableListOf(tooLong(), tooLong(), tooLong()))

        assertFailsWith<OllamaContextExceededException> { DocumentClassifier(ollama).classify("abc ".repeat(1_000), "x", image = false) }
        assertEquals(2, ollama.calls.size)
        assertTrue("abc ".repeat(1_000) !in ollama.calls[1].prompt)
    }

    @Test
    fun shrinkingAlwaysSendsLess() {
        assertEquals(500, DocumentClassifier.shrunk(1_000, null))
        assertEquals(999, DocumentClassifier.shrunk(1_000, 1))
        assertEquals(1, DocumentClassifier.shrunk(1_000, Int.MAX_VALUE))
    }

    @Test
    fun aPromptThatFillsTheContextIsFlagged() = runTest {
        val result = DocumentClassifier(FakeOllama(reply("{\"type\":\"official\",\"date\":\"none\",\"reason\":\"\"}", promptTokens = 16_200))).classify(invoice, "x", image = false)

        assertTrue(result.overflow)
    }

    @Test
    fun noLogprobsMeansNoConfidence() = runTest {
        val result = DocumentClassifier(FakeOllama(JsonReply("{\"type\":\"official\",\"date\":\"none\",\"reason\":\"\"}", emptyList(), null))).classify(invoice, "x", image = false)

        assertEquals(DocumentType("OFFICIAL"), result.type)
        assertNull(result.confidence)
    }

    @Test
    fun anUnknownTypeOrBrokenJsonFails() = runTest {
        assertFailsWith<OllamaException> { DocumentClassifier(FakeOllama(reply("{\"type\":\"receipt\"}"))).classify(invoice, "x", image = false) }
        assertFailsWith<OllamaException> { DocumentClassifier(FakeOllama(reply("{\"type\": \"med"))).classify(invoice, "x", image = false) }
        Unit
    }

    @Test
    fun blankTextIsNotSent() = runTest {
        val ollama = FakeOllama()

        assertFailsWith<IllegalArgumentException> { DocumentClassifier(ollama).classify("  \n", "empty.pdf", image = false) }
        assertEquals(0, ollama.calls.size)
    }

    @Test
    fun onlyAnImageCanBeAPhoto() = runTest {
        val ollama = FakeOllama(reply("{\"type\":\"photo\",\"date\":\"none\",\"reason\":\"A street.\"}"))

        val result = DocumentClassifier(ollama).classify("SKLEP OTWARTY", "IMG_1234.jpg", image = true)

        assertEquals(DocumentType.PHOTO, result.type)
        val call = ollama.calls.single()
        assertTrue("- photo: ${DocumentType.PHOTO.defaultDescription}\n" in call.system)
        val types = Json.parseToJsonElement(call.schema).jsonObject["properties"]!!.jsonObject["type"]!!.jsonObject["enum"]!!.jsonArray
        assertTrue(types.any { it.jsonPrimitive.content == "photo" })

        val pdf = FakeOllama(reply("{\"type\":\"photo\",\"date\":\"none\",\"reason\":\"\"}"))
        // A PDF is never offered the type, so a photo answer is unusable.
        assertFailsWith<OllamaException> { DocumentClassifier(pdf).classify(invoice, "scan.pdf", image = false) }
        assertTrue("- photo:" !in pdf.calls.single().system)
    }

    @Test
    fun ensureAvailableChecksTheModelIsInstalled() = runTest {
        DocumentClassifier(FakeOllama()).ensureAvailable()
        DocumentClassifier(FakeOllama(models = listOf("gemma3:latest")), model = { "gemma3" }).ensureAvailable()

        val e = assertFailsWith<OllamaException> { DocumentClassifier(FakeOllama(models = listOf("glm-ocr:q8_0"))).ensureAvailable() }
        assertEquals("The ${DocumentClassifier.DEFAULT_MODEL} model isn’t installed in Ollama (install it with: ollama pull ${DocumentClassifier.DEFAULT_MODEL})", e.message)
        assertFailsWith<OllamaUnavailableException> { DocumentClassifier(FakeOllama(unavailable = true)).ensureAvailable() }
        Unit
    }

    @Test
    fun aModelNameWithoutTagUsesTheInstalledTagAsGlmOcrDoes() = runTest {
        // Before, only "name" or "name:latest" counted, and the request went to the bare name, which Ollama refuses.
        val ollama = FakeOllama(reply("{\"type\":\"invoice\",\"date\":\"none\",\"reason\":\"\"}"), models = listOf("qwen3:8b"))
        val classifier = DocumentClassifier(ollama, model = { "qwen3" })

        classifier.ensureAvailable()
        val result = classifier.classify(invoice, "faktura.pdf", image = false)

        assertEquals("qwen3:8b", ollama.calls.single().model)
        assertEquals("qwen3:8b", result.model)
    }

    @Test
    fun confidenceCountsAlternativesThatIncludeTheOpeningQuote() {
        // Tokens: `{"type": ` then `"off` (quote and start of the value in one token).
        val r = reply("{\"type\": ", "\"off", "icial\"}", alternatives = mapOf(1 to mapOf("\"off" to 0.7, "\"ins" to 0.2, "\"" to 0.1)))

        assertEquals(0.7 / 0.9, DocumentClassifier.typeConfidence(r, DocumentType("OFFICIAL"))!!, 1e-9)
        assertEquals(0.2 / 0.9, DocumentClassifier.typeConfidence(r, DocumentType("INSURANCE"))!!, 1e-9)
    }

    @Test
    fun anAlternativeThatStartsTwoTypesIsSharedBetweenThem() {
        // "in" could become "insurance" or "invoice".
        val r = reply("{\"type\":\"", "invoice", "\"}", alternatives = mapOf(1 to mapOf("invoice" to 0.6, "in" to 0.4)))

        assertEquals(0.8, DocumentClassifier.typeConfidence(r, DocumentType("INVOICE"))!!, 1e-9)
        assertEquals(0.2, DocumentClassifier.typeConfidence(r, DocumentType("INSURANCE"))!!, 1e-9)
    }

    @Test
    fun aSureModelGivesFullConfidence() {
        val r = reply("{\"type\":\"", "medical", "\"}")

        assertEquals(1.0, DocumentClassifier.typeConfidence(r, DocumentType("MEDICAL")))
    }
}
