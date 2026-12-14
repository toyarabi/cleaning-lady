package cleaninglady.core.extraction

import cleaninglady.core.testing.fakeHash
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.ollama.OllamaException
import cleaninglady.core.ollama.OllamaReplyCutOffException
import cleaninglady.core.ollama.OllamaUnavailableException
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GlmOcrExtractorTest {

    private val root: Path = Files.createTempDirectory("Photos")

    @AfterTest
    fun tearDown() {
        root.toFile().deleteRecursively()
    }

    private fun image(name: String, width: Int, height: Int, format: String): ExtractionTarget {
        val file = root.resolve(name)
        ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, file.toFile())
        return target(name)
    }

    private fun target(name: String): ExtractionTarget {
        val file = root.resolve(name)
        return ExtractionTarget(fakeHash("1"), name, Files.size(file), Files.getLastModifiedTime(file).toMillis())
    }

    @Test
    fun readsTheTextWithTheInstalledTagOfTheModel() = runBlocking {
        val ollama = FakeOllama(reply = listOf("Rechnung ", "Nr. 2026-0417\n", "Gesamtbetrag 131,97 EUR"))
        val target = image("invoice.jpg", 800, 600, "jpg")

        val result = assertIs<TextExtraction.Text>(GlmOcrExtractor(ollama).extract(root.toString(), target))

        assertEquals("Rechnung Nr. 2026-0417\nGesamtbetrag 131,97 EUR", result.text)
        assertFalse(result.truncated)
        val call = ollama.calls.single()
        assertEquals("glm-ocr:q8_0", call.model)
        assertEquals(GlmOcr.PROMPT, call.prompt)
        // A JPEG within the size limit goes as it is.
        assertContentEquals(Files.readAllBytes(root.resolve("invoice.jpg")), call.images.single())
        // Ollama's default context (4096) leaves a page image almost no room for the text.
        assertTrue(call.contextTokens!! >= 16_384)
    }

    @Test
    fun aChangedModelSettingAppliesToTheNextImage() = runBlocking {
        val ollama = FakeOllama(models = listOf("glm-ocr:q8_0", "glm-ocr:bf16"), reply = listOf("text"))
        var model = "glm-ocr"
        val ocr = GlmOcr(ollama, model = { model })

        ocr.read(ByteArray(1), "first")
        model = "glm-ocr:bf16"
        ocr.read(ByteArray(1), "second")
        model = "llava"

        assertEquals(listOf("glm-ocr:q8_0", "glm-ocr:bf16"), ollama.calls.map { it.model })
        val e = assertFailsWith<OllamaException> { ocr.read(ByteArray(1), "third") }
        assertEquals("The llava model isn’t installed in Ollama (install it with: ollama pull llava)", e.message)
    }

    @Test
    fun aReplyCutOffAtTheTokenLimitIsKeptAsTruncated() = runBlocking {
        val ollama = FakeOllama(reply = listOf("Potwierdzenie przyjęcia wniosku\n", "w dniu 09.01.2017"), cutOff = true)
        val target = image("ceidg.jpeg", 800, 1100, "jpg")

        val result = assertIs<TextExtraction.Text>(GlmOcrExtractor(ollama).extract(root.toString(), target))

        assertEquals("Potwierdzenie przyjęcia wniosku\nw dniu 09.01.2017", result.text)
        assertTrue(result.truncated)
    }

    @Test
    fun aReplyOllamaAbortsForRepeatingKeepsTheTextBeforeTheLoop() = runBlocking {
        // Ollama 0.40 stops a looping model with an error mid-stream; the last line is the loop, cut mid-way.
        val ollama = FakeOllama(
            reply = listOf("Urząd Skarbowy\n", "Decyzja nr 123\n", "Kwota 100 zł\n", "Kwota 100 zł\n", "Kwota 100 zł\n", "Kwota 1"),
            errorAtEnd = "prediction aborted, token repeat limit reached",
        )
        val target = image("decyzja.jpeg", 800, 1100, "jpg")

        val result = assertIs<TextExtraction.Text>(GlmOcrExtractor(ollama).extract(root.toString(), target))

        assertEquals("Urząd Skarbowy\nDecyzja nr 123", result.text)
        assertTrue(result.truncated)
    }

    @Test
    fun aReplyAbortedMidLineKeepsTheWholeLinesBefore() {
        assertEquals("Faktura VAT\nNabywca: Jan", GlmOcr.cleanAborted("Faktura VAT\nNabywca: Jan\n0000000000000000000000"))
        assertEquals("Faktura VAT", GlmOcr.cleanAborted("Faktura VAT\n"))
        assertEquals("", GlmOcr.cleanAborted("------------------"))
    }

    @Test
    fun otherOllamaErrorsStillFail() = runBlocking {
        val ollama = FakeOllama(reply = listOf("x"), errorAtEnd = "model runner has unexpectedly stopped")
        val target = image("x.jpeg", 800, 1100, "jpg")

        assertFailsWith<OllamaException> { GlmOcrExtractor(ollama).extract(root.toString(), target) }
        Unit
    }

    @Test
    fun aLargeImageIsScaledDownAndSentAsPng() = runBlocking {
        val ollama = FakeOllama(reply = listOf("text"))
        val target = image("scan.bmp", 3000, 1500, "bmp")

        GlmOcrExtractor(ollama, maxSide = { 1000 }).extract(root.toString(), target)

        val sent = ImageIO.read(ByteArrayInputStream(ollama.calls.single().images.single()))
        assertEquals(1000 to 500, sent.width to sent.height)
        assertEquals(0x89.toByte(), ollama.calls.single().images.single()[0])
    }

    @Test
    fun aTiltedScanIsSentStraightenedAndTheFileStaysAsItIs() = runBlocking {
        val ollama = FakeOllama(reply = listOf("text"))
        ImageIO.write(Deskew.turned(DeskewTest.textPage(), 12.0, 2048), "png", root.resolve("crooked.png").toFile())
        val before = Files.readAllBytes(root.resolve("crooked.png"))

        GlmOcrExtractor(ollama, maxSide = { 2048 }).extract(root.toString(), target("crooked.png"))

        val sent = ImageIO.read(ByteArrayInputStream(ollama.calls.single().images.single()))
        assertEquals(null, Deskew.tilt(sent), "sent straight")
        assertTrue(maxOf(sent.width, sent.height) <= 2048)
        assertContentEquals(before, Files.readAllBytes(root.resolve("crooked.png")))
    }

    @Test
    fun aStraightScanGoesAsItIs() = runBlocking {
        val ollama = FakeOllama(reply = listOf("text"))
        ImageIO.write(DeskewTest.textPage(), "png", root.resolve("straight.png").toFile())

        GlmOcrExtractor(ollama, maxSide = { 2048 }).extract(root.toString(), target("straight.png"))

        assertContentEquals(Files.readAllBytes(root.resolve("straight.png")), ollama.calls.single().images.single())
    }

    @Test
    fun aLoopingReplyIsStoppedAndItsTailCut() = runBlocking {
        // What GLM-OCR really answered for a small test image: the text, then a ```markdown copy
        // of it, then ``` lines until the token limit.
        val text = "INVOICE No. 2026-0417\n\nTotal due: 1,234.50 EUR\n\nPayment by 15 October 2026\n"
        val copy = "```markdown\n\nINVOICE No. 2026-0417\n\nTotal due: 1,234.50 EUR\n\nPayment by 15 October 2026\n```\n"
        val ollama = FakeOllama(reply = listOf(text, copy) + List(3000) { "``" + "`\n" })
        val target = image("small.png", 900, 300, "png")

        val result = assertIs<TextExtraction.Text>(GlmOcrExtractor(ollama).extract(root.toString(), target))

        assertEquals(text.trim(), result.text)
        assertFalse(result.truncated)
        assertTrue(ollama.piecesSent < 40, "stopped after ${ollama.piecesSent} pieces")
    }

    @Test
    fun repeatedLinesInsideTheTextStay() {
        val table = (List(10) { "0,00 EUR" } + "Total 12,00 EUR").joinToString("\n")

        assertFalse(GlmOcr.isRepeating(table))
        assertEquals(table, GlmOcr.clean(table, runaway = false))
    }

    @Test
    fun aMissingModelSaysHowToInstallIt() = runBlocking {
        val ollama = FakeOllama(models = listOf("qwen3:8b"), reply = listOf("x"))
        val target = image("a.png", 10, 10, "png")

        val e = assertFailsWith<OllamaException> { GlmOcrExtractor(ollama).extract(root.toString(), target) }
        assertEquals("The glm-ocr model isn’t installed in Ollama (install it with: ollama pull glm-ocr)", e.message)
    }

    @Test
    fun ollamaNotRunningFailsSoTheFileIsTriedAgainLater() = runBlocking {
        val ollama = FakeOllama(reply = listOf("x"), unavailable = true)
        val target = image("a.png", 10, 10, "png")

        assertFailsWith<OllamaUnavailableException> { GlmOcrExtractor(ollama).extract(root.toString(), target) }
        Unit
    }

    @Test
    fun aFileThatIsNoImageIsUnreadable() = runBlocking {
        // A GIF header the decoder rejects.
        root.resolve("broken.gif").writeBytes("GIF89a-not-really".encodeToByteArray())

        val result = GlmOcrExtractor(FakeOllama(reply = listOf("x"))).extract(root.toString(), target("broken.gif"))

        assertIs<TextExtraction.Unreadable>(result)
        Unit
    }

    @Test
    fun aFileChangedSinceTheScanIsRefused() = runBlocking {
        val target = image("a.png", 10, 10, "png")
        root.resolve("a.png").writeBytes(byteArrayOf(1, 2, 3))

        assertFailsWith<FileChangedException> { GlmOcrExtractor(FakeOllama(reply = listOf("x"))).extract(root.toString(), target) }
        Unit
    }
}
