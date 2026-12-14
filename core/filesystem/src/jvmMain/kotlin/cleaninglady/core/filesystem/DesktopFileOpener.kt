package cleaninglady.core.filesystem

import java.awt.Desktop
import java.io.File
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path

/**
 * [FileOpener] over `java.awt.Desktop`. "Show in folder" selects the file in Finder (`open -R`) and
 * Explorer (`explorer /select,`); elsewhere it opens the file's folder.
 */
class DesktopFileOpener : FileOpener {

    private val os = System.getProperty("os.name").orEmpty().lowercase()

    override fun open(root: String, relPath: String) {
        Desktop.getDesktop().open(resolve(root, relPath).toFile())
    }

    override fun reveal(root: String, relPath: String) {
        val path = resolve(root, relPath)
        when {
            "mac" in os -> ProcessBuilder("open", "-R", path.toString()).start()
            "win" in os -> ProcessBuilder("explorer.exe", "/select,", path.toString()).start()
            Desktop.getDesktop().isSupported(Desktop.Action.BROWSE_FILE_DIR) -> Desktop.getDesktop().browseFileDirectory(path.toFile())
            else -> Desktop.getDesktop().open(path.parent.toFile())
        }
    }

    private fun resolve(root: String, relPath: String): Path {
        // Never anything outside the folder.
        val path = resolveInside(root, relPath)
        if (!Files.exists(path)) throw NoSuchFileException(path.toString())
        return path
    }
}
