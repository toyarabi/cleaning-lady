package cleaninglady.core.filesystem

import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails

class Sha256FileHasherTest {

    private val root = Files.createTempDirectory("hasher")

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    @Test
    fun hashesKnownContent() = runTest {
        root.resolve("abc.txt").writeText("abc")
        val fp = Sha256FileHasher().fingerprint(root.toString(), "abc.txt")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", fp.fileHash.value)
        assertContentEquals("abc".encodeToByteArray(), fp.head)
    }

    @Test
    fun headIsCappedAcrossSmallChunks() = runTest {
        val content = ByteArray(10_000) { (it % 251).toByte() }
        root.resolve("big.bin").writeBytes(content)
        val fp = Sha256FileHasher(bufferSize = 100).fingerprint(root.toString(), "big.bin")
        assertContentEquals(content.copyOf(MagicBytesDetector.HEAD_SIZE), fp.head)
        assertEquals(Sha256FileHasher().fingerprint(root.toString(), "big.bin").fileHash.value, fp.fileHash.value)
    }

    @Test
    fun resolvesNestedRelativePaths() = runTest {
        Files.createDirectories(root.resolve("a/b"))
        root.resolve("a/b/c.txt").writeText("abc")
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256FileHasher().fingerprint(root.toString(), "a/b/c.txt").fileHash.value,
        )
    }

    @Test
    fun missingFileThrows() = runTest {
        assertFails { Sha256FileHasher().fingerprint(root.toString(), "missing.txt") }
    }
}
