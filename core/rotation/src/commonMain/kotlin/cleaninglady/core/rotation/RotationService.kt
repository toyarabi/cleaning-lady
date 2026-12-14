package cleaninglady.core.rotation

import cleaninglady.core.model.ScanRunner
import cleaninglady.core.filesystem.contentProblem
import cleaninglady.core.filesystem.FileHasher
import cleaninglady.core.model.BackgroundJob
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.JobState
import cleaninglady.core.model.PageRotation
import cleaninglady.core.model.RotationRepository
import cleaninglady.core.model.RotationTarget
import cleaninglady.core.model.ScannedFile
import cleaninglady.core.scanning.SkippedFile
import cleaninglady.core.scanning.WorkLock
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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

/** Looks at a file's pages and says which ones aren't upright. */
interface OrientationCheck {
    /** Whether the detector can run here (Tesseract installed, with its orientation data). */
    suspend fun available(): Boolean

    /**
     * The pages of [target] that look turned, or that the detector couldn't be sure about; none
     * when every page is upright or has too little text to tell. Only scanned pages of a PDF are looked at.
     * @throws Exception when the file can't be read.
     */
    suspend fun check(root: String, target: RotationTarget): List<PageRotation>
}

/** Turns files on disk. */
interface FileRotator {
    /**
     * Turns the pages in [turns] (page → clockwise degrees; [PageRotation.IMAGE] for an image) of
     * the file at [relPath]. A PDF's pages get turned in place, without changing their content. An
     * image is saved upright and the original goes to the Trash. Returns true when an original went
     * to the Trash. Blocking.
     * @throws Exception when it couldn't be done; the file is then as it was.
     */
    fun rotate(root: String, relPath: String, type: FileType, turns: Map<Int, Int>): Boolean
}

/** Small pictures of pages, to show what rotating one does. */
interface PageThumbnails {
    /**
     * [page] of the file at [relPath] ([PageRotation.IMAGE] for an image) as it is shown now,
     * scaled to fit [maxSide] pixels, as PNG. Blocking.
     * @throws Exception when the file can't be read.
     */
    fun render(root: String, relPath: String, type: FileType, page: Int, maxSide: Int): ByteArray
}

/** Checking a folder's files for turned pages. */
/** Checks page rotation after scans and turns pages, as the Rotation tab sees it. */
interface RotationRunner : BackgroundJob<RotationProgress> {
    /** Whether the detector is installed; null until first looked for. */
    val detector: StateFlow<Boolean?>

    /** Rotates the files in [requests] of [folderId], then rescans the folder. */
    suspend fun rotate(folderId: Long, requests: List<RotationRequest>): RotationResult

    /** Marks the pages [keys] as right: they leave the list, nothing changes on disk. */
    suspend fun dismiss(keys: Collection<String>)
}

data class RotationProgress(
    val folderId: Long,
    /** Contents to check in this run. */
    val total: Int,
    val done: Int = 0,
    /** Relative path being checked, null between files. */
    val currentFile: String? = null,
)

/** One file to rotate: [turns] as in [FileRotator.rotate]. */
data class RotationRequest(val fileId: Long, val turns: Map<Int, Int>)

sealed interface RotationResult {
    /** A scan or another change to the folder is running; nothing was touched. */
    data object Busy : RotationResult

    /** [trashed]: originals of images now in the Trash. */
    data class Done(val rotated: List<ScannedFile>, val trashed: Int, val skipped: List<SkippedFile>) : RotationResult
}

/**
 * The page rotation check and rotating files.
 *
 * After every completed scan of a folder whose options have "Check page rotation" on, the images
 * and PDFs whose content wasn't checked before are looked at ([OrientationCheck]), one at a time
 * on [scope]; the flagged pages are stored by content hash, so a rescan only checks what's new.
 * Without the detector nothing is checked ([detector] false); files can still be rotated by hand.
 *
 * [rotate] changes files on disk under the shared [WorkLock] (no scan or Trash move at the same
 * time), after hashing each file again: a file that changed since the scan is left alone. A
 * rotated file's new content is marked checked: the user chose its turn, and the detector would
 * only second-guess it (a tilted or mixed page fools it). Then the folder is rescanned.
 */
