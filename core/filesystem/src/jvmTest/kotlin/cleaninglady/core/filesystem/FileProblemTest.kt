package cleaninglady.core.filesystem

import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException
import kotlin.test.Test
import kotlin.test.assertEquals

class FileProblemTest {
    @Test
    fun theJvmExceptionsAreNamedByWhatHappened() {
        assertEquals(FileProblem.MISSING, NoSuchFileException("a").fileProblem())
        assertEquals(FileProblem.MISSING, FileNotFoundException("a").fileProblem())
        assertEquals(FileProblem.PERMISSION_DENIED, AccessDeniedException("a").fileProblem())
        assertEquals(FileProblem.OTHER, IOException("disk").fileProblem())
    }
}
