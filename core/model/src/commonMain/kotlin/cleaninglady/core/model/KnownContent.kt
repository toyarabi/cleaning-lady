package cleaninglady.core.model

import cleaninglady.core.model.value.FileHash

/**
 * Where a content of a scanned folder is already, outside that folder: the files the user has had
 * before, so they don't need extracting, classifying or filing again.
 */
data class KnownContent(
    val fileHash: FileHash,
    /** Files in the destination (the archive) with this content, relative to it. */
    val inArchive: List<String> = emptyList(),
    /** The latest Move / Copy that put this content in an archive, when no Undo came after it. */
    val filed: FilingRecord? = null,
    /** Copies in other scanned folders, absolute paths. */
    val inOtherFolders: List<String> = emptyList(),
) {
    val isKnown: Boolean get() = inArchive.isNotEmpty() || filed != null || inOtherFolders.isNotEmpty()
}

/** The archive part of [KnownContentFinder]: the destination folder read and compared by content. */
sealed interface ArchiveCheck {
    /** No destination is set in Settings → Classification. */
    data object NoDestination : ArchiveCheck

    /** [found]: the folder's contents in the destination, with their paths there. */
    data class Done(val destination: String, val found: Map<FileHash, List<String>>) : ArchiveCheck

    data class Failed(val destination: String, val reason: String) : ArchiveCheck
}

/** Finds which contents of a scanned folder the user already has; see [KnownContent]. */
interface KnownContentFinder {
    /** From the app's own records: other scanned folders and the filing history. Blocking: call it off the main thread. */
    fun fromRecords(folderId: Long): Map<FileHash, KnownContent>

    /** Reads the destination and compares by content (only files of a matching size are hashed). */
    suspend fun inArchive(folderId: Long): ArchiveCheck
}
