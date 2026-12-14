package cleaninglady.core.filesystem

import cleaninglady.core.model.ScanOptions
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes

/** [FolderWalker] on java.nio. Depth-first, entries sorted by name so results are stable. */
class NioFolderWalker : FolderWalker {

    override fun walk(root: String, options: ScanOptions): Sequence<WalkEntry> {
        val rootPath = Paths.get(root)
        require(Files.isDirectory(rootPath)) { "Not a folder: $root" }
        // Listing the root up front makes an unreadable root fail the scan instead of yielding one error.
        val rootChildren = list(rootPath)

        return sequence {
            val pending = ArrayDeque<Pair<Path, List<Path>>>()
            pending.addLast(rootPath to rootChildren)
            while (pending.isNotEmpty()) {
                val (_, children) = pending.removeLast()
                val subfolders = mutableListOf<Path>()
                for (child in children) {
                    val relPath = rootPath.relativize(child).joinToString("/")
                    val attrs = try {
                        Files.readAttributes(child, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    } catch (e: IOException) {
                        yield(WalkEntry.Failed(relPath, e.reason()))
                        continue
                    }
                    if (attrs.isSymbolicLink) continue
                    val name = child.fileName.toString()
                    if (attrs.isDirectory) {
                        if (name == ".git") continue
                        if (!options.includeHidden && isHidden(child, name)) continue
                        if (options.includeSubfolders) subfolders.add(child)
                    } else if (attrs.isRegularFile) {
                        if (!options.includeHidden && isHidden(child, name)) continue
                        yield(WalkEntry.File(relPath, attrs.size(), attrs.lastModifiedTime().toMillis()))
                    }
                }
                // Reversed so the stack pops subfolders in name order.
                for (dir in subfolders.asReversed()) {
                    try {
                        pending.addLast(dir to list(dir))
                    } catch (e: IOException) {
                        yield(WalkEntry.Failed(rootPath.relativize(dir).joinToString("/"), e.reason()))
                    }
                }
            }
        }
    }

    private fun list(dir: Path): List<Path> =
        Files.newDirectoryStream(dir).use { stream -> stream.sortedBy { it.fileName.toString() } }

    /** Dot-files everywhere, plus the hidden attribute on Windows. */
    private fun isHidden(path: Path, name: String): Boolean =
        name.startsWith(".") || try {
            Files.isHidden(path)
        } catch (_: IOException) {
            false
        }

    private fun IOException.reason(): String = when (this) {
        is java.nio.file.AccessDeniedException -> "Permission denied"
        is java.nio.file.NoSuchFileException -> "Disappeared during scan"
        else -> message ?: javaClass.simpleName
    }
}
