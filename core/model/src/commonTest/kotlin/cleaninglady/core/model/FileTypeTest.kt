package cleaninglady.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileTypeTest {

    @Test
    fun signatureTypeWithForeignExtensionIsMismatch() {
        assertTrue(FileType.isMismatch("pdf", FileType.JPEG))
        assertTrue(FileType.isMismatch("txt", FileType.PDF))
    }

    @Test
    fun signatureTypeWithOwnExtensionIsNotMismatch() {
        assertFalse(FileType.isMismatch("jpeg", FileType.JPEG))
        assertFalse(FileType.isMismatch("docx", FileType.ZIP))
        assertFalse(FileType.isMismatch("xls", FileType.OLE2))
    }

    @Test
    fun textWearingSignatureExtensionIsMismatch() {
        assertTrue(FileType.isMismatch("pdf", FileType.TEXT))
        assertTrue(FileType.isMismatch("png", FileType.UNKNOWN))
    }

    @Test
    fun textAndUnknownWithOtherExtensionsAreNotMismatch() {
        assertFalse(FileType.isMismatch("csv", FileType.TEXT))
        assertFalse(FileType.isMismatch("dat", FileType.UNKNOWN))
    }

    @Test
    fun noExtensionOrEmptyFileIsNeverMismatch() {
        assertFalse(FileType.isMismatch("", FileType.PDF))
        assertFalse(FileType.isMismatch("pdf", FileType.EMPTY))
    }

    @Test
    fun extensionOfHandlesEdgeCases() {
        assertEquals("pdf", extensionOf("Report.PDF"))
        assertEquals("gz", extensionOf("backup.tar.gz"))
        assertEquals("", extensionOf(".bashrc"))
        assertEquals("", extensionOf("README"))
        assertEquals("", extensionOf("trailing."))
    }
}
