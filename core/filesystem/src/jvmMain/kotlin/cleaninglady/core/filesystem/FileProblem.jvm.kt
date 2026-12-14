package cleaninglady.core.filesystem

import java.io.FileNotFoundException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException

actual fun Throwable.fileProblem(): FileProblem = when (this) {
    is NoSuchFileException, is FileNotFoundException -> FileProblem.MISSING
    is AccessDeniedException, is SecurityException -> FileProblem.PERMISSION_DENIED
    else -> FileProblem.OTHER
}
