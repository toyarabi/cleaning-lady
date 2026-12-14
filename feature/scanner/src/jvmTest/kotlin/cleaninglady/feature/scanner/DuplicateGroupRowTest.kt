package cleaninglady.feature.scanner

import cleaninglady.core.model.FileType
import cleaninglady.core.model.value.FileHash
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The screen state can't represent a group with no kept copy (or two). */
class DuplicateGroupRowTest {

    private fun copy(id: Long, keep: Boolean) = DuplicateCopy(id, "f$id.pdf", "Inbox/", "2026-09-01", isOldest = id == 1L, keep = keep)

    private fun group(vararg keeps: Boolean) =
        DuplicateGroupRow(1, FileHash("abc".padStart(64, '0')), FileType.PDF, "pdf", 100, keeps.mapIndexed { i, keep -> copy(i + 1L, keep) })

    @Test
    fun exactlyOneKeptIsAllowed() {
        assertEquals(1, group(false, true, false).copies.count { it.keep })
    }

    @Test
    fun deletingEveryCopyIsRejected() {
        assertFailsWith<IllegalArgumentException> { group(false, false) }
        assertFailsWith<IllegalArgumentException> { group(false, false, false) }
    }

    @Test
    fun keepingTwoCopiesIsRejected() {
        assertFailsWith<IllegalArgumentException> { group(true, true, false) }
    }

    @Test
    fun theSampleDataFollowsTheRule() {
        SampleScannerData.complete.let { (it.scan as ScannerScan.Finished).duplicates.groups }
            .forEach { g -> assertEquals(1, g.copies.count { it.keep }, "group ${g.number}") }
    }
}
