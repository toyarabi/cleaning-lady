package cleaninglady.core.model

import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.flow.Flow

// Storage ports. Implemented by :core:database (SQLite); services depend only on these.
// The threading contract of every port in the app:
// - suspend functions are main-safe: an adapter that blocks moves to the IO dispatcher itself;
// - plain functions (the repositories here, the file transfer, the rotator) are blocking I/O: call them
//   off the main thread, on the ioDispatcher the app passes in;
// - flows emit on every change and may be collected anywhere.

interface FolderRepository {
    /** Adds the folder, or returns the existing one with the same [path]. */
    fun add(path: String, options: ScanOptions, now: Long): Folder
    fun folder(id: Long): Folder?
    fun folders(): List<Folder>
    fun observeAll(): Flow<List<Folder>>
    fun updateOptions(id: Long, options: ScanOptions)

    /** Also deletes the folder's scans and files. */
    fun remove(id: Long)
}

interface ScanRepository {
    /** Creates a RUNNING scan and returns its id. */
    fun start(folderId: Long, now: Long): Long
    fun updateCounts(scanId: Long, counts: ScanCounts)
    fun finish(scanId: Long, status: ScanStatus, now: Long, errorMessage: String? = null)
    fun scan(id: Long): Scan?
    fun latest(folderId: Long): Scan?
    fun observeLatest(folderId: Long): Flow<Scan?>

    /** Marks scans left RUNNING by a previous run of the app as INTERRUPTED. Returns how many. */
    fun markRunningAsInterrupted(now: Long): Long
}

interface FileRepository {
    fun find(folderId: Long, relPath: String): ScannedFile?

    /** Applies [writes] in one transaction, stamping every file with [scanId] as last seen. */
    fun saveBatch(folderId: Long, scanId: Long, writes: List<FileWrite>)

    /** Deletes files not seen by [scanId] (gone from disk). Returns how many. */
    fun removeMissing(folderId: Long, scanId: Long): Int
    fun files(folderId: Long): List<ScannedFile>
    fun summary(folderId: Long): FolderSummary
    fun observeSummary(folderId: Long): Flow<FolderSummary>

    /** Largest reclaimable space first. */
    fun duplicateGroups(folderId: Long): List<DuplicateGroup>

    /** Copies of [folderId]'s contents in other scanned folders (empty files left out), by content then path. */
    fun copiesInOtherFolders(folderId: Long): List<OtherCopy>
    fun mismatches(folderId: Long): List<ScannedFile>
    fun unreadable(folderId: Long): List<ScannedFile>
}

/** A copy of a content in another scanned folder: that folder's absolute path and the copy's path in it. */
data class OtherCopy(val fileHash: FileHash, val folderPath: String, val relPath: String)

sealed interface FileWrite {
    /** Size and modified time match the stored row: only mark it as seen. */
    data class Unchanged(val fileId: Long) : FileWrite

    /** New or changed file: insert or replace everything except when it was first seen. */
    data class Upsert(
        val relPath: String,
        val size: Long,
        val modifiedAt: Long,
        val fileHash: FileHash?,
        val detectedType: FileType?,
        val extensionMismatch: Boolean,
        val error: String?,
    ) : FileWrite
}

data class FolderSummary(
    val files: Long = 0,
    val bytes: Long = 0,
    val mismatches: Long = 0,
    val unreadable: Long = 0,
    /** Sets of identical non-empty files. */
    val duplicateGroups: Long = 0,
    /** All files in those sets, originals included. */
    val duplicateFiles: Long = 0,
    /** Bytes freed by keeping one copy of each set. */
    val reclaimableBytes: Long = 0,
)

/**
 * Files with the same content. Exactly one copy is always kept: removing copies goes through
 * [toRemove], which is given the copy to keep, so no caller can remove every copy.
 */
data class DuplicateGroup(val fileHash: FileHash, val size: Long, val files: List<ScannedFile>) {

    /** Oldest first (modified time, then path). */
    val sorted: List<ScannedFile> get() = files.sortedWith(compareBy({ it.modifiedAt }, { it.relPath }))

    /** The copy kept unless the user picks another. */
    val oldest: ScannedFile get() = sorted.first()

    fun contains(fileId: Long): Boolean = files.any { it.id == fileId }

    /** Every copy except [keepId]. Throws if [keepId] isn't in this group. */
    fun toRemove(keepId: Long): List<ScannedFile> {
        require(contains(keepId)) { "File #$keepId is not a copy in duplicate group ${fileHash.value}" }
        return sorted.filter { it.id != keepId }
    }
}

/**
 * The Cleaning screen's "Use new location" choices, by folder and content (SHA-256), kept between
 * launches. A content without one keeps its archived copy (the default).
 */
interface SortChoiceRepository {
    /** Contents of [folderId] the user files at the new location; emits on every change. */
    fun observeUseNew(folderId: Long): Flow<Set<FileHash>>

    fun setUseNew(folderId: Long, fileHash: FileHash, useNew: Boolean)

    /** Drops the choices for [fileHashes], e.g. once they were carried out. */
    fun forget(folderId: Long, fileHashes: Collection<FileHash>)
}

/**
 * Contents the user left out of every step, by folder and content hash (SHA-256), kept between
 * launches: extraction, classification and Cleaning skip them until they are included again. A
 * hash covers every copy of the file, however it is named or moved.
 */
interface LeftOutRepository {
    /** The left-out contents of [folderId]; emits on every change. */
    fun observe(folderId: Long): Flow<Set<FileHash>>

    /** Blocking. */
    fun fileHashes(folderId: Long): Set<FileHash>

    fun set(folderId: Long, fileHashes: Collection<FileHash>, leftOut: Boolean)
}

/**
 * The filing history: every file a Move / Copy or its Undo handled, kept for good, whatever happens
 * to the scanned folder later.
 */
interface FilingRepository {
    fun record(record: FilingRecord)

    /** Everything done with [fileHash]'s content, oldest first. */
    fun forContent(fileHash: FileHash): List<FilingRecord>

    /** Everything done with the contents of [folderId] (empty files left out), newest first for each content. */
    fun forFolderContents(folderId: Long): List<FilingRecord>
}

data class FilingRecord(
    /** When the run started; groups one Move / Copy / Undo. Epoch ms. */
    val runAt: Long,
    val filedAt: Long,
    val fileHash: FileHash,
    val size: Long?,
    /** The scanned folder's absolute path and the file's path in it. */
    val sourceFolder: String,
    val sourcePath: String,
    /** The destination's absolute path. */
    val destination: String,
    val mode: SortMode,
    val outcome: FilingOutcome,
    /** Relative to [destination]: where it went, or the archived copy it matched. */
    val target: String?,
    /** [FilingOutcome.REPLACED]: archived copies sent to the Trash, relative to [destination]. */
    val trashedArchived: List<String> = emptyList(),
    val type: DocumentType?,
    val date: String?,
    /** Why it was skipped or failed. */
    val detail: String? = null,
)

enum class FilingOutcome {
    MOVED, COPIED, REPLACED, TRASHED, ALREADY_THERE, SKIPPED, FAILED,

    /** Undo: put back (moved back, or the copy sent to the Trash). */
    UNDONE, UNDO_SKIPPED, UNDO_FAILED,
}
