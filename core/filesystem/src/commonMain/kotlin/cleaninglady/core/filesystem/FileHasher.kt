package cleaninglady.core.filesystem

import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.CancellationException

/** Reads a file once, producing its SHA-256 and its first bytes for [MagicBytesDetector]. */
interface FileHasher {
    /** @throws Exception when the file cannot be read. */
    suspend fun fingerprint(root: String, relPath: String): Fingerprint
}

class Fingerprint(
    val fileHash: FileHash,
    /** Up to [MagicBytesDetector.HEAD_SIZE] bytes from the start of the file. */
    val head: ByteArray,
)

/**
 * Null when the file at [relPath] in [root] still has the content [fileHash] the scan saw, otherwise
 * why not, for the user: checked right before a file is moved, trashed or rewritten, so nothing changed since the
 * scan is touched.
 */
suspend fun FileHasher.contentProblem(root: String, relPath: String, fileHash: FileHash): String? = try {
    if (fingerprint(root, relPath).fileHash == fileHash) null else CHANGED_SINCE_SCAN
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    MISSING_OR_UNREADABLE
}

/** [contentProblem]: the file has other content than the scan saw. */
const val CHANGED_SINCE_SCAN = "Changed since the scan"

/** [contentProblem]: the file is gone or can't be read. */
const val MISSING_OR_UNREADABLE = "Is missing or can't be read"
