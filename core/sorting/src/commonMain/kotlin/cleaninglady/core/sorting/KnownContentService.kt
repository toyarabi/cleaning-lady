package cleaninglady.core.sorting

import cleaninglady.core.filesystem.FileHasher
import cleaninglady.core.filesystem.FileTransfer
import cleaninglady.core.filesystem.FolderWalker
import cleaninglady.core.model.ArchiveCheck
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FilingOutcome
import cleaninglady.core.model.FilingRecord
import cleaninglady.core.model.FilingRepository
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.KnownContent
import cleaninglady.core.model.KnownContentFinder
import cleaninglady.core.model.SettingsStore
import cleaninglady.core.model.value.FileHash
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

private val log = KotlinLogging.logger {}

/**
 * Which contents of a scanned folder the user already has: copies in other scanned folders and the
 * filing history from the database, and the destination (the archive) read from disk and compared
 * by content, as the Cleaning screen's dry run does. Empty files never count as the same content.
 */
class KnownContentService(
    private val folders: FolderRepository,
    private val files: FileRepository,
    private val filings: FilingRepository,
    private val settings: SettingsStore,
    private val walker: FolderWalker,
    private val hasher: FileHasher,
    private val transfer: FileTransfer,
    private val ioDispatcher: CoroutineDispatcher,
    /** An absolute, normalized path for a destination as typed ("~" resolved). */
    private val resolvePath: (String) -> String,
) : KnownContentFinder {

    override fun fromRecords(folderId: Long): Map<FileHash, KnownContent> {
        val folder = folders.folder(folderId) ?: return emptyMap()
        // A scanned folder inside another one lists the same files twice: those aren't other copies.
        val own = files.files(folderId).mapTo(HashSet()) { absolute(folder.path, it.relPath) }
        val others = files.copiesInOtherFolders(folderId)
            .map { it.fileHash to absolute(it.folderPath, it.relPath) }
            .filter { (_, path) -> path !in own }
            .groupBy({ it.first }, { it.second })
        val filed = filings.forFolderContents(folderId).groupBy { it.fileHash }
            .mapNotNull { (hash, newestFirst) -> filedNow(newestFirst)?.let { hash to it } }
            .toMap()
        return (others.keys + filed.keys).associateWith { KnownContent(it, filed = filed[it], inOtherFolders = others[it].orEmpty()) }
    }

    override suspend fun inArchive(folderId: Long): ArchiveCheck = withContext(ioDispatcher) {
        val folder = folders.folder(folderId) ?: return@withContext ArchiveCheck.NoDestination
        val destination = settings.classification.value.destination.trim().takeIf { it.isNotEmpty() }?.let(resolvePath)
            ?: return@withContext ArchiveCheck.NoDestination
        // The scanned folder is the archive itself: nothing in it is "already archived elsewhere".
        if (destination == folder.path) return@withContext ArchiveCheck.Done(destination, emptyMap())
        try {
            val index = ArchiveIndex.read(destination, folder.path, walker, transfer) {}
            // A destination inside the scanned folder: its own files are the archive, not files to look up.
            val inside = relativeTo(folder.path, destination)
            val found = HashMap<FileHash, List<String>>()
            files.files(folderId)
                .filter { it.fileHash != null && it.error == null && it.size > 0 }
                .filter { inside == null || !(it.relPath + "/").startsWith("$inside/") }
                .distinctBy { it.fileHash }
                .forEach { file ->
                    val hash = file.fileHash!!
                    val paths = index.findAll(hash, file.size, hasher)
                    if (paths.isNotEmpty()) found[hash] = paths
                }
            log.info { "KNOWN: ${found.size} content(s) of ${folder.path} already in $destination" }
            ArchiveCheck.Done(destination, found)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn(e) { "KNOWN: can't read the destination $destination" }
            ArchiveCheck.Failed(destination, e.message ?: e::class.simpleName.orEmpty())
        }
    }

    private companion object {
        /** Outcomes that leave the content in an archive. */
        val FILED = setOf(FilingOutcome.MOVED, FilingOutcome.COPIED, FilingOutcome.REPLACED, FilingOutcome.TRASHED, FilingOutcome.ALREADY_THERE)

        /**
         * The newest record that changed where the content is, when it left the content filed: an Undo after
         * it means it isn't any more. Skipped and failed steps changed nothing.
         */
        fun filedNow(newestFirst: List<FilingRecord>): FilingRecord? =
            newestFirst.firstOrNull { it.outcome in FILED || it.outcome == FilingOutcome.UNDONE }?.takeIf { it.outcome in FILED }

        fun absolute(root: String, relPath: String) = root.trimEnd('/', '\\') + "/" + relPath
    }
}
