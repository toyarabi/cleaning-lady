package cleaninglady.core.filesystem

import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NioFileTransferTest {
    private val dir: Path = Files.createTempDirectory("transfer")
    private val transfer = NioFileTransfer()

    @AfterTest
    fun tearDown() {
        dir.toFile().deleteRecursively()
    }

    private fun file(name: String, text: String): String = dir.resolve(name).also { Files.writeString(it, text) }.toString()

    @Test
    fun copyCreatesFoldersAndKeepsTheSource() {
        val source = file("a.pdf", "A")
        val target = dir.resolve("x/y/a.pdf").toString()
        transfer.copy(source, target)
        assertEquals("A", Files.readString(Path.of(target)))
        assertTrue(transfer.exists(source))
        assertFalse(Files.list(dir.resolve("x/y")).use { s -> s.anyMatch { it.fileName.toString().endsWith(".part") } })
    }

    @Test
    fun moveRemovesTheSource() {
        val source = file("a.pdf", "A")
        val target = dir.resolve("x/a.pdf").toString()
        transfer.move(source, target)
        assertEquals("A", Files.readString(Path.of(target)))
        assertFalse(transfer.exists(source))
    }

    @Test
    fun neverOverwrites() {
        val source = file("a.pdf", "A")
        val target = file("b.pdf", "B")
        assertFailsWith<FileAlreadyExistsException> { transfer.copy(source, target) }
        assertFailsWith<FileAlreadyExistsException> { transfer.move(source, target) }
        assertEquals("B", Files.readString(Path.of(target)))
        assertEquals("A", Files.readString(Path.of(source)))
    }
}
