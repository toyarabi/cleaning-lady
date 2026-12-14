package cleaninglady.core.rotation

import cleaninglady.core.filesystem.FileTrash
import cleaninglady.core.model.FileType
import cleaninglady.core.model.PageRotation
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import com.drew.metadata.exif.ExifSubIFDDirectory
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class JvmFileRotatorTest {
    private val root: Path = Files.createTempDirectory("rotate")

    /** Moves "trashed" files into a folder beside the root, like the real Trash keeps them. */
    private val trashDir: Path = Files.createTempDirectory("trash")
    private val trash = object : FileTrash {
        override val isAvailable = true
        override fun moveToTrash(root: String, relPath: String) {
            Files.move(Path.of(root).resolve(relPath), trashDir.resolve(relPath.substringAfterLast('/')))
        }
    }
    private val rotator = JvmFileRotator(trash)

    @AfterTest
    fun tearDown() {
        root.toFile().deleteRecursively()
        trashDir.toFile().deleteRecursively()
    }

    /** 3×2 pixels, each its own colour: a b c / d e f. */
    private fun abc() = BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB).apply {
        listOf(0xAA0000, 0xBB0000, 0xCC0000, 0xDD0000, 0xEE0000, 0xFF0000).forEachIndexed { i, rgb -> setRGB(i % 3, i / 3, rgb) }
    }

    private fun BufferedImage.rows(): List<List<Int>> = (0 until height).map { y -> (0 until width).map { x -> (getRGB(x, y) shr 16) and 0xFF } }

    @Test
    fun turnsEveryPixelByQuarterTurns() {
        // a b c      d a
        // d e f  ->  e b   (clockwise)
        //            f c
        assertEquals(listOf(listOf(0xDD, 0xAA), listOf(0xEE, 0xBB), listOf(0xFF, 0xCC)), JvmFileRotator.turn(abc(), 90).rows())
        assertEquals(listOf(listOf(0xFF, 0xEE, 0xDD), listOf(0xCC, 0xBB, 0xAA)), JvmFileRotator.turn(abc(), 180).rows())
        assertEquals(listOf(listOf(0xCC, 0xFF), listOf(0xBB, 0xEE), listOf(0xAA, 0xDD)), JvmFileRotator.turn(abc(), 270).rows())
        assertEquals(abc().rows(), JvmFileRotator.turn(abc(), -360).rows())
    }

    @Test
    fun savesAnImageUprightAndTrashesTheOriginal() {
        ImageIO.write(abc(), "png", root.resolve("scan.png").toFile())

        val trashed = rotator.rotate(root.toString(), "scan.png", FileType.PNG, mapOf(PageRotation.IMAGE to 90))

        assertTrue(trashed)
        assertEquals(listOf(listOf(0xDD, 0xAA), listOf(0xEE, 0xBB), listOf(0xFF, 0xCC)), ImageIO.read(root.resolve("scan.png").toFile()).rows())
        assertEquals(abc().rows(), ImageIO.read(trashDir.resolve("scan.png").toFile()).rows())
        assertEquals(listOf("scan.png"), root.toFile().list()!!.toList())
    }

    @Test
    fun turnsAJpeg() {
        ImageIO.write(BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "jpeg", root.resolve("photo.jpg").toFile())

        rotator.rotate(root.toString(), "photo.jpg", FileType.JPEG, mapOf(PageRotation.IMAGE to 270))

        val turned = ImageIO.read(root.resolve("photo.jpg").toFile())
        assertEquals(20 to 40, turned.width to turned.height)
    }

    @Test
    fun turnsPdfPagesWithoutTouchingOthers() {
        PDDocument().use { doc ->
            repeat(3) { doc.addPage(PDPage()) }
            doc.getPage(2).rotation = 90
            doc.save(root.resolve("scan.pdf").toFile())
        }

        val trashed = rotator.rotate(root.toString(), "scan.pdf", FileType.PDF, mapOf(2 to 180, 3 to 270))

        // PDFBox saves the whole file again: the original is kept in the Trash (bug: it was overwritten).
        assertEquals(true, trashed)
        Loader.loadPDF(root.resolve("scan.pdf").toFile()).use { doc ->
            assertEquals(listOf(0, 180, 0), doc.pages.map { it.rotation })
        }
        Loader.loadPDF(trashDir.resolve("scan.pdf").toFile()).use { doc ->
            assertEquals(listOf(0, 0, 90), doc.pages.map { it.rotation })
        }
        assertEquals(listOf("scan.pdf"), root.toFile().list()!!.toList())
    }

    @Test
    fun theTurnedFileKeepsTheOriginalsPermissions() {
        // Bug: the temp file's rw------- replaced them.
        ImageIO.write(abc(), "png", root.resolve("scan.png").toFile())
        PDDocument().use { doc -> doc.addPage(PDPage()); doc.save(root.resolve("scan.pdf").toFile()) }
        val shared = PosixFilePermissions.fromString("rw-r--r--")
        Files.setPosixFilePermissions(root.resolve("scan.png"), shared)
        Files.setPosixFilePermissions(root.resolve("scan.pdf"), shared)

        rotator.rotate(root.toString(), "scan.png", FileType.PNG, mapOf(PageRotation.IMAGE to 90))
        rotator.rotate(root.toString(), "scan.pdf", FileType.PDF, mapOf(1 to 90))

        assertEquals(shared, Files.getPosixFilePermissions(root.resolve("scan.png")))
        assertEquals(shared, Files.getPosixFilePermissions(root.resolve("scan.pdf")))
    }

    @Test
    fun aTurnedJpegKeepsItsExifWithTheOrientationUpright() {
        // Bug: ImageIO wrote no EXIF, so the capture date the photo dates come from was lost.
        val plain = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "jpeg", it) }.toByteArray()
        Files.write(root.resolve("photo.jpg"), withExif(plain, orientation = 6, taken = "2019:07:14 10:20:30"))

        rotator.rotate(root.toString(), "photo.jpg", FileType.JPEG, mapOf(PageRotation.IMAGE to 90))

        val metadata = ImageMetadataReader.readMetadata(root.resolve("photo.jpg").toFile())
        assertEquals("2019:07:14 10:20:30", metadata.getFirstDirectoryOfType(ExifSubIFDDirectory::class.java)?.getString(ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL))
        assertEquals(1, metadata.getFirstDirectoryOfType(ExifIFD0Directory::class.java)?.getInt(ExifIFD0Directory.TAG_ORIENTATION))
        val turned = ImageIO.read(root.resolve("photo.jpg").toFile())
        assertEquals(20 to 40, turned.width to turned.height)
    }

    /**
     * [jpeg] with an EXIF segment after its JFIF header: IFD0 with the orientation and a pointer to the
     * Exif IFD, which has the capture date. Little-endian TIFF.
     */
    private fun withExif(jpeg: ByteArray, orientation: Int, taken: String): ByteArray {
        val tiff = ByteBuffer.allocate(76).order(ByteOrder.LITTLE_ENDIAN).apply {
            put('I'.code.toByte()).put('I'.code.toByte()).putShort(42).putInt(8)
            // IFD0 at 8: two entries, then no next IFD.
            putShort(2)
            putShort(0x0112).putShort(3).putInt(1).putShort(orientation.toShort()).putShort(0)
            putShort(0x8769.toShort()).putShort(4).putInt(1).putInt(38)
            putInt(0)
            // Exif IFD at 38: the capture date, its 20 bytes at 56.
            putShort(1)
            putShort(0x9003.toShort()).putShort(2).putInt(20).putInt(56)
            putInt(0)
            put((taken + "\u0000").encodeToByteArray())
        }.array()
        val payload = "Exif".encodeToByteArray() + byteArrayOf(0, 0) + tiff
        val segment = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), ((payload.size + 2) shr 8).toByte(), (payload.size + 2).toByte()) + payload
        val afterApp0 = 4 + (((jpeg[4].toInt() and 0xFF) shl 8) or (jpeg[5].toInt() and 0xFF))
        return jpeg.copyOfRange(0, afterApp0) + segment + jpeg.copyOfRange(afterApp0, jpeg.size)
    }

    @Test
    fun leavesAReadOnlyFileAlone() {
        ImageIO.write(abc(), "png", root.resolve("locked.png").toFile())
        root.resolve("locked.png").toFile().setWritable(false)

        val e = assertFailsWith<java.io.IOException> { rotator.rotate(root.toString(), "locked.png", FileType.PNG, mapOf(PageRotation.IMAGE to 90)) }

        assertEquals("Read-only, left unchanged", e.message)
        assertEquals(abc().rows(), ImageIO.read(root.resolve("locked.png").toFile()).rows())
    }
}
