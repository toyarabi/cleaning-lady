package cleaninglady.core.scanning

import cleaninglady.core.model.ScanRunner
import cleaninglady.core.filesystem.contentProblem
import cleaninglady.core.filesystem.FileHasher
import cleaninglady.core.filesystem.FileTrash
import cleaninglady.core.model.DuplicateGroup
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.ScannedFile
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

private val log = KotlinLogging.logger {}

/**
 * Moves duplicate copies to the Trash, keeping exactly one copy of each group, then rescans the
 * folder so every count and duplicate group is rechecked against the disk.
 *
 * The files to move come only from [DuplicateGroup.toRemove], so the kept copy is never touched.
 * Before a copy is moved, both it and the kept copy are hashed again: a copy that changed since
 * the scan is skipped, and if the kept copy changed or is gone, its whole group is left alone.
 */
class DuplicateTrash(
    private val folders: FolderRepository,
    private val files: FileRepository,
    private val hasher: FileHasher,
    private val trash: FileTrash,
    private val scanner: ScanRunner,
    private val workLock: WorkLock,
    private val ioDispatcher: CoroutineDispatcher,
) : DuplicateRemover {

    override val isAvailable: Boolean get() = trash.isAvailable

    /** [keep]: the copy to keep by group hash, as the user chose; other groups keep their oldest copy. */
    override suspend fun moveToTrash(folderId: Long, keep: Map<FileHash, Long>): TrashResult {
        if (!trash.isAvailable) return TrashResult.Unavailable
        if (!workLock.tryAcquire()) {
            log.info { "Move to Trash for folder #$folderId not started: a scan is running" }
            return TrashResult.Busy
        }
        val result = try {
            withContext(ioDispatcher) { moveAll(folderId, keep) }
        } finally {
            workLock.release()
        }
        if (result is TrashResult.Done) scanner.start(folderId)
        return result
    }

    private suspend fun moveAll(folderId: Long, keep: Map<FileHash, Long>): TrashResult {
        val folder = folders.folder(folderId) ?: return TrashResult.Done(emptyList(), emptyList())
        // Groups as the database has them now, not as the screen last showed them.
        val groups = files.duplicateGroups(folderId)
        log.info { "Moving duplicates to the Trash in ${folder.path}: ${groups.size} group(s)" }
        val moved = ArrayList<ScannedFile>()
        val skipped = ArrayList<SkippedFile>()
        for (group in groups) {
            val keepId = keep[group.fileHash]?.takeIf(group::contains) ?: group.oldest.id
            val kept = group.files.first { it.id == keepId }
            val toRemove = group.toRemove(keepId)
            val keptProblem = contentProblem(folder.path, kept, group.fileHash)
            if (keptProblem != null) {
                log.warn { "Group ${group.fileHash}: kept copy ${kept.relPath} $keptProblem, leaving its ${toRemove.size} copies alone" }
                toRemove.forEach { skipped += SkippedFile(it, "The copy you kept ${keptProblem.lowercase()}") }
                continue
            }
            for (file in toRemove) {
                val problem = contentProblem(folder.path, file, group.fileHash)
                if (problem != null) {
                    log.warn { "Not moving ${file.relPath}: $problem" }
                    skipped += SkippedFile(file, problem)
                    continue
                }
                try {
                    trash.moveToTrash(folder.path, file.relPath)
                    log.info { "Moved to Trash: ${file.relPath} (${file.size} bytes, kept ${kept.relPath})" }
                    moved += file
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.warn(e) { "Could not move ${file.relPath} to the Trash" }
                    skipped += SkippedFile(file, e.message ?: "Could not move it to the Trash")
                }
            }
        }
        log.info { "Moved ${moved.size} file(s), ${moved.sumOf { it.size }} bytes, to the Trash; skipped ${skipped.size}" }
        return TrashResult.Done(moved, skipped)
    }

    /** Null when [file] still has the group's content, otherwise why it doesn't. */
    private suspend fun contentProblem(root: String, file: ScannedFile, fileHash: FileHash): String? =
        hasher.contentProblem(root, file.relPath, fileHash)
}

/** Moves the extra copies of duplicate files to the Trash, as the Duplicates tab sees it. */
interface DuplicateRemover {
    /** False where the platform has no Trash the app can use. */
    val isAvailable: Boolean

    /** [keep]: the copy to keep by group hash, as the user chose; other groups keep their oldest copy. */
    suspend fun moveToTrash(folderId: Long, keep: Map<FileHash, Long>): TrashResult
}

sealed interface TrashResult {
    /** The platform has no Trash; nothing was touched. */
    data object Unavailable : TrashResult

    /** A scan is running; nothing was touched. */
    data object Busy : TrashResult

    data class Done(val moved: List<ScannedFile>, val skipped: List<SkippedFile>) : TrashResult {
        val movedBytes: Long get() = moved.sumOf { it.size }
    }
}

data class SkippedFile(val file: ScannedFile, val reason: String)
