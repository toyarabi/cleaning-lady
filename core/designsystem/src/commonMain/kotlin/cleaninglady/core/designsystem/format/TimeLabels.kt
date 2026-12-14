package cleaninglady.core.designsystem.format

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toLocalDateTime
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Times relative to now, as the design writes them; dates are always YYYY-MM-DD, never month names. All times are epoch millis. */
@OptIn(ExperimentalTime::class)
class TimeLabels(private val zone: TimeZone) {

    /** "today at 14:12", "yesterday at 14:12", "2026-09-18 at 09:40", "2025-09-18". */
    fun at(time: Long, now: Long): String {
        val t = local(time)
        return when (val days = daysAgo(t, local(now))) {
            0 -> "today at ${clock(t)}"
            1 -> "yesterday at ${clock(t)}"
            else -> if (days > 0 && t.year == local(now).year) "${iso(t)} at ${clock(t)}" else iso(t)
        }
    }

    /** Like [at], but today's times drop the day: "at 14:12", "yesterday at 14:12", "2026-09-18 at 09:40". */
    fun atShort(time: Long, now: Long): String {
        val t = local(time)
        return if (daysAgo(t, local(now)) == 0) "at ${clock(t)}" else at(time, now)
    }

    /** Always with the year: "2026-09-02". */
    fun fullDate(time: Long): String {
        val t = local(time)
        return iso(t)
    }

    /** Date and time without the year: "09-02 14:12". */
    fun dateTime(time: Long): String {
        val t = local(time)
        return "${(t.month.ordinal + 1).pad()}-${t.day.pad()} ${clock(t)}"
    }

    /** "2026-09-02 14:12". */
    fun fullDateTime(time: Long): String {
        val t = local(time)
        return "${iso(t)} ${clock(t)}"
    }

    /** "Today", "Yesterday", "2026-09-18". */
    fun day(time: Long, now: Long): String {
        val t = local(time)
        return when (val days = daysAgo(t, local(now))) {
            0 -> "Today"
            1 -> "Yesterday"
            else -> iso(t)
        }
    }

    private fun local(millis: Long) = Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone)

    private fun daysAgo(t: LocalDateTime, now: LocalDateTime) = t.date.daysUntil(now.date)

    private fun clock(t: LocalDateTime) = "${t.hour.pad()}:${t.minute.pad()}"

    private fun iso(t: LocalDateTime) = "${t.year}-${(t.month.ordinal + 1).pad()}-${t.day.pad()}"

    private fun Int.pad() = toString().padStart(2, '0')
}
