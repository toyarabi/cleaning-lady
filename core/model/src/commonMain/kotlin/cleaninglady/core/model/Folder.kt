package cleaninglady.core.model

/** A folder the user added. [path] is absolute and normalized. Times are epoch millis. */
data class Folder(
    val id: Long,
    val path: String,
    val options: ScanOptions,
    val addedAt: Long,
)

data class ScanOptions(
    val includeSubfolders: Boolean = true,
    val includeHidden: Boolean = false,
    /** After the scan, check images and scanned PDF pages for sideways or upside-down pages. */
    val checkRotation: Boolean = true,
)

/** The folder's own name, the last segment of its absolute [path]: "Inbox". */
fun folderName(path: String): String = path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
