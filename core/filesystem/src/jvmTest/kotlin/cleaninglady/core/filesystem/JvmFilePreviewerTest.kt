package cleaninglady.core.filesystem

import cleaninglady.core.model.FileType
import kotlinx.coroutines.runBlocking
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.encryption.AccessPermission
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class JvmFilePreviewerTest {

    private val root: Path = Files.createTempDirectory("preview")
    private val previewer = JvmFilePreviewer(textLimit = 16, imageLimit = 10_000)

    @AfterTest
    fun tearDown() {
        root.toFile().deleteRecursively()
    }

    private fun preview(rel: String, type: FileType) = runBlocking { previewer.preview(root.toString(), rel, type) }

    @Test
    fun `a short text is shown whole, without a BOM and with plain line breaks`() {
        root.resolve("notes.txt").writeText("﻿one\r\ntwo")
        assertEquals(FilePreview.Text("one\ntwo", truncated = false), preview("notes.txt", FileType.TEXT))
    }

    @Test
    fun `a long text is cut at the limit and marked truncated`() {
        root.resolve("long.txt").writeText("a".repeat(40))
        assertEquals(FilePreview.Text("a".repeat(16), truncated = true), preview("long.txt", FileType.TEXT))
    }

    @Test
    fun `a text exactly at the limit is not truncated`() {
        root.resolve("exact.txt").writeText("b".repeat(16))
        assertEquals(FilePreview.Text("b".repeat(16), truncated = false), preview("exact.txt", FileType.TEXT))
    }

    @Test
    fun `a character split by the limit is left out, not garbled`() {
        // 15 ASCII bytes, then "ż" (2 bytes) straddles the 16-byte limit.
        root.resolve("pl.txt").writeText("x".repeat(15) + "żółw")
        val text = assertIs<FilePreview.Text>(preview("pl.txt", FileType.TEXT))
        assertEquals("x".repeat(15), text.text)
        assertTrue(text.truncated)
    }

    @Test
    fun `an empty file is an empty text`() {
        Files.createFile(root.resolve("empty.txt"))
        assertEquals(FilePreview.Text("", truncated = false), preview("empty.txt", FileType.EMPTY))
    }

    @Test
    fun `images are passed through as they are`() {
        val png = pngBytes(3, 2)
        root.resolve("dot.png").writeBytes(png)
        assertContentEquals(png, assertIs<FilePreview.Image>(preview("dot.png", FileType.PNG)).encoded)
    }

    @Test
    fun `images over the size limit are not loaded`() {
        root.resolve("big.jpg").writeBytes(ByteArray(10_001))
        assertIs<FilePreview.Unsupported>(preview("big.jpg", FileType.JPEG))
    }

    @Test
    fun `a PDF shows its first page and the page count`() {
        PDDocument().use { doc ->
            doc.addPage(PDPage(PDRectangle.A4))
            doc.addPage(PDPage(PDRectangle.A4))
            doc.save(root.resolve("sub/contract.pdf").also { Files.createDirectories(it.parent) }.toFile())
        }
        val narrow = JvmFilePreviewer(pageWidth = 300)
        val page = assertIs<FilePreview.Page>(runBlocking { narrow.preview(root.toString(), "sub/contract.pdf", FileType.PDF) })
        assertEquals(2, page.pageCount)
        val image = ImageIO.read(ByteArrayInputStream(page.png))
        assertEquals(300, image.width)
        assertTrue(image.height > image.width, "A4 portrait")
    }

    @Test
    fun `a password-protected PDF says so`() {
        PDDocument().use { doc ->
            doc.addPage(PDPage())
            doc.protect(StandardProtectionPolicy("owner", "user", AccessPermission()).apply { encryptionKeyLength = 128 })
            doc.save(root.resolve("locked.pdf").toFile())
        }
        assertEquals(FilePreview.Unsupported("The PDF is password-protected"), preview("locked.pdf", FileType.PDF))
    }

    @Test
    fun `a damaged PDF fails`() {
        root.resolve("broken.pdf").writeText("%PDF-1.7 not really")
        assertFailsWith<Exception> { preview("broken.pdf", FileType.PDF) }
    }

    @Test
    fun `other types have no preview`() {
        root.resolve("backup.zip").writeBytes(byteArrayOf(0x50, 0x4B, 3, 4))
        assertEquals(FilePreview.Unsupported("No preview for zip archive files"), preview("backup.zip", FileType.ZIP))
    }

    @Test
    fun `a missing file fails`() {
        assertFailsWith<NoSuchFileException> { preview("gone.txt", FileType.TEXT) }
    }

    @Test
    fun `nothing outside the folder is read`() {
        val outside = Files.createTempFile("outside", ".txt")
        try {
            assertFailsWith<IllegalArgumentException> { preview("../${outside.fileName}", FileType.TEXT) }
            assertFailsWith<IllegalArgumentException> { preview("", FileType.TEXT) }
        } finally {
            Files.delete(outside)
        }
    }

    private fun pngBytes(width: Int, height: Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }
}
