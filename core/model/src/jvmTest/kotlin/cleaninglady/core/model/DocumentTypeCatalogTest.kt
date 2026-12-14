package cleaninglady.core.model

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DocumentTypeCatalogTest {
    @AfterTest
    fun backToTheAppsOwnTypes() = DocumentTypes.install(null)

    @Test
    fun theAppsOwnTypesAreGenericWithTheBuiltInOnesLast() {
        val bundled = DocumentTypes.bundled
        assertEquals(
            listOf("MEDICAL", "OFFICIAL", "INSURANCE", "INVOICE", "CONTRACT", "BANK_STATEMENT", "UNCLASSIFIED", "PHOTO", "EBOOK"),
            bundled.types.map { it.name },
        )
        assertTrue(bundled.intro.endsWith("choose one type:"))
        assertEquals(bundled.definitions.size, bundled.definitions.map { it.color }.toSet().size, "one colour per type")
    }

    @Test
    fun aUsersFileHasItsOwnTypesInItsOrderAndTheBuiltInOnesFromTheAppsFile() {
        val catalog = DocumentTypeCatalog.parse(
            """
            {"types": [
              {"id": "EBOOK", "label": "Book", "description": "books"},
              {"id": "RECIPE", "label": "Recipe", "description": "recipes", "folder": "Kitchen/{YYYY}", "example": "pierogi.pdf"},
              {"id": "TAX", "label": "Tax", "description": "tax letters", "color": "red"}
            ]}
            """,
            base = DocumentTypes.bundled,
        )

        assertEquals(listOf("RECIPE", "TAX", "UNCLASSIFIED", "PHOTO", "EBOOK"), catalog.types.map { it.name })
        assertEquals(DocumentTypes.bundled.intro, catalog.intro)
        val recipe = catalog.definition(DocumentType("RECIPE"))!!
        assertEquals("Kitchen/{YYYY}", recipe.folder)
        assertEquals("pierogi.pdf", recipe.example)
        // The first colour nobody named: red is the tax's, grey, coral and indigo the built-in ones'.
        assertEquals("blue", recipe.color)
        assertEquals("indigo", catalog.definition(DocumentType.EBOOK)!!.color)
        assertEquals("red", catalog.definition(DocumentType("TAX"))!!.color)
        // Overridden by the file, the label for the folder too.
        assertEquals("Book", catalog.definition(DocumentType.EBOOK)!!.label)
        assertEquals("Book", catalog.definition(DocumentType.EBOOK)!!.folder)
        assertEquals(DocumentTypes.bundled.definition(DocumentType.PHOTO), catalog.definition(DocumentType.PHOTO))
    }

    @Test
    fun installedTypesAreTheOnesInUse() {
        DocumentTypes.install(DocumentTypeCatalog.parse("""{"types": [{"id": "RECIPE", "label": "Recipe", "description": "recipes"}]}""", DocumentTypes.bundled))

        assertEquals(listOf("RECIPE", "UNCLASSIFIED", "PHOTO", "EBOOK"), DocumentType.entries.map { it.name })
        assertEquals("Recipe", DocumentType("RECIPE").label)
        assertEquals("recipes", DocumentType("RECIPE").defaultDescription)
        assertEquals("Recipe", ClassificationSettings().rule(DocumentType("RECIPE")).folder)
        // A type the file doesn't have shows its name.
        assertEquals("MEDICAL", DocumentType("MEDICAL").label)
        assertNull(DocumentTypes.current.definition(DocumentType("MEDICAL")))
    }

    @Test
    fun aFileThatCantBeUsedSaysWhy() {
        fun error(json: String) = assertFailsWith<IllegalArgumentException> { DocumentTypeCatalog.parse(json, DocumentTypes.bundled) }.message!!

        assertTrue("not valid JSON" in error("{"))
        assertTrue("\"types\"" in error("""{"intro": "x"}"""))
        assertTrue("upper-case" in error("""{"types": [{"id": "tax", "label": "Tax", "description": "d"}]}"""))
        assertTrue("listed twice" in error("""{"types": [{"id": "TAX", "label": "Tax", "description": "d"}, {"id": "TAX", "label": "T", "description": "d"}]}"""))
        assertTrue("needs a \"description\"" in error("""{"types": [{"id": "TAX", "label": "Tax"}]}"""))
        assertTrue("inside the destination" in error("""{"types": [{"id": "TAX", "label": "Tax", "description": "d", "folder": "/abs"}]}"""))
        assertTrue("\"color\"" in error("""{"types": [{"id": "TAX", "label": "Tax", "description": "d", "color": "pink"}]}"""))
        // Without the app's file to take them from, the built-in types are needed.
        assertTrue("UNCLASSIFIED" in assertFailsWith<IllegalArgumentException> {
            DocumentTypeCatalog.parse("""{"intro": "Sort:", "types": []}""")
        }.message!!)
    }
}
