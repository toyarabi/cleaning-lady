package cleaninglady.core.extraction

import cleaninglady.core.testing.fakeHash
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.test.runTest
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PlainTextExtractorTest {

    private val root: Path = Files.createTempDirectory("texts")
    private val extractor = PlainTextExtractor()

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    private suspend fun extract(bytes: ByteArray, with: PlainTextExtractor = extractor): TextExtraction {
        val path = root.resolve("notes.txt")
        path.writeBytes(bytes)
        return with.extract(root.toString(), ExtractionTarget(fakeHash("1"), "notes.txt", Files.size(path), Files.getLastModifiedTime(path).toMillis()))
    }

    private fun text(text: String, truncated: Boolean = false) = TextExtraction.Text(text, pageCount = null, truncated = truncated)

    @Test
    fun readsUtf8() = runTest {
        assertEquals(text("Příliš žluťoučký kůň\núpěl ďábelské ódy"), extract("Příliš žluťoučký kůň\núpěl ďábelské ódy\n".toByteArray()))
    }

    @Test
    fun aByteOrderMarkNamesTheEncoding() = runTest {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        assertEquals(text("Faktura č. 12"), extract(bom + "Faktura č. 12".toByteArray()))
        assertEquals(text("Faktura č. 12"), extract(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Faktura č. 12".toByteArray(Charsets.UTF_16LE)))
        assertEquals(text("Faktura č. 12"), extract(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + "Faktura č. 12".toByteArray(Charsets.UTF_16BE)))
    }

    @Test
    fun notUtf8IsReadAsWindows1250() = runTest {
        assertEquals(text("Účet za elektřinu"), extract("Účet za elektřinu".toByteArray(Charset.forName("windows-1250"))))
    }

    @Test
    fun lineEndingsBecomeNewlines() = runTest {
        assertEquals(text("one\ntwo\nthree"), extract("one\r\ntwo\rthree\r\n".toByteArray()))
    }

    @Test
    fun anEmptyOrBlankFileHasNoText() = runTest {
        assertEquals(text(""), extract("\n  \n".toByteArray()))
    }

    @Test
    fun longTextStopsAtTheLimit() = runTest {
        assertEquals(text("abcde", truncated = true), extract("abcdefghij".toByteArray(), PlainTextExtractor(maxChars = 5)))
    }

    @Test
    fun aCharacterCutByTheByteLimitDoesntTurnTheFileIntoAnotherEncoding() = runTest {
        // 4 bytes per character are read: 12 bytes, which end in the middle of the 7th "é".
        val result = extract("aéééééééé".toByteArray(), PlainTextExtractor(maxChars = 3))

        assertEquals(text("aéé", truncated = true), result)
    }

    @Test
    fun aFileChangedSinceTheScanIsNotRead() = runTest {
        val path = root.resolve("notes.txt")
        path.writeBytes("before".toByteArray())
        val target = ExtractionTarget(fakeHash("1"), "notes.txt", Files.size(path), Files.getLastModifiedTime(path).toMillis())
        path.writeBytes("after, and longer".toByteArray())

        assertFailsWith<FileChangedException> { extractor.extract(root.toString(), target) }
    }
}
