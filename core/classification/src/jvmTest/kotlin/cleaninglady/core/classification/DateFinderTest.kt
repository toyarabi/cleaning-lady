package cleaninglady.core.classification

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class DateFinderTest {

    private fun dates(text: String) = DateFinder.find(text).map { it.date.toString() }

    @Test
    fun findsDayFirstNumericDates() {
        assertEquals(listOf("2026-03-04", "2026-03-18", "2026-09-15"), dates("Data wystawienia: 04.03.2026\nTermin: 18-3-2026, wydruk 15/09/2026"))
    }

    @Test
    fun findsDatesOnAFormsDottedLine() {
        // OCR of a filled-in form: the dots of the line touch the handwritten date.
        assertEquals(listOf("2015-04-25", "2026-03-04"), dates("Zawarta w dniu ...25.04.2015 w... Warszawie\nData: ……04.03.2026"))
        // Still not the end of a longer number.
        assertEquals(emptyList(), dates("wersja 1.12.03.2026"))
    }

    @Test
    fun findsIsoDates() {
        assertEquals(listOf("2026-09-20"), dates("Printed 2026-09-20 11:42"))
    }

    @Test
    fun findsPolishMonthNamesInAnyCase() {
        assertEquals(
            listOf("2026-09-12", "2026-10-01", "2027-02-03"),
            dates("zawarta w dniu 12 września 2026 r. od dnia 1 PAŹDZIERNIKA 2026 r., luty: 3 luty 2027"),
        )
    }

    @Test
    fun skipsImpossibleDatesYearlessDatesAndOtherNumbers() {
        assertEquals(emptyList(), dates("31.02.2026, 30.09 godz. 16:00, tel. 12.34.5678, nr 1.2.3.2026, rok 1850: 01.01.1850, konto 12-10-20261"))
    }

    @Test
    fun skipsDocumentNumbersThatLookLikeDates() {
        assertEquals(
            listOf("2026-03-04"),
            dates("Faktura VAT nr 12/03/2026\nNumer: 01.02.2026, No. 05-05-2026, #06/06/2026\nData wystawienia: 04.03.2026"),
        )
    }

    @Test
    fun listsEachDateOnceInTextOrderWithItsFirstLine() {
        val found = DateFinder.find("Okres ubezpieczenia od 01.10.2026 do 30.09.2027\nData wystawienia: 23.09.2026\nod 01.10.2026")

        assertEquals(listOf("2026-10-01", "2027-09-30", "2026-09-23"), found.map { it.date.toString() })
        assertEquals("Okres ubezpieczenia od 01.10.2026 do 30.09.2027", found[0].context)
        assertEquals("Data wystawienia: 23.09.2026", found[2].context)
    }

    @Test
    fun shortensALongLineAroundTheDate() {
        val line = "a".repeat(200) + " Warszawa, 18.09.2026 " + "b".repeat(200)

        val context = DateFinder.find(line).single().context

        assertEquals(true, context.startsWith("…") && context.endsWith("…"))
        assertEquals(true, "18.09.2026" in context)
        assertEquals(true, context.length <= 82)
    }

    @Test
    fun stopsAtTheMaximum() {
        val text = (1..28).joinToString("\n") { "Operacja %02d.01.2026".format(it) } + "\n" + (1..10).joinToString("\n") { "%02d.02.2026".format(it) }

        assertEquals(DateFinder.MAX_DATES, DateFinder.find(text).size)
        assertEquals(LocalDate(2026, 2, 2), DateFinder.find(text).last().date)
    }

    @Test
    fun occurrencesListEveryDateWithWhereItIs() {
        val text = "Data 04.03.2026, nr 05/03/2026, termin 2026-03-18, znowu 4.3.2026"

        val found = DateFinder.occurrences(text)

        assertEquals(listOf(LocalDate(2026, 3, 4), LocalDate(2026, 3, 18), LocalDate(2026, 3, 4)), found.map { it.date })
        assertEquals(listOf("04.03.2026", "2026-03-18", "4.3.2026"), found.map { text.substring(it.range) })
    }
}
