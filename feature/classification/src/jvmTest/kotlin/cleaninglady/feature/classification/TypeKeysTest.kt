package cleaninglady.feature.classification

import androidx.compose.ui.input.key.Key
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.DocumentTypeCatalog
import cleaninglady.core.model.DocumentTypes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TypeKeysTest {
    @AfterTest
    fun backToTheAppsOwnTypes() = DocumentTypes.install(null)

    @Test
    fun numberKeysPickTheTypesInOrderAndPAndEPhotoAndEbook() {
        // The app's own: six types, then Unclassified.
        assertEquals(DocumentType("MEDICAL"), typeOfKey(Key.One))
        assertEquals(DocumentType.UNCLASSIFIED, typeOfKey(Key.Seven))
        assertNull(typeOfKey(Key.Eight))
        assertEquals(DocumentType.PHOTO, typeOfKey(Key.P))
        assertEquals(DocumentType.EBOOK, typeOfKey(Key.E))
        assertEquals("1–7, P, E", typeKeyRange)
    }

    @Test
    fun aTypeAfterTheTenthHasNoKey() {
        val types = (1..10).joinToString { """{"id": "T$it", "label": "Type $it", "description": "d"}""" }
        DocumentTypes.install(DocumentTypeCatalog.parse("""{"types": [$types]}""", DocumentTypes.bundled))

        assertEquals(DocumentType("T10"), typeOfKey(Key.Zero))
        assertNull(typeKey(DocumentType.UNCLASSIFIED))
        assertEquals(Key.P, typeKey(DocumentType.PHOTO))
        assertEquals("1–9, 0, P, E", typeKeyRange)
    }
}
