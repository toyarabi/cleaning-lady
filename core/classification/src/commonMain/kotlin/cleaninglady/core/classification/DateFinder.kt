package cleaninglady.core.classification

import cleaninglady.core.model.FoundDate
import kotlinx.datetime.LocalDate

/**
 * Finds the dates written in a document's text: "04.03.2026", "4-3-2026", "04/03/2026" (day
 * first, as in Poland), "2026-03-04", and "12 września 2026" / "12 wrzesień 2026". Dates without a
 * year ("30.09") and two-digit years aren't found. Only real calendar dates from 1900 to 2100 count.
 * A number right after "nr", "numer", "no" or "#" is a document number, not a date: Polish invoice
 * numbers often look like one ("Faktura nr 12/03/2026").
 */
object DateFinder {
    /** At most this many dates per document; long statements can list hundreds. */
    const val MAX_DATES = 30

    /** A longer line is shortened to about this many characters around the date. */
    private const val CONTEXT_CHARS = 80

    // Not part of a longer number ("1.12.03.2026"), but a form's dotted line may touch it: "dnia ...25.04.2015".
    private val dayFirst = Regex("""(?<!\d)(?<!\d\.)(\d{1,2})([./-])(\d{1,2})\2(\d{4})(?!\d)""")
    private val iso = Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})(?![\d-])""")

    /** Genitive ("12 września") and nominative ("12 wrzesień") month names, January first. */
    private val months = listOf(
        listOf("stycznia", "styczeń"), listOf("lutego", "luty"), listOf("marca", "marzec"),
        listOf("kwietnia", "kwiecień"), listOf("maja", "maj"), listOf("czerwca", "czerwiec"),
        listOf("lipca", "lipiec"), listOf("sierpnia", "sierpień"), listOf("września", "wrzesień"),
        listOf("października", "październik"), listOf("listopada", "listopad"), listOf("grudnia", "grudzień"),
    )
    private val monthNumber: Map<String, Int> = months.flatMapIndexed { i, names -> names.map { it to i + 1 } }.toMap()
    private val named = Regex(
        """(?<!\d)(\d{1,2})\s+(${monthNumber.keys.sortedByDescending { it.length }.joinToString("|")})\s+(\d{4})(?!\d)""",
    )

    /** The dates in [text] in the order they first appear, each once, with the line it was first seen on. */
    fun find(text: String, max: Int = MAX_DATES): List<FoundDate> {
        val found = LinkedHashMap<LocalDate, FoundDate>()
        for ((date, range) in occurrences(text)) {
            if (date in found) continue
            found[date] = FoundDate(date, context(text, range))
            if (found.size == max) break
        }
        return found.values.toList()
    }

    /** Every date written in [text] (a date written twice comes twice), with where it is, in text order. */
    fun occurrences(text: String): List<DateOccurrence> {
        // Month names are matched in lower case; Polish letters keep their length when lowered.
        val lower = text.lowercase().takeIf { it.length == text.length } ?: text
        val hits = buildList {
            dayFirst.findAll(text).forEach { m -> add(m.range to date(m.groupValues[4], m.groupValues[3], m.groupValues[1])) }
            iso.findAll(text).forEach { m -> add(m.range to date(m.groupValues[1], m.groupValues[2], m.groupValues[3])) }
            named.findAll(lower).forEach { m -> add(m.range to date(m.groupValues[3], monthNumber.getValue(m.groupValues[2]).toString(), m.groupValues[1])) }
        }
        return hits.sortedBy { it.first.first }
            .mapNotNull { (range, date) -> date?.takeIf { !isNumber(lower, range.first) }?.let { DateOccurrence(it, range) } }
    }

    private val numberMark = Regex("""(?:\b(?:nr|numer|no)|#)\.?\s*:?\s*$""")

    /** Whether the match at [start] follows a number mark, e.g. "nr 12/03/2026". */
    private fun isNumber(lower: String, start: Int): Boolean = numberMark.containsMatchIn(lower.substring(maxOf(0, start - 12), start))

    private fun date(year: String, month: String, day: String): LocalDate? {
        val y = year.toInt()
        if (y !in 1900..2100) return null
        return try {
            LocalDate(y, month.toInt(), day.toInt())
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** The line around [range], trimmed, shortened with "…" when long. */
    private fun context(text: String, range: IntRange): String {
        val lineStart = text.lastIndexOf('\n', range.first).let { if (it < 0) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', range.last).let { if (it < 0) text.length else it }
        var start = lineStart
        var end = lineEnd
        if (end - start > CONTEXT_CHARS) {
            val side = (CONTEXT_CHARS - (range.last - range.first + 1)) / 2
            start = maxOf(lineStart, range.first - side)
            end = minOf(lineEnd, range.last + 1 + side)
        }
        val cut = text.substring(start, end).trim()
        return (if (start > lineStart) "…" else "") + cut + (if (end < lineEnd) "…" else "")
    }
}

/** [date] is written at [range] of a text. */
data class DateOccurrence(val date: LocalDate, val range: IntRange)
