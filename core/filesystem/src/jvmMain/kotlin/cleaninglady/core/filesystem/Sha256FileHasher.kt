package cleaninglady.core.filesystem

import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.file.Files
import java.security.MessageDigest

/**
 * [FileHasher] that streams the file once, on [ioDispatcher] (`Dispatchers.IO`, main-safe). Checks for cancellation
 * between chunks, so cancelling doesn't wait for a multi-GB file.
 */
class Sha256FileHasher(
    private val bufferSize: Int = 64 * 1024,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FileHasher {

    override suspend fun fingerprint(root: String, relPath: String): Fingerprint = withContext(ioDispatcher) {
        val digest = MessageDigest.getInstance("SHA-256")
        val head = ByteArray(MagicBytesDetector.HEAD_SIZE)
        var headLength = 0
        val buffer = ByteArray(bufferSize)
        // Missing before: hashing read any path the database held.
        Files.newInputStream(resolveInside(root, relPath)).use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                if (headLength < head.size) {
                    val n = minOf(read, head.size - headLength)
                    buffer.copyInto(head, headLength, 0, n)
                    headLength += n
                }
                digest.update(buffer, 0, read)
            }
        }
        Fingerprint(FileHash(digest.digest().toHex()), head.copyOf(headLength))
    }

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
}
