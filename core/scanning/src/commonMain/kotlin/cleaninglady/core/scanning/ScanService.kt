package cleaninglady.core.scanning

import cleaninglady.core.filesystem.FileProblem
import cleaninglady.core.filesystem.fileProblem
import cleaninglady.core.filesystem.FileHasher
import cleaninglady.core.filesystem.FolderWalker
import cleaninglady.core.filesystem.MagicBytesDetector
import cleaninglady.core.filesystem.WalkEntry
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FileWrite
import cleaninglady.core.model.Folder
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.JobState
import cleaninglady.core.model.ScanCounts
import cleaninglady.core.model.ScanProgress
import cleaninglady.core.model.ScanRunner
import cleaninglady.core.model.ScanRepository
import cleaninglady.core.model.ScanStatus
import cleaninglady.core.model.extensionOf
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

private val log = KotlinLogging.logger {}

/**
 * Scans folders in the background: walks the folder, hashes new and changed files, detects their
 * real type and stores the results. One scan at a time, app-wide.
 *
 * Runs on [scope], which the app owns — not a screen's scope — so a scan keeps going while the
 * user switches screens. Screens observe [state] and call [start] / [cancel].
 *
 * Rescans are incremental: a file whose size and modified time match the stored row keeps its
 * hash and type. That also makes an interrupted scan cheap to redo.
 */
