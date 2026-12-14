package cleaninglady.core.rotation

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path

/**
 * Carries a JPEG's EXIF segment (APP1 "Exif") over to a JPEG written by ImageIO, which writes none: the capture
 * date (read by the classification's ExifPhotoDates) and camera data stay. The orientation tag is set to 1
 * (upright), as the pixels are now turned: left as it was, a viewer would turn the photo once more.
 */
internal object JpegExif {

    /** Puts [from]'s EXIF into [to]; does nothing when [from] has none or either isn't a JPEG as expected. */
    fun copy(from: Path, to: Path) {
        val segment = exifSegment(Files.readAllBytes(from)) ?: return
        val target = Files.readAllBytes(to)
        Files.write(to, insert(target, uprighted(segment)) ?: return)
    }

    /** The whole APP1 "Exif" segment (marker, length and payload), or null. */
    fun exifSegment(jpeg: ByteArray): ByteArray? {
        if (!isJpeg(jpeg)) return null
        var at = 2
        while (at + 4 <= jpeg.size && u8(jpeg, at) == 0xFF) {
            val marker = u8(jpeg, at + 1)
            // Start of scan: no more header segments.
            if (marker == 0xDA || marker == 0xD9) return null
            val length = u16be(jpeg, at + 2)
            val end = at + 2 + length
            if (length < 2 || end > jpeg.size) return null
            if (marker == 0xE1 && length >= 8 && EXIF.indices.all { jpeg[at + 4 + it] == EXIF[it] }) return jpeg.copyOfRange(at, end)
            at = end
        }
        return null
    }

    /** [segment] with its orientation tag (IFD0, 0x0112) set to 1; as it is when it has none or can't be read. */
    fun uprighted(segment: ByteArray): ByteArray {
        val out = segment.copyOf()
        val tiff = 4 + EXIF.size
        if (tiff + 8 > out.size) return out
        val little = out[tiff] == 'I'.code.toByte() && out[tiff + 1] == 'I'.code.toByte()
        val big = out[tiff] == 'M'.code.toByte() && out[tiff + 1] == 'M'.code.toByte()
        if (!little && !big) return out
        fun u16(at: Int) = if (little) u8(out, at) or (u8(out, at + 1) shl 8) else u16be(out, at)
        fun u32(at: Int) = if (little) u16(at).toLong() or (u16(at + 2).toLong() shl 16) else (u16(at).toLong() shl 16) or u16(at + 2).toLong()
        val ifd = tiff + u32(tiff + 4).toInt()
        if (ifd < tiff || ifd + 2 > out.size) return out
        val count = u16(ifd)
        for (i in 0 until count) {
            val entry = ifd + 2 + i * 12
            if (entry + 12 > out.size) break
            // SHORT, one value, stored in the first two bytes of the value field.
            if (u16(entry) == ORIENTATION && u16(entry + 2) == 3) {
                val value = entry + 8
                if (little) { out[value] = 1; out[value + 1] = 0 } else { out[value] = 0; out[value + 1] = 1 }
            }
        }
        return out
    }

    /** [jpeg] with [segment] after its SOI and JFIF APP0 (when it has one); null when it isn't a JPEG. */
    fun insert(jpeg: ByteArray, segment: ByteArray): ByteArray? {
        if (!isJpeg(jpeg)) return null
        var at = 2
        if (jpeg.size >= 6 && u8(jpeg, 2) == 0xFF && u8(jpeg, 3) == 0xE0) at = 4 + u16be(jpeg, 4)
        if (at > jpeg.size) return null
        return ByteArrayOutputStream(jpeg.size + segment.size).apply {
            write(jpeg, 0, at)
            write(segment)
            write(jpeg, at, jpeg.size - at)
        }.toByteArray()
    }

    private const val ORIENTATION = 0x0112
    private val EXIF = byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0)

    private fun isJpeg(b: ByteArray) = b.size > 4 && u8(b, 0) == 0xFF && u8(b, 1) == 0xD8
    private fun u8(b: ByteArray, at: Int) = b[at].toInt() and 0xFF
    private fun u16be(b: ByteArray, at: Int) = (u8(b, at) shl 8) or u8(b, at + 1)
}
