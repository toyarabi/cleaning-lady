package cleaninglady.core.model

import cleaninglady.core.model.value.FileHash

/** A file found by a scan. Times are epoch millis. */
data class ScannedFile(
    val id: Long,
    val folderId: Long,
    /** Relative to the folder root, always `/`-separated. */
    val relPath: String,
    val size: Long,
    val modifiedAt: Long,
    /** Lowercase hex. Null when the file could not be read. */
    val fileHash: FileHash?,
    /** Null when the file could not be read. */
    val detectedType: FileType?,
    val extensionMismatch: Boolean,
    /** Why the file could not be read, null when it was read fine. */
    val error: String?,
    val firstSeenScanId: Long,
    val lastSeenScanId: Long,
) {
    val name: String get() = relPath.substringAfterLast('/')
    val extension: String get() = extensionOf(name)
}

/** Lowercase extension without the dot, "" when there is none. Leading-dot names like ".bashrc" have none. */
fun extensionOf(fileName: String): String {
    val dot = fileName.lastIndexOf('.')
    return if (dot <= 0 || dot == fileName.lastIndex) "" else fileName.substring(dot + 1).lowercase()
}