class ScanService(
    private val folders: FolderRepository,
    private val scans: ScanRepository,
    private val files: FileRepository,
    private val walker: FolderWalker,
    private val hasher: FileHasher,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
    /** Shared with [DuplicateTrash]: no scan while files are being moved to the Trash. */
    private val workLock: WorkLock,
    private val batchSize: Int = 500,
) : ScanRunner {

    private val _state = MutableStateFlow<JobState<ScanProgress>>(JobState.Idle)
    override val state: StateFlow<JobState<ScanProgress>> = _state.asStateFlow()

    private val startLock = Mutex()

    @Volatile
    private var job: Job? = null

    @Volatile
    private var shuttingDown = false

    /** Call once at app launch, before any scan: scans left RUNNING by a crash or quit become INTERRUPTED. */
    suspend fun recoverInterrupted(): Long = withContext(ioDispatcher) { scans.markRunningAsInterrupted(clock()) }
        .also { if (it > 0) log.warn { "Marked $it scan(s) left running by the previous run as interrupted" } }

    /** Starts scanning [folderId]. Returns false if a scan is already running or the folder doesn't exist. */
    override suspend fun start(folderId: Long): Boolean = startLock.withLock {
        if (job?.isActive == true || shuttingDown) {
            log.info { "Scan of folder #$folderId not started: ${if (shuttingDown) "app is shutting down" else "another scan is running"}" }
            return false
        }
        if (!workLock.tryAcquire()) {
            log.info { "Scan of folder #$folderId not started: files are being moved to the Trash" }
            return false
        }
        val (folder, scanId) = try {
            withContext(ioDispatcher) {
                val folder = folders.folder(folderId) ?: return@withContext null
                folder to scans.start(folder.id, clock())
            }
        } catch (e: Throwable) {
            workLock.release()
            throw e
        } ?: run {
            workLock.release()
            log.warn { "Scan of folder #$folderId not started: folder not found" }
            return false
        }
        log.info {
            "Scan #$scanId started: ${folder.path} (subfolders=${folder.options.includeSubfolders}, hidden=${folder.options.includeHidden})"
        }
        _state.value = JobState.Running(ScanProgress(folder.id, scanId, folder.path))
        // Released before the final state is published, so whoever sees the scan finished can take the lock.
        // The completion handler covers a job cancelled before it ran.
        var lockHeld = true
        fun releaseLock() {
            if (lockHeld) {
                lockHeld = false
                workLock.release()
            }
        }
        job = scope.launch(ioDispatcher) { run(folder, scanId, ::releaseLock) }.apply { invokeOnCompletion { releaseLock() } }
        true
    }

    override fun cancel() {
        val running = job?.takeIf { it.isActive } ?: return
        log.info { "Scan cancel requested" }
        running.cancel()
    }

    /** For app exit: stops a running scan, recording it as INTERRUPTED rather than CANCELLED, and waits for it to save. */
    suspend fun shutdown() {
        shuttingDown = true
        job?.takeIf { it.isActive }?.let {
            log.info { "Stopping the running scan for shutdown" }
            it.cancelAndJoin()
        }
    }

    /** [releaseLock] runs right before the final state is published. */
    private suspend fun run(folder: Folder, scanId: Long, releaseLock: () -> Unit) {
        var counts = ScanCounts()
        val startedAt = clock()
        val pending = ArrayList<FileWrite>(batchSize)

        fun progress(currentFile: String? = null) = ScanProgress(folder.id, scanId, folder.path, counts, currentFile)

        fun flush() {
            if (pending.isNotEmpty()) {
                log.debug { "Scan #$scanId: saving ${pending.size} files" }
                files.saveBatch(folder.id, scanId, pending.toList())
                pending.clear()
            }
            scans.updateCounts(scanId, counts)
        }

        try {
            for (entry in walker.walk(folder.path, folder.options)) {
                currentCoroutineContext().ensureActive()
                when (entry) {
                    is WalkEntry.Failed -> {
                        log.warn { "Scan #$scanId: can't list ${entry.relPath}: ${entry.reason}" }
                        counts = counts.copy(errors = counts.errors + 1)
                    }
                    is WalkEntry.File -> {
                        counts = counts.copy(filesFound = counts.filesFound + 1, bytesFound = counts.bytesFound + entry.size)
                        _state.value = JobState.Running(progress(entry.relPath))

                        val existing = files.find(folder.id, entry.relPath)
                        val unchanged = existing != null && existing.error == null && existing.fileHash != null &&
                            existing.size == entry.size && existing.modifiedAt == entry.modifiedAt &&
                            !scannedBeforeEbooks(existing.detectedType, entry.relPath)
                        if (unchanged) {
                            log.debug { "Scan #$scanId: unchanged ${entry.relPath}" }
                            pending += FileWrite.Unchanged(existing.id)
                            counts = counts.copy(filesUnchanged = counts.filesUnchanged + 1)
                        } else {
                            val write = inspect(folder.path, entry)
                            if (write.error != null) {
                                log.warn { "Scan #$scanId: can't read ${entry.relPath}: ${write.error}" }
                            } else {
                                log.debug {
                                    "Scan #$scanId: ${if (existing == null) "new" else "changed"} ${entry.relPath} " +
                                        "(${write.detectedType}${if (write.extensionMismatch) ", extension mismatch" else ""})"
                                }
                            }
                            pending += write
                            counts = counts.copy(
                                filesNew = counts.filesNew + if (existing == null) 1 else 0,
                                filesChanged = counts.filesChanged + if (existing != null) 1 else 0,
                                filesHashed = counts.filesHashed + if (write.error == null) 1 else 0,
                                errors = counts.errors + if (write.error != null) 1 else 0,
                            )
                        }
                    }
                }
                if (pending.size >= batchSize) flush()
            }
            flush()
            // Only a scan that saw the whole folder may conclude that files are gone.
            counts = counts.copy(filesRemoved = files.removeMissing(folder.id, scanId))
            scans.updateCounts(scanId, counts)
            scans.finish(scanId, ScanStatus.COMPLETED, clock())
            log.info { "Scan #$scanId completed in ${clock() - startedAt} ms: $counts" }
            releaseLock()
            _state.value = JobState.Completed(progress())
        } catch (e: CancellationException) {
            val status = if (shuttingDown) ScanStatus.INTERRUPTED else ScanStatus.CANCELLED
            withContext(NonCancellable) {
                runCatching { flush() }.onFailure { log.error(it) { "Scan #$scanId: saving the last batch failed" } }
                scans.finish(scanId, status, clock())
            }
            log.info { "Scan #$scanId ${status.name.lowercase()} after ${clock() - startedAt} ms: $counts" }
            releaseLock()
            _state.value = JobState.Cancelled(progress())
            throw e
        } catch (e: Exception) {
            val message = e.message ?: e::class.simpleName ?: "Unknown error"
            log.error(e) { "Scan #$scanId failed after ${clock() - startedAt} ms: $counts" }
            withContext(NonCancellable) {
                runCatching { flush() }.onFailure { log.error(it) { "Scan #$scanId: saving the last batch failed" } }
                runCatching { scans.finish(scanId, ScanStatus.FAILED, clock(), message) }
                    .onFailure { log.error(it) { "Scan #$scanId: recording the failure failed" } }
            }
            releaseLock()
            _state.value = JobState.Failed(progress(), message)
        }
    }

    /**
     * An ebook scanned before EPUB and MOBI had their own types was stored as a ZIP or an unknown file:
     * read again so it gets its type. Only files named as ebooks, so an ordinary ZIP isn't re-read every scan.
     */
    private fun scannedBeforeEbooks(type: FileType?, relPath: String): Boolean =
        (type == FileType.ZIP || type == FileType.UNKNOWN) &&
            extensionOf(relPath.substringAfterLast('/')).let { it in FileType.EPUB.extensions || it in FileType.MOBI.extensions }

    /** Reads a new or changed file: hash + real type. A read failure is recorded on the file, not thrown. */
    private suspend fun inspect(root: String, entry: WalkEntry.File): FileWrite.Upsert = try {
        val fingerprint = hasher.fingerprint(root, entry.relPath)
        val type = MagicBytesDetector.detect(fingerprint.head, entry.size)
        FileWrite.Upsert(
            relPath = entry.relPath,
            size = entry.size,
            modifiedAt = entry.modifiedAt,
            fileHash = fingerprint.fileHash,
            detectedType = type,
            extensionMismatch = FileType.isMismatch(extensionOf(entry.relPath.substringAfterLast('/')), type),
            error = null,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.debug(e) { "Reading ${entry.relPath} failed" }
        FileWrite.Upsert(entry.relPath, entry.size, entry.modifiedAt, null, null, false, readError(e))
    }

    private fun readError(e: Exception): String = when (e.fileProblem()) {
        FileProblem.PERMISSION_DENIED -> "Permission denied"
        FileProblem.MISSING -> "Disappeared during scan"
        FileProblem.OTHER -> e.message ?: "Could not read file"
    }
}
