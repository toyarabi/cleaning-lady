package cleaninglady.core.filesystem

import cleaninglady.core.model.ScanOptions

/**
 * Lists the files under a folder. Lazy: the caller can stop (or be cancelled) between entries.
 *
 * Always skips `.git` directories and symbolic links (no cycles, never leaves the root).
 * Hidden files and folders are skipped unless [ScanOptions.includeHidden].
 */
interface FolderWalker {
    /** @throws Exception when [root] is not a readable directory. */
    fun walk(root: String, options: ScanOptions): Sequence<WalkEntry>
}

sealed interface WalkEntry {
    /** Relative to the root, always `/`-separated. */
    val relPath: String

    data class File(override val relPath: String, val size: Long, val modifiedAt: Long) : WalkEntry

    /** A folder that could not be listed, or an entry whose attributes could not be read. */
    data class Failed(override val relPath: String, val reason: String) : WalkEntry
}
