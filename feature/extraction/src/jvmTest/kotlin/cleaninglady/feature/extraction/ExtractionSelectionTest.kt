package cleaninglady.feature.extraction

import cleaninglady.core.model.value.FileHash
import cleaninglady.core.model.FileKind
import cleaninglady.core.model.FileType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExtractionSelectionTest {
    private fun row(id: Long, type: FileType = FileType.PDF, ext: String = "pdf", size: Long = 1000, status: ContentStatus = ContentStatus.NotExtracted) =
        ContentRow(
            id = id, name = "f$id.$ext", relPath = "f$id.$ext", type = type, extension = ext, extensionMismatch = false, fileHash = FileHash(id.toString().padStart(64, '0')),
            size = size, modifiedAt = 0, modifiedLabel = "", kind = FileKind.DOCUMENT, status = status,
        )

    private val rows = listOf(
        row(1),
        row(2, status = ContentStatus.Extracted(chars = 10, pageCount = 1)),
        row(3, status = ContentStatus.Unreadable("Password-protected")),
        row(4, status = ContentStatus.NeedsOcr(pages = 1, pageCount = 2, chars = 5)),
        row(5, type = FileType.PNG, ext = "png", size = 30L * 1024 * 1024),
    )

    @Test
    fun statusEntriesPickTheirFiles() {
        assertEquals(setOf(1L, 5L), idsFor("status:notExtracted", rows))
        assertEquals(setOf(2L), idsFor("status:extracted", rows))
        assertEquals(setOf(3L), idsFor("status:unreadable", rows))
        assertEquals(setOf(4L), idsFor("status:needsOcr", rows))
    }

    @Test
    fun sizeEntryPicksFilesOver20Mb() {
        assertEquals(setOf(5L), idsFor("size:large", rows))
    }

    @Test
    fun anUnknownEntryPicksNothing() {
        assertEquals(emptySet(), idsFor("nope", rows))
    }

    @Test
    fun menuCountsTheShownRowsAndHidesKindsWithoutFiles() {
        val menu = selectMenu(rows)
        val byId = menu.flatMap { it.items }.associateBy { it.id }
        assertEquals(2, byId.getValue("status:notExtracted").count)
        assertEquals(4, byId.getValue("kind:DOCUMENTS").count)
        assertEquals(1, byId.getValue("kind:IMAGES").count)
        assertFalse("kind:ARCHIVES" in byId)
        assertTrue(menu.map { it.head }.containsAll(listOf("By status", "By kind", "By size")))
    }
}
