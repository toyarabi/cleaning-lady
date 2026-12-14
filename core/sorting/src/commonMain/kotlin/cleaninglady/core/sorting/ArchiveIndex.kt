package cleaninglady.core.sorting

import cleaninglady.core.filesystem.FileHasher
import cleaninglady.core.filesystem.FileTransfer
import cleaninglady.core.filesystem.FolderWalker
import cleaninglady.core.filesystem.WalkEntry
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.CancellationException

/**
 * The files already in the destination, by size; hashed only when a document of the same size
 * is looked for, and each at most once.
 */
internal class ArchiveIndex(private val root: String, private val bySize: Map<Long, List<String>>, private val paths: Set<String>) {
    private val hashes = HashMap<String, FileHash?>()

    fun contains(relPath: String) = relPath in paths

    /** Every archived file with this content, in path order. */
    suspend fun findAll(fileHash: FileHash, size: Long, hasher: FileHasher): List<String> =
        bySize[size].orEmpty().sorted().filter { path ->
            hashes.getOrPut(path) {
                try {
                    hasher.fingerprint(root, path).fileHash
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            } == fileHash
        }

    companion object {
        /** For a preview that doesn't read the destination. */
        val EMPTY = ArchiveIndex("", emptyMap(), emptySet())

        /**
         * Walks [destination]; a scanned folder inside it is left out, so its own files don't
         * count as sorted. A destination that doesn't exist yet is empty.
         */
        fun read(destination: String, folderPath: String, walker: FolderWalker, transfer: FileTransfer, onProgress: (Int) -> Unit): ArchiveIndex {
            if (!transfer.exists(destination)) return ArchiveIndex(destination, emptyMap(), emptySet())
            val skip = relativeTo(destination, folderPath)
            val bySize = HashMap<Long, MutableList<String>>()
            val paths = HashSet<String>()
            var count = 0
            for (entry in walker.walk(destination, ScanOptions(includeSubfolders = true, includeHidden = false))) {
                if (entry !is WalkEntry.File) continue
                if (skip != null && (entry.relPath + "/").startsWith("$skip/")) continue
                bySize.getOrPut(entry.size) { ArrayList() } += entry.relPath
                paths += entry.relPath
                if (++count % 500 == 0) onProgress(count)
            }
            onProgress(count)
            return ArchiveIndex(destination, bySize, paths)
        }
    }
}
