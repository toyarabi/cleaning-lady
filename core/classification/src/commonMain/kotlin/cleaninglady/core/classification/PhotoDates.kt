package cleaninglady.core.classification

import cleaninglady.core.model.FoundDate
import kotlinx.datetime.LocalDate

/**
 * The dates a photo shows on the Classification screen, best first (when it was taken, from its
 * EXIF; a date in its file name; the file's modified date), and [date], the one it is sorted by:
 * null when none can be trusted (a modified date is often only when it was copied).
 */
data class PhotoDates(val dates: List<FoundDate>, val date: LocalDate?) {
    companion object {
        val NONE = PhotoDates(emptyList(), null)
    }
}
