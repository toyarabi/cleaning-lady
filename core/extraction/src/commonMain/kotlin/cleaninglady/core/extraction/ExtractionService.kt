package cleaninglady.core.extraction

import cleaninglady.core.model.ExtractedText
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionProgress
import cleaninglady.core.model.ExtractionRunner
import cleaninglady.core.model.ExtractionRepository
import cleaninglady.core.model.ExtractionSettings
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.JobState
import cleaninglady.core.model.LeftOutRepository
import cleaninglady.core.model.SerialJobQueue
import cleaninglady.core.model.extensionOf
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.ollama.OllamaAccessDeniedException
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val log = KotlinLogging.logger {}

/**
 * Reads the text of a folder's files in the background, with every [extractors] mechanism, and
 * stores it by content hash. Separate from scanning: it only reads the file list the scan stored.
 * Nothing runs until it is [request]ed.
 *
 * Contents are read one at a time, step by step in the order of [extractors] (the app lists the
 * PDF text layer, then OCR of PDF pages, then images: the fast step for every file first, slow
 * OCR after), and within a step in the order they were requested. An OCR step
 * ([TextExtractor.followUpOf]) reads only contents whose earlier result marked pages for it: a
 * result that marks pages queues that step for its content. Asking again for a content that is
 * queued or being read does nothing. Runs on [scope], which the app owns.
 *
 * Contents in [leftOut] are never read. Only the extractors [settings] has on run, and only for what is requested (or marked for OCR)
 * after a change: queued contents and stored text stay.
 */
