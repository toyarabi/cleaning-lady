package cleaninglady.core.filesystem

import java.awt.Desktop
import java.awt.GraphicsEnvironment
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException

/**
 * [FileTrash] over `java.awt.Desktop.moveToTrash`: the macOS Trash and the Windows Recycle Bin,
 * where the user can restore files. Unavailable when headless or on desktops without a Trash.
 */
class DesktopTrash : FileTrash {

    override val isAvailable: Boolean by lazy {
        !GraphicsEnvironment.isHeadless() && Desktop.isDesktopSupported() &&
            Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH)
    }

    override fun moveToTrash(root: String, relPath: String) {
        check(isAvailable) { "No Trash available" }
        // Never anything outside the folder.
        val path = resolveInside(root, relPath)
        if (!Files.exists(path)) throw NoSuchFileException(path.toString())
        if (!Desktop.getDesktop().moveToTrash(path.toFile())) throw IOException("The system didn't move it to the Trash")
    }
}
