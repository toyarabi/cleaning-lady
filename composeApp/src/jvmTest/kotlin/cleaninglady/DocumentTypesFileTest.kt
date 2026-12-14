package cleaninglady

import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.DocumentTypes
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DocumentTypesFileTest {
    private val dir = Files.createTempDirectory("types").toFile()
    private val file = dir.resolve(DocumentTypesFile.NAME)

    @AfterTest
    fun backToTheAppsOwnTypes() {
        DocumentTypes.install(null)
        dir.deleteRecursively()
    }

    @Test
    fun withoutAFileTheAppsOwnTypesAreUsed() {
        DocumentTypesFile.install(dir)

        assertEquals(DocumentTypes.bundled.types, DocumentType.entries)
    }

    @Test
    fun theUsersFileIsUsed() {
        file.writeText("""{"types": [{"id": "RECIPE", "label": "Recipe", "description": "recipes"}]}""")

        DocumentTypesFile.install(dir)

        assertEquals(listOf("RECIPE", "UNCLASSIFIED", "PHOTO", "EBOOK"), DocumentType.entries.map { it.name })
    }

    @Test
    fun aFileThatCantBeUsedLeavesTheAppsOwnTypes() {
        file.writeText("""{"types": [{"id": "recipe"}]}""")

        assertNull(DocumentTypesFile.load(file))
        DocumentTypesFile.install(dir)
        assertEquals(DocumentTypes.bundled.types, DocumentType.entries)
    }
}