class RotationService(
    private val folders: FolderRepository,
    private val files: FileRepository,
    private val rotations: RotationRepository,
    private val check: OrientationCheck,
    private val rotator: FileRotator,
    private val hasher: FileHasher,
    private val scanner: ScanRunner,
    private val workLock: WorkLock,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
) : RotationRunner {

    private val _state = MutableStateFlow<JobState<RotationProgress>>(JobState.Idle)
    override val state: StateFlow<JobState<RotationProgress>> = _state.asStateFlow()

    private val _detector = MutableStateFlow<Boolean?>(null)

    /** Whether the detector is installed; null until first looked for. */
    override val detector: StateFlow<Boolean?> = _detector.asStateFlow()

    private val jobLock = Mutex()

    @Volatile
    private var job: Job? = null

    /** Starts checking after every completed scan. Call once at app launch. */
    fun start() {
        scope.launch {
            refreshDetector()
            scanner.state.collect { s -> if (s is JobState.Completed) checkFolder(s.result.folderId) }
        }
    }

    /** Looks for the detector again (after the user installed it). */
    suspend fun refreshDetector(): Boolean {
        val found = runCatching { check.available() }.onFailure { log.warn(it) { "Looking for the rotation detector failed" } }.getOrDefault(false)
        if (_detector.value != found) log.info { "Rotation detector ${if (found) "found" else "not found"}" }
        _detector.value = found
        return found
    }

    /** Checks [folderId]'s unchecked files, if its options ask for it and the detector is there. */
    suspend fun checkFolder(folderId: Long) = jobLock.withLock {
        if (job?.isActive == true) return@withLock
        val folder = withContext(ioDispatcher) { folders.folder(folderId) } ?: return@withLock
        if (!folder.options.checkRotation) {
            log.info { "Rotation check of ${folder.path} skipped: turned off in its scan options" }
            return@withLock
        }
        if (_detector.value != true && !refreshDetector()) return@withLock
        job = scope.launch(ioDispatcher) { run(folder.id, folder.path) }
    }

    override fun cancel() {
        job?.takeIf { it.isActive }?.cancel()
    }

    /** Stops a running check and waits for it, before the database closes. */
    suspend fun shutdown() {
        job?.takeIf { it.isActive }?.cancelAndJoin()
    }

    private suspend fun run(folderId: Long, root: String) {
        val targets = rotations.unchecked(folderId)
        if (targets.isEmpty()) {
            rotations.removeOrphans()
            return
        }
        log.info { "Rotation check of $root: ${targets.size} file(s)" }
        val startedAt = clock()
        var progress = RotationProgress(folderId, targets.size)
        _state.value = JobState.Running(progress)
        var flaggedPages = 0
        try {
            for (target in targets) {
                currentCoroutineContext().ensureActive()
                progress = progress.copy(currentFile = target.relPath)
                _state.value = JobState.Running(progress)
                val flagged = try {
                    check.check(root, target)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Marked as checked anyway: a file the detector can't read would fail again every scan.
                    log.warn(e) { "Rotation check of ${target.relPath} failed" }
                    emptyList()
                }
                flagged.forEach {
                    log.info {
                        "Rotation: ${target.relPath}${if (it.page == PageRotation.IMAGE) "" else " page ${it.page}"} " +
                            (it.suggested?.let { d -> "turn $d°" } ?: "not sure (guess ${it.guess}°)") + ", confidence ${it.confidence}"
                    }
                }
                flaggedPages += flagged.size
                rotations.saveCheck(target.fileHash, flagged, clock())
                progress = progress.copy(done = progress.done + 1, currentFile = null)
            }
            rotations.removeOrphans()
            log.info { "Rotation check of $root done in ${clock() - startedAt} ms: $flaggedPages page(s) flagged in ${targets.size} file(s)" }
            _state.value = JobState.Completed(progress)
        } catch (e: CancellationException) {
            log.info { "Rotation check of $root stopped after ${progress.done} of ${targets.size}" }
            _state.value = JobState.Cancelled(progress)
            throw e
        }
    }

    /**
     * Rotates the files in [requests] of [folderId], then rescans the folder. A running check stops
     * first; the rescan checks what's left and the rotated files.
     */
    override suspend fun rotate(folderId: Long, requests: List<RotationRequest>): RotationResult {
        job?.takeIf { it.isActive }?.cancelAndJoin()
        if (!workLock.tryAcquire()) {
            log.info { "Rotating files in folder #$folderId not started: a scan or Trash move is running" }
            return RotationResult.Busy
        }
        val result = try {
            withContext(ioDispatcher) { rotateAll(folderId, requests) }
        } finally {
            workLock.release()
        }
        if (result.rotated.isNotEmpty()) scanner.start(folderId)
        return result
    }

    private suspend fun rotateAll(folderId: Long, requests: List<RotationRequest>): RotationResult.Done {
        val folder = folders.folder(folderId) ?: return RotationResult.Done(emptyList(), 0, emptyList())
        val byId = files.files(folderId).associateBy { it.id }
        val rotated = ArrayList<ScannedFile>()
        val skipped = ArrayList<SkippedFile>()
        var trashed = 0
        for (request in requests) {
            currentCoroutineContext().ensureActive()
            val file = byId[request.fileId] ?: continue
            val turns = request.turns.mapValues { (_, d) -> ((d % 360) + 360) % 360 }.filterValues { it != 0 }
            val type = file.detectedType
            val fileHash = file.fileHash
            if (turns.isEmpty() || type == null || fileHash == null) continue
            val problem = hasher.contentProblem(folder.path, file.relPath, fileHash)
            if (problem != null) {
                log.warn { "Not rotating ${file.relPath}: $problem" }
                skipped += SkippedFile(file, problem)
                continue
            }
            try {
                if (rotator.rotate(folder.path, file.relPath, type, turns)) trashed++
                settle(folder.path, file.relPath)
                log.info { "Rotated ${file.relPath}: ${turns.entries.joinToString { (p, d) -> if (p == PageRotation.IMAGE) "$d°" else "page $p $d°" }}" }
                rotated += file
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn(e) { "Could not rotate ${file.relPath}" }
                skipped += SkippedFile(file, e.message ?: "Could not rotate it")
            }
        }
        log.info { "Rotated ${rotated.size} file(s), $trashed original(s) to the Trash; skipped ${skipped.size}" }
        return RotationResult.Done(rotated, trashed, skipped)
    }

    /** Marks the content now at [relPath] as checked, with nothing flagged. */
    private suspend fun settle(root: String, relPath: String) {
        try {
            rotations.saveCheck(hasher.fingerprint(root, relPath).fileHash, emptyList(), clock())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not fatal: the rescan just checks it again.
            log.warn(e) { "Could not mark rotated $relPath as checked" }
        }
    }

    /** "Keep original" / "Dismiss all": these pages stay as they are and aren't listed again. */
    override suspend fun dismiss(keys: Collection<String>) = withContext(ioDispatcher) { rotations.dismiss(keys) }
}
