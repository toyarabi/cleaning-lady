package cleaninglady.core.filesystem

import cleaninglady.core.model.FileType
import kotlin.test.Test
import kotlin.test.assertEquals

class MagicBytesDetectorTest {

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
    private fun detect(head: ByteArray) = MagicBytesDetector.detect(head, head.size.toLong())

    @Test
    fun documents() {
        assertEquals(FileType.PDF, detect("%PDF-1.7\n".encodeToByteArray()))
        assertEquals(FileType.RTF, detect("{\\rtf1\\ansi".encodeToByteArray()))
        assertEquals(FileType.OLE2, detect(bytes(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1, 0)))
        assertEquals(FileType.ZIP, detect(bytes(0x50, 0x4B, 0x03, 0x04, 0x14, 0)))
    }

    /** A ZIP whose first entry is the stored file `mimetype` holding [mimetype]. */
    private fun zipStartingWith(mimetype: String): ByteArray {
        val header = bytes(0x50, 0x4B, 0x03, 0x04, 0x0A, 0, 0, 0, 0, 0) + ByteArray(16) + bytes(8, 0, 0, 0)
        return header + "mimetype$mimetype".encodeToByteArray() + bytes(0x50, 0x4B, 0x03, 0x04)
    }

    /** A Palm database header: 32-byte name, attributes, dates…, then type + creator at byte 60. */
    private fun palmDatabase(typeAndCreator: String) =
        "Dune".encodeToByteArray() + ByteArray(56) + typeAndCreator.encodeToByteArray() + ByteArray(12)

    @Test
    fun ebooks() {
        assertEquals(FileType.EPUB, detect(zipStartingWith("application/epub+zip")))
        // Another ZIP, or a ZIP whose first entry says something else, is just a ZIP.
        assertEquals(FileType.ZIP, detect(zipStartingWith("application/vnd.oasis.opendocument.text")))
        assertEquals(FileType.ZIP, detect(bytes(0x50, 0x4B, 0x03, 0x04, 0x14, 0)))
        assertEquals(FileType.MOBI, detect(palmDatabase("BOOKMOBI")))
        // An older Palm book (PalmDOC) or a header cut short isn't one.
        assertEquals(FileType.UNKNOWN, detect(palmDatabase("TEXtREAd")))
        assertEquals(FileType.UNKNOWN, detect(palmDatabase("BOOKMOBI").copyOf(64)))
    }

    @Test
    fun images() {
        assertEquals(FileType.PNG, detect(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0)))
        assertEquals(FileType.JPEG, detect(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals(FileType.GIF, detect("GIF89a".encodeToByteArray()))
        assertEquals(FileType.WEBP, detect("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".encodeToByteArray()))
        assertEquals(FileType.TIFF, detect(bytes(0x49, 0x49, 0x2A, 0x00, 8)))
        assertEquals(FileType.BMP, detect(bytes(0x42, 0x4D, 1, 2, 3, 4, 0, 0, 0, 0, 0x36)))
        assertEquals(FileType.HEIC, detect(bytes(0, 0, 0, 0x18) + "ftypheic".encodeToByteArray()))
    }

    @Test
    fun media() {
        assertEquals(FileType.MP4, detect(bytes(0, 0, 0, 0x20) + "ftypisom".encodeToByteArray()))
        assertEquals(FileType.MP4, detect(bytes(0, 0, 0, 0x08) + "wide".encodeToByteArray()))
        assertEquals(FileType.MP3, detect("ID3\u0004".encodeToByteArray()))
        assertEquals(FileType.WAV, detect("RIFF\u0000\u0000\u0000\u0000WAVEfmt ".encodeToByteArray()))
    }

    @Test
    fun archives() {
        assertEquals(FileType.GZIP, detect(bytes(0x1F, 0x8B, 0x08)))
        assertEquals(FileType.SEVEN_ZIP, detect(bytes(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C, 0)))
        assertEquals(FileType.RAR, detect(bytes(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0)))
    }

    @Test
    fun text() {
        assertEquals(FileType.TEXT, detect("name,amount\nAna,12.50\r\n".encodeToByteArray()))
        assertEquals(FileType.TEXT, detect("Čačić, Šibenik — račun".encodeToByteArray()))
        assertEquals(FileType.TEXT, detect(bytes(0xFF, 0xFE, 0x41, 0x00))) // UTF-16 LE BOM
        // "BM" alone is not a bitmap.
        assertEquals(FileType.TEXT, detect("BMW service invoice".encodeToByteArray()))
    }

    @Test
    fun emptyAndUnknown() {
        assertEquals(FileType.EMPTY, MagicBytesDetector.detect(ByteArray(0), 0))
        assertEquals(FileType.UNKNOWN, detect(bytes(0x00, 0x01, 0x02, 0x03, 0x04)))
    }
}
