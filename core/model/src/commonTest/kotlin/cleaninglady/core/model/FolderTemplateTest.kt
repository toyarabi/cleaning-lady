package cleaninglady.core.model

import cleaninglady.core.model.value.FileHash
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FolderTemplateTest {

fun validHash(prefix: String = "0"): FileHash {
    val suffix = "0".repeat(64 - prefix.length)
    return FileHash(prefix + suffix)
}

fun shortHash(length: Int): FileHash {
    require(length in 1..64) { "length must be 1-64" }
    val prefix = "a".repeat(length)
    val suffix = "0".repeat(64 - length)
    return FileHash(prefix + suffix)
}
    @Test
    fun rendersTheDateParts() {
        val date = LocalDate(2026, 3, 4)
        assertEquals("Medical/2026/03/04", FolderTemplate.render("Medical/{YYYY}/{MM}/{DD}", date))
        assertEquals("Medical/2026-03", FolderTemplate.render("Medical/{YYYY-MM}/", date))
        assertEquals("Invoice/2026-03-04", FolderTemplate.render("Invoice/{date}", date))
        assertEquals("Unclassified", FolderTemplate.render("Unclassified", null))
    }

    @Test
    fun defaultFoldersUseADateExceptForUndatedTypes() {
        val undated = setOf(DocumentType.UNCLASSIFIED, DocumentType.EBOOK)
        for (type in DocumentType.entries) {
            val folder = type.defaultRule.folder
            assertNull(FolderTemplate.error(folder), "$type")
            assertEquals(type !in undated, FolderTemplate.usesDate(folder), "$type: $folder")
        }
        assertEquals("Bank statement/{YYYY-MM}", DocumentType("BANK_STATEMENT").defaultRule.folder)
        assertEquals("photos/{YYYY-MM}", DocumentType.PHOTO.defaultRule.folder)
        assertEquals("Ebook", DocumentType.EBOOK.defaultRule.folder)
    }

    @Test
    fun errors() {
        assertEquals("Enter a folder", FolderTemplate.error(" "))
        assertEquals("Can't contain < > : \" | ? *", FolderTemplate.error("Medical/a:b"))
        assertEquals("Must be a path inside the destination folder", FolderTemplate.error("/Medical"))
        assertEquals("Must be a path inside the destination folder", FolderTemplate.error("~/Medical"))
        // The drive colon is caught first, as in the design.
        assertEquals("Can't contain < > : \" | ? *", FolderTemplate.error("C:\\Medical"))
        assertEquals("Must be a path inside the destination folder", FolderTemplate.error("\\\\server\\x"))
        assertEquals("Must be a path inside the destination folder", FolderTemplate.error("Medical/../x"))
        assertEquals("Unknown placeholder {institution}", FolderTemplate.error("Official/{institution}"))
        assertNull(FolderTemplate.error("Medical/{YYYY-MM}"))
        assertNull(FolderTemplate.error("Dokumentacja medyczna/{YYYY} {MM}"))
    }

    @Test
    fun fileNameKeepsTheNameAndAddsTheHash() {
        val hash = FileHash("0a1b2c3d" + "4e5f6789" + "abcdef01" + "23456789" + "abcdef01" + "23456789" + "abcdef01" + "23456789")
        assertEquals("wyniki krwi__0a1b2c3d.PDF", FolderTemplate.fileName("wyniki krwi.PDF", hash))
        assertEquals("README__0a1b2c3d", FolderTemplate.fileName("README", hash))
        assertEquals(".bashrc__0a1b2c3d", FolderTemplate.fileName(".bashrc", hash))
    }

    @Test
    fun defaults() {
        val settings = ClassificationSettings()
        assertEquals("Medical/{YYYY-MM}", settings.rule(DocumentType("MEDICAL")).folder)
        assertEquals("Unclassified", settings.rule(DocumentType.UNCLASSIFIED).folder)
        assertTrue(DocumentType.entries.all { settings.rule(it).sort })
        assertTrue(FolderTemplate.usesDate(settings.rule(DocumentType("INVOICE")).folder))
        assertFalse(FolderTemplate.usesDate(settings.rule(DocumentType.UNCLASSIFIED).folder))
    }
}
