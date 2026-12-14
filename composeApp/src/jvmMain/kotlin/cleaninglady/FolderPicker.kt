package cleaninglady

import cleaninglady.core.filesystem.FolderPaths
import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser

/**
 * Native "choose a folder" dialog. Modal: call it on the UI thread.
 * Returns the normalized absolute path, or null when the user cancelled.
 */
object FolderPicker {

    private val log = KotlinLogging.logger {}

    fun pick(parent: Frame?): String? {
        log.info { "Folder picker opened" }
        val chosen = if (isMac) pickMac(parent) else pickSwing(parent)
        val path = chosen?.let { FolderPaths.normalize(it.path) }
        log.info { if (path == null) "Folder picker cancelled" else "Folder picked: $path" }
        return path
    }

    private val isMac = "mac" in System.getProperty("os.name").lowercase()

    /** AWT's FileDialog is the real Finder panel; this property switches it to folders. */
    private fun pickMac(parent: Frame?): File? {
        val key = "apple.awt.fileDialogForDirectories"
        System.setProperty(key, "true")
        try {
            val dialog = FileDialog(parent, "Choose a folder", FileDialog.LOAD)
            dialog.isVisible = true
            val dir = dialog.directory ?: return null
            val name = dialog.file ?: return null
            return File(dir, name)
        } finally {
            System.clearProperty(key)
        }
    }

    /** FileDialog can't pick folders on Windows; JFileChooser can. */
    private fun pickSwing(parent: Frame?): File? {
        val chooser = JFileChooser().apply {
            dialogTitle = "Choose a folder"
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
        }
        return if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }
}
