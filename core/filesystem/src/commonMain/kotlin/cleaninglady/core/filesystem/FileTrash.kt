package cleaninglady.core.filesystem

/** Moves files to the platform's Trash / Recycle Bin. Never deletes permanently. */
interface FileTrash {
    /** False where the platform has no Trash the app can use; nothing may be removed then. */
    val isAvailable: Boolean

    /** @throws Exception when the file couldn't be moved (missing, permission, refused). */
    fun moveToTrash(root: String, relPath: String)
}
