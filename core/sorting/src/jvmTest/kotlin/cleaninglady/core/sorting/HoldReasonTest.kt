package cleaninglady.core.sorting

import cleaninglady.core.model.DocumentClassification
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.TypeRule
import cleaninglady.core.testing.fakeHash
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Why a document isn't filed: the first reason that applies, in the design's order. */
class HoldReasonTest {
    private val dated = TypeRule(sort = true, description = "", folder = "Invoice/{YYYY-MM}")
    private val march = LocalDate(2026, 3, 4)

    private fun doc(reviewed: Boolean, confidence: Double? = 0.9) = DocumentClassification(
        fileHash = fakeHash('a'), type = DocumentType("INVOICE"), confidence = confidence, reason = "", date = march, dates = emptyList(), model = "m",
        sourceMethod = ExtractionMethod.PLAIN_TEXT, trimmed = false, overflow = false, classifiedAt = 1, reviewed = reviewed,
    )

    @Test
    fun theFirstReasonThatAppliesIsGiven() {
        assertEquals(HoldReason.LEFT_OUT, holdReason(leftOut = true, doc = null, rule = null, date = null))
        assertEquals(HoldReason.NOT_CLASSIFIED, holdReason(false, null, dated, march))
        assertEquals(HoldReason.TYPE_OFF, holdReason(false, doc(reviewed = true), dated.copy(sort = false), null))
        assertEquals(HoldReason.NEEDS_DATE, holdReason(false, doc(reviewed = false), dated, null))
        assertEquals(HoldReason.NEEDS_REVIEW, holdReason(false, doc(reviewed = false, confidence = 0.3), dated, march))
        assertEquals(HoldReason.NOT_CONFIRMED, holdReason(false, doc(reviewed = false), dated, march))
        assertNull(holdReason(false, doc(reviewed = true), dated, march))
    }

    @Test
    fun aDatedFolderNeedsTheDateForATarget() {
        assertNull(targetOf(dated, null, "a.pdf", fakeHash('a')))
        assertEquals("Invoice/2026-03/a__aaaaaaaa.pdf", targetOf(dated, march, "a.pdf", fakeHash('a')))
    }
}
