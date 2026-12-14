package cleaninglady.core.classification

import cleaninglady.core.model.FoundDate
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifDirectoryBase
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.datetime.LocalDate
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId

private val log = KotlinLogging.logger {}

/**
 * Finds when a photo was taken: its EXIF "date taken" (DateTimeOriginal, else DateTimeDigitized),
 * else a date in its file name (IMG_20250812_143012.jpg, Screenshot_2025-08-12, WhatsApp Image
 * 2025-08-12 …), else the EXIF DateTime (when software last changed it). The file's modified date
 * is listed too, for the user to pick, but never chosen by itself: a copied file has the copy's.
 */
object ExifPhotoDates {
    fun read(path: Path): PhotoDates {
        val taken = mutableListOf<FoundDate>()
        val changed = mutableListOf<FoundDate>()
        try {
            val exif = ImageMetadataReader.readMetadata(path.toFile()).directories.filterIsInstance<ExifDirectoryBase>()
            fun tag(tag: Int) = exif.firstNotNullOfOrNull { dir -> dir.getString(tag)?.let(::exifDate) }
            (tag(ExifDirectoryBase.TAG_DATETIME_ORIGINAL) ?: tag(ExifDirectoryBase.TAG_DATETIME_DIGITIZED))
                ?.let { (date, text) -> taken += FoundDate(date, "Taken (EXIF): $text") }
            tag(ExifDirectoryBase.TAG_DATETIME)?.let { (date, text) -> changed += FoundDate(date, "Saved (EXIF): $text") }
        } catch (e: Exception) {
            // Not every image has metadata the library can read (a BMP, a damaged file): the other dates still count.
            log.debug { "No EXIF read from $path: ${e.message}" }
        }
        val name = path.fileName?.toString().orEmpty()
        val named = fileNameDate(name)?.let { FoundDate(it, "In the file name: $name") }
        val modified = try {
            val local = Instant.ofEpochMilli(Files.getLastModifiedTime(path).toMillis()).atZone(ZoneId.systemDefault()).toLocalDate()
            LocalDate(local.year, local.monthValue, local.dayOfMonth).let { FoundDate(it, "File modified: $it") }
        } catch (e: Exception) {
            null
        }
        val best = taken.firstOrNull() ?: named ?: changed.firstOrNull()
        val dates = (listOfNotNull(best) + taken + listOfNotNull(named) + changed + listOfNotNull(modified)).distinct()
        return PhotoDates(dates, best?.date)
    }

    /** "2025:08:12 14:03:11" as a date and "2025-08-12 14:03"; null for an empty or impossible one ("0000:00:00 …"). */
    internal fun exifDate(value: String): Pair<LocalDate, String>? {
        val m = Regex("""^\s*(\d{4})[:-](\d{2})[:-](\d{2})(?:[ T](\d{2}):(\d{2}))?""").find(value) ?: return null
        val (y, mo, d, h, mi) = m.destructured
        val date = date(y.toInt(), mo.toInt(), d.toInt()) ?: return null
        return date to (if (h.isNotEmpty()) "$date $h:$mi" else date.toString())
    }

    private val nameDate = Regex("""(?<!\d)(19[89]\d|20\d\d)[-_.]?(0[1-9]|1[0-2])[-_.]?(0[1-9]|[12]\d|3[01])(?!\d)""")

    /** The first real date in a file name, e.g. IMG_20250812_143012.jpg → 2025-08-12. */
    internal fun fileNameDate(name: String): LocalDate? =
        nameDate.findAll(name).firstNotNullOfOrNull { m ->
            val (y, mo, d) = m.destructured
            date(y.toInt(), mo.toInt(), d.toInt())
        }

    private fun date(year: Int, month: Int, day: Int): LocalDate? =
        if (year < 1900) null else try {
            LocalDate(year, month, day)
        } catch (_: IllegalArgumentException) {
            null
        }
}
