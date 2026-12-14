package cleaninglady.core.filesystem

import cleaninglady.core.model.FileType

/** Identifies a file's real format from its first bytes ("magic bytes"), ignoring its name. */
object MagicBytesDetector {

    /** How many leading bytes [detect] looks at. Signatures need 12; the text check uses the rest. */
    const val HEAD_SIZE = 512

    fun detect(head: ByteArray, fileSize: Long): FileType {
        if (fileSize == 0L) return FileType.EMPTY
        val h = head
        return when {
            h.startsWith(0x25, 0x50, 0x44, 0x46, 0x2D) -> FileType.PDF // %PDF-
            h.startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> FileType.PNG
            h.startsWith(0xFF, 0xD8, 0xFF) -> FileType.JPEG
            h.startsWith(0x47, 0x49, 0x46, 0x38) -> FileType.GIF // GIF8
            h.startsWith(0x52, 0x49, 0x46, 0x46) -> riff(h) // RIFF
            h.startsWith(0x49, 0x49, 0x2A, 0x00) || h.startsWith(0x4D, 0x4D, 0x00, 0x2A) -> FileType.TIFF
            h.startsWith(0x42, 0x4D) && h.size >= 10 && h.allZero(6, 10) -> FileType.BMP // BM + reserved zeros
            h.at(4, 0x66, 0x74, 0x79, 0x70) -> isoMedia(h) // ftyp
            QUICKTIME_ATOMS.any { h.at(4, *it) } -> FileType.MP4
            h.startsWith(0x49, 0x44, 0x33) -> FileType.MP3 // ID3
            h.startsWith(0xFF, 0xFB) || h.startsWith(0xFF, 0xF3) || h.startsWith(0xFF, 0xF2) -> FileType.MP3
            h.startsWith(0x50, 0x4B, 0x03, 0x04) || h.startsWith(0x50, 0x4B, 0x05, 0x06) ||
                h.startsWith(0x50, 0x4B, 0x07, 0x08) -> if (isEpub(h)) FileType.EPUB else FileType.ZIP
            h.startsWith(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1) -> FileType.OLE2
            h.startsWith(0x7B, 0x5C, 0x72, 0x74, 0x66) -> FileType.RTF // {\rtf
            h.startsWith(0x1F, 0x8B) -> FileType.GZIP
            h.startsWith(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> FileType.SEVEN_ZIP
            h.startsWith(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07) -> FileType.RAR // Rar!
            h.at(60, *BOOKMOBI) -> FileType.MOBI // Palm database type + creator
            looksLikeText(h) -> FileType.TEXT
            else -> FileType.UNKNOWN
        }
    }

    private val QUICKTIME_ATOMS = listOf(
        intArrayOf(0x6D, 0x6F, 0x6F, 0x76), // moov
        intArrayOf(0x6D, 0x64, 0x61, 0x74), // mdat
        intArrayOf(0x77, 0x69, 0x64, 0x65), // wide
        intArrayOf(0x66, 0x72, 0x65, 0x65), // free
    )

    private val HEIF_BRANDS = setOf("heic", "heix", "hevc", "hevx", "mif1", "msf1", "avif", "avis")

    private val BOOKMOBI = "BOOKMOBI".encodeToByteArray().map { it.toInt() }.toIntArray()

    private val EPUB_MIMETYPE = "mimetypeapplication/epub+zip".encodeToByteArray().map { it.toInt() }.toIntArray()

    /** The first ZIP entry (header of 30 bytes) is the uncompressed file `mimetype` holding `application/epub+zip`. */
    private fun isEpub(h: ByteArray): Boolean = h.startsWith(0x50, 0x4B, 0x03, 0x04) && h.at(30, *EPUB_MIMETYPE)

    private fun riff(h: ByteArray): FileType = when {
        h.at(8, 0x57, 0x45, 0x42, 0x50) -> FileType.WEBP // WEBP
        h.at(8, 0x57, 0x41, 0x56, 0x45) -> FileType.WAV // WAVE
        h.at(8, 0x41, 0x56, 0x49, 0x20) -> FileType.AVI // "AVI "
        else -> FileType.UNKNOWN
    }

    private fun isoMedia(h: ByteArray): FileType {
        if (h.size < 12) return FileType.MP4
        val brand = h.decodeToString(8, 12)
        return if (brand in HEIF_BRANDS) FileType.HEIC else FileType.MP4
    }

    /** A byte-order mark, or no NUL bytes and at least 95% printable/whitespace (bytes >= 0x80 count as text). */
    private fun looksLikeText(h: ByteArray): Boolean {
        if (h.startsWith(0xEF, 0xBB, 0xBF) || h.startsWith(0xFF, 0xFE) || h.startsWith(0xFE, 0xFF)) return true
        if (h.isEmpty()) return false
        var control = 0
        for (b in h) {
            val u = b.toInt() and 0xFF
            if (u == 0) return false
            if (u < 0x20 && u != 0x09 && u != 0x0A && u != 0x0D && u != 0x0C && u != 0x1B) control++
        }
        return control * 20 <= h.size
    }

    private fun ByteArray.startsWith(vararg bytes: Int): Boolean = at(0, *bytes)

    private fun ByteArray.at(offset: Int, vararg bytes: Int): Boolean {
        if (size < offset + bytes.size) return false
        return bytes.indices.all { (this[offset + it].toInt() and 0xFF) == bytes[it] }
    }

    private fun ByteArray.allZero(from: Int, to: Int): Boolean = (from until to).all { this[it] == 0.toByte() }
}
