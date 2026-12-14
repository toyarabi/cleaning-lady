package cleaninglady.core.classification

import kotlinx.datetime.LocalDate
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExifPhotoDatesTest {

    @Test
    fun readsExifDates() {
        assertEquals(LocalDate(2025, 8, 12) to "2025-08-12 14:03", ExifPhotoDates.exifDate("2025:08:12 14:03:11"))
        assertEquals(LocalDate(2025, 8, 12) to "2025-08-12", ExifPhotoDates.exifDate("2025:08:12"))
        assertNull(ExifPhotoDates.exifDate("0000:00:00 00:00:00"))
        assertNull(ExifPhotoDates.exifDate("    :  :     :  :  "))
        assertNull(ExifPhotoDates.exifDate("2025:02:30 10:00:00"))
    }

    @Test
    fun findsADateInTheFileName() {
        assertEquals(LocalDate(2025, 8, 12), ExifPhotoDates.fileNameDate("IMG_20250812_143012.jpg"))
        assertEquals(LocalDate(2025, 8, 12), ExifPhotoDates.fileNameDate("PXL_20250812_143012345.jpg"))
        assertEquals(LocalDate(2025, 8, 12), ExifPhotoDates.fileNameDate("Screenshot_2025-08-12-14-03-11.png"))
        assertEquals(LocalDate(2025, 8, 12), ExifPhotoDates.fileNameDate("WhatsApp Image 2025-08-12 at 14.03.11.jpeg"))
        assertEquals(LocalDate(2025, 8, 12), ExifPhotoDates.fileNameDate("IMG-20250812-WA0001.jpg"))
        assertNull(ExifPhotoDates.fileNameDate("IMG_1234.JPG"))
        assertNull(ExifPhotoDates.fileNameDate("1693831234567.jpg"))
        assertNull(ExifPhotoDates.fileNameDate("photo_20251340.jpg"))
    }

    @Test
    fun withoutExifTheFileNameWinsAndTheModifiedDateIsOnlyOffered() {
        val dir = Files.createTempDirectory("photo-dates")
        try {
            val modified = LocalDateTime.of(2026, 10, 1, 12, 0).atZone(ZoneId.systemDefault()).toInstant()
            val named = dir.resolve("IMG_20250812_143012.jpg").also { Files.write(it, byteArrayOf(1, 2, 3)) }
            Files.setLastModifiedTime(named, FileTime.from(modified))
            val plain = dir.resolve("holiday.jpg").also { Files.write(it, byteArrayOf(1, 2, 3)) }
            Files.setLastModifiedTime(plain, FileTime.from(modified))

            val fromName = ExifPhotoDates.read(named)
            assertEquals(LocalDate(2025, 8, 12), fromName.date)
            assertEquals(
                listOf("In the file name: IMG_20250812_143012.jpg", "File modified: 2026-10-01"),
                fromName.dates.map { it.context },
            )

            val nothing = ExifPhotoDates.read(plain)
            assertNull(nothing.date)
            assertEquals(listOf(LocalDate(2026, 10, 1)), nothing.dates.map { it.date })
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
