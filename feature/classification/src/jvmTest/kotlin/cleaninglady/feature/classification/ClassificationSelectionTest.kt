package cleaninglady.feature.classification

import cleaninglady.core.model.FileKind
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FileType
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import cleaninglady.core.model.value.FileHash

class ClassificationSelectionTest {
    private fun classified(type: DocumentType, review: Boolean = false, corrected: Boolean = false) = DocumentStatus.Classified(
        type = type, modelType = type, confidence = 0.9, date = LocalDate(2026, 9, 1), modelDate = LocalDate(2026, 9, 1),
        typeCorrected = corrected, dateCorrected = false, needsReview = review, reviewed = false, overflow = false,
    )

    private fun row(sha: String, status: DocumentStatus, kind: FileKind = FileKind.DOCUMENT, size: Long = 1000) = DocumentRow(
        fileHash = FileHash("0".repeat(64 - sha.length) + sha), fileId = 1, name = sha, relPath = sha, fileType = FileType.PDF, extension = "pdf", extensionMismatch = false,
        size = size, kind = kind, status = status,
    )

    private val rows = listOf(
        row("a", classified(DocumentType("INVOICE"))),
        row("b", classified(DocumentType("INVOICE"), review = true)),
        row("c", classified(DocumentType("OFFICIAL"), corrected = true)),
        row("d", DocumentStatus.NotClassified, kind = FileKind.IMAGE, size = 30L * 1024 * 1024),
    )

    @Test
    fun typeAndStatusEntriesPickTheirDocuments() {
        assertEquals(setOf(FileHash("a".padStart(64, '0')), FileHash("b".padStart(64, '0'))), shasFor("type:INVOICE", rows))
        assertEquals(setOf(FileHash("d".padStart(64, '0'))), shasFor("status:notClassified", rows))
        assertEquals(setOf(FileHash("b".padStart(64, '0'))), shasFor("status:needsReview", rows))
        assertEquals(setOf(FileHash("c".padStart(64, '0'))), shasFor("status:corrected", rows))
        assertEquals(setOf(FileHash("a".padStart(64, '0')), FileHash("b".padStart(64, '0')), FileHash("c".padStart(64, '0'))), shasFor("status:toConfirm", rows))
        assertEquals(setOf(FileHash("d".padStart(64, '0'))), shasFor("kind:Image", rows))
        assertEquals(setOf(FileHash("d".padStart(64, '0'))), shasFor("size:large", rows))
        assertEquals(emptySet(), shasFor("nope", rows))
    }

    @Test
    fun menuLeavesOutTypesAndKindsWithoutDocuments() {
        val byId = selectMenu(rows).flatMap { it.items }.associateBy { it.id }
        assertEquals(2, byId.getValue("type:INVOICE").count)
        assertFalse("type:MEDICAL" in byId)
        assertFalse("kind:Text" in byId)
        assertEquals(1, byId.getValue("status:corrected").count)
        assertTrue(selectMenu(rows).map { it.head }.containsAll(listOf("By type", "By status", "By kind", "By size")))
    }
}