class ExtractionService(
    private val folders: FolderRepository,
    private val extractions: ExtractionRepository,
    private val extractors: List<TextExtractor>,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
    /** Which extractors are on; a change applies to the next request. */
    override val settings: StateFlow<ExtractionSettings>,
    /** Contents left out of every step: never queued, whoever asks. */
    private val leftOut: LeftOutRepository,
) : SerialJobQueue<ExtractionService.Item, ExtractionProgress>(scope, ioDispatcher, log, "Text extraction", "extracted"), ExtractionRunner {

    /** The extractors that are on now. */
    private fun active(): List<TextExtractor> = settings.value.let { s -> extractors.filter { s.isOn(it.method) } }

    /** The file types some extractor reads when on, some only with certain extensions ([couldRead]). */
    override val fileTypes: Set<FileType> = extractors.flatMapTo(LinkedHashSet()) { it.fileTypes }

    /** Whether some extractor that is on reads a file of [type] with [extension] (lowercase, "" for none). */
    override fun supports(type: FileType, extension: String): Boolean = active().any { it.reads(type, extension) }

    /** Whether some extractor reads such a file when it is on, e.g. an Office file while Office documents are off. */
    override fun couldRead(type: FileType, extension: String): Boolean = extractors.any { it.reads(type, extension) }

    /**
     * The methods on (or, [evenIfOff], all methods) that read such a file, in the order the
     * extractors were given; OCR steps aren't listed ([followUpFor]).
     */
    override fun methodsFor(type: FileType, extension: String, evenIfOff: Boolean): List<ExtractionMethod> =
        (if (evenIfOff) extractors else active()).filter { it.reads(type, extension) && it.followUpOf == null }.map { it.method }

    /** The OCR step that is on (or, [evenIfOff], any) and reads the pages [method] marks, null when there is none. */
    override fun followUpFor(method: ExtractionMethod, evenIfOff: Boolean): ExtractionMethod? =
        (if (evenIfOff) extractors else active()).firstOrNull { it.followUpOf == method }?.method

    /**
     * Queues the contents of [folderId]'s files of a supported type: only [sha256s] when given,
     * otherwise all of them. Contents that already have text are skipped unless [again]. OCR steps
     * are queued for contents whose stored result marked pages and that have no OCR text yet; with
     * [again] they follow from the fresh results instead.
     */
    override suspend fun request(folderId: Long, fileHashes: Set<FileHash>?, again: Boolean) {
        val items = withContext(ioDispatcher) {
            val folder = folders.folder(folderId) ?: return@withContext null
            val skip = leftOut.fileHashes(folderId)
            active().flatMap { extractor ->
                val markedBy = extractor.followUpOf
                val targets = when {
                    markedBy != null && again -> emptyList()
                    markedBy != null -> extractions.pendingOcr(folderId, extractor.fileTypes, markedBy, extractor.method)
                    again -> extractions.targets(folderId, extractor.fileTypes)
                    else -> extractions.pending(folderId, extractor.fileTypes, extractor.method)
                }
                targets
                    .filter { fileHashes == null || it.fileHash in fileHashes }
                    .filter { it.fileHash !in skip }
                    // One file per content is listed: a copy with another extension isn't looked at.
                    .filter { extractor.extensions.let { e -> e == null || extensionOf(it.relPath.substringAfterLast('/')) in e } }
                    .map { Item(folderId, folder.path, extractor, it, again) }
            }
        } ?: return log.info { "Text extraction of folder #$folderId skipped: folder not found" }
        val added = lock.withLock { enqueue(folderId, items) }
        val which = if (fileHashes == null) "all" else "${fileHashes.size} selected"
        log.info { "Text extraction requested for folder #$folderId ($which${if (again) ", again" else ""}): $added content(s) queued" }
        if (added > 0) wakeUp()
    }

    /** Adds the [items] not queued or being read yet, each after the queued ones of its step. Under [lock]. */
    private fun enqueue(folderId: Long, items: List<Item>): Int {
        val waiting = queue.mapTo(HashSet()) { it.key } + listOfNotNull(current?.key)
        val add = items.filter { it.key !in waiting }.distinctBy { it.key }
        if (add.isEmpty()) return 0
        for (item in add) {
            val before = queue.indexOfFirst { it.step > item.step }
            if (before < 0) queue.addLast(item) else queue.add(before, item)
        }
        val current = progress
        progress = current?.copy(total = current.total + add.size, queued = queue.map { it.target.fileHash })
            ?: ExtractionProgress(folderId, total = add.size, queued = queue.map { it.target.fileHash })
        publish(JobState.Running(progress!!))
        return add.size
    }

    override fun ExtractionProgress.working(item: Item) = copy(
        folderId = item.folderId, currentFileHash = item.target.fileHash, currentMethod = item.extractor.method, currentFile = item.target.relPath,
        queued = queue.map { it.target.fileHash },
    )

    override fun ExtractionProgress.idle() = copy(currentFileHash = null, currentMethod = null, currentFile = null, queued = emptyList())

    /** Reads [item]'s content with its extractor and stores the result. */
    override suspend fun process(item: Item) {
        val extractor = item.extractor
        val target = item.target
        var problem: String? = null
        var followUps = emptyList<Item>()
        var denied = false
        val saved = try {
            val result = extractor.extract(item.root, target)
            extractions.save(result.toStored(target.fileHash, extractor))
            if (result is TextExtraction.Text && result.ocrPages.isNotEmpty()) followUps = followUps(item)
            when (result) {
                is TextExtraction.Text -> log.debug {
                    "${extractor.method}: ${target.relPath}: ${result.text.length} chars, ${result.pageCount} pages" +
                        if (result.truncated) ", truncated" else ""
                }
                is TextExtraction.Unreadable -> log.info { "${extractor.method}: ${target.relPath}: ${result.reason}" }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: OllamaAccessDeniedException) {
            // The server refuses the API key: every OCR request after this one would fail the same way.
            problem = e.message
            denied = true
            log.warn { "${extractor.method}: ${target.relPath}: $problem" }
            false
        } catch (e: Exception) {
            problem = e.message ?: e::class.simpleName
            log.warn { "${extractor.method}: skipped ${target.relPath}: $problem" }
            false
        }
        lock.withLock {
            // Stopped meanwhile: the run is over and already reported.
            val current = itemDone() ?: return
            progress = current.copy(
                done = current.done + if (saved) 1 else 0,
                skipped = current.skipped + if (saved) 0 else 1,
                currentFileHash = null,
                currentMethod = null,
                currentFile = null,
                problem = problem ?: current.problem,
            )
            if (denied) {
                val stopped = endRun { JobState.Cancelled(it.copy(queued = emptyList())) }!!
                log.info { "Text extraction stopped after ${stopped.done} of ${stopped.total}: the server refused access" }
                return
            }
            publish(JobState.Running(progress!!))
            if (followUps.isNotEmpty()) {
                val added = enqueue(item.folderId, followUps)
                log.info { "${extractor.method}: ${target.relPath}: pages need OCR, $added OCR step(s) queued" }
            }
        }
    }

    /** The OCR steps for [item]'s marked pages, unless their text is already stored (and this isn't a re-run). */
    private fun followUps(item: Item): List<Item> =
        active().filter { it.followUpOf == item.extractor.method }
            .filter { item.again || extractions.find(item.target.fileHash, it.method) == null }
            .map { Item(item.folderId, item.root, it, item.target, item.again) }


    private fun TextExtraction.toStored(fileHash: FileHash, extractor: TextExtractor) = when (this) {
        is TextExtraction.Text -> ExtractedText(fileHash, extractor.method, text, pageCount, truncated, error = null, extractedAt = clock(), ocrPages = ocrPages)
        is TextExtraction.Unreadable -> ExtractedText(fileHash, extractor.method, "", pageCount, false, error = reason, extractedAt = clock())
    }

    /** One content to read with one extractor. */
    inner class Item internal constructor(
        val folderId: Long,
        val root: String,
        val extractor: TextExtractor,
        val target: ExtractionTarget,
        /** A re-run: its OCR steps run again too. */
        val again: Boolean,
    ) {
        val key: Pair<FileHash, ExtractionMethod> get() = target.fileHash to extractor.method

        /** Its extractor's place in [extractors]: the queue runs step by step. */
        val step: Int get() = extractors.indexOf(extractor)
    }
}
