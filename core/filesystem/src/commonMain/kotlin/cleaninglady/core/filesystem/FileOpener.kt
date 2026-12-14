package cleaninglady.core.filesystem

/** Hands a file of a folder to the system: open it in its default app, or show it in the file manager. */
interface FileOpener {
    /** @throws Exception when the file can't be opened (missing, no app for it, refused). */
    fun open(root: String, relPath: String)

    /** Opens the file manager at the file, selected where the platform allows it. */
    fun reveal(root: String, relPath: String)
}
