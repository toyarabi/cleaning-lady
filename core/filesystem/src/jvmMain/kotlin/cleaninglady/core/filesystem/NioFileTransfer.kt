package cleaninglady.core.filesystem

import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption

/**
 * [FileTransfer] with java.nio. A copy is written to a hidden `.part` file next to the target and
 * renamed when complete, so an interrupted copy never leaves a half file under the real name.
 */
class NioFileTransfer : FileTransfer {

    override fun exists(path: String): Boolean = Files.exists(Paths.get(path))

    override fun copy(source: String, target: String) {
        copyChecked(Paths.get(source), Paths.get(target))
    }

    override fun move(source: String, target: String) {
        val from = Paths.get(source)
        val to = Paths.get(target)
        if (Files.exists(to)) throw FileAlreadyExistsException(target)
        Files.createDirectories(to.parent)
        if (Files.getFileStore(from) == Files.getFileStore(to.parent)) {
            // A rename: the bytes don't change. Without REPLACE_EXISTING it fails if the target appeared meanwhile.
            Files.move(from, to)
        } else {
            copyChecked(from, to)
            Files.delete(from)
        }
    }

    private fun copyChecked(from: Path, to: Path) {
        if (Files.exists(to)) throw FileAlreadyExistsException(to.toString())
        Files.createDirectories(to.parent)
        val part = to.resolveSibling(".${to.fileName}.part")
        try {
            Files.copy(from, part, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
            if (Files.mismatch(from, part) != -1L) throw IOException("The copy of $from differs from the original")
            // No REPLACE_EXISTING: fails if the target appeared meanwhile.
            Files.move(part, to)
        } finally {
            Files.deleteIfExists(part)
        }
    }
}
