package cleaninglady.core.classification

import cleaninglady.core.model.ClassificationOrigin
import cleaninglady.core.model.ClassificationProgress
import cleaninglady.core.model.ClassificationRepository
import cleaninglady.core.model.ClassificationRunner
import cleaninglady.core.model.ClassificationTarget
import cleaninglady.core.model.DocumentClassification
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractedText
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionRepository
import cleaninglady.core.model.FileType
import cleaninglady.core.model.JobState
import cleaninglady.core.model.LeftOutRepository
import cleaninglady.core.model.SerialJobQueue
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.ollama.OllamaAccessDeniedException
import cleaninglady.core.ollama.OllamaConnectionLostException
import cleaninglady.core.ollama.OllamaTimeoutException
import cleaninglady.core.ollama.OllamaUnavailableException
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val log = KotlinLogging.logger {}

/**
 * Classifies a folder's documents in the background with [classifier] and stores the result by
 * content hash. Reads only the text extraction stored: a content without extracted text isn't
 * classified, except an image whose OCR found no text, which is a [DocumentType.PHOTO] without
 * asking the model (no confidence, so it needs review). A photo is dated by [photoDates]. An ebook,
 * told by its magic bytes ([FileType.EPUB], [FileType.MOBI]), is an [DocumentType.EBOOK] without text or the model.
 * Nothing runs until it is [request]ed. Runs on [scope], which the app owns.
 *
 * One document at a time, in the order requested. Asking again for a content that is queued or
 * being classified does nothing. Each run first checks the model can be asked; when it can't
 * (Ollama not running, model not installed), or Ollama stops answering mid-run, the run fails
 * with that message instead of skipping every document.
 */
class ClassificationService(
    private val extractions: ExtractionRepository,
    private val classifications: ClassificationRepository,
    private val classifier: Classifier,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
    /** A photo's dates, from the file [relPath] of the folder; never throws. Blocking: called on [ioDispatcher]. */
    private val photoDates: (folderId: Long, relPath: String) -> PhotoDates,
    /** Contents left out of every step: never queued, whoever asks. */
    private val leftOut: LeftOutRepository,
) : SerialJobQueue<ClassificationService.Item, ClassificationProgress>(scope, ioDispatcher, log, "Classification", "classified"), ClassificationRunner {

    /**
     * Queues the contents of [folderId]'s files that have extracted text: only [fileHashes] when
     * given, otherwise all of them. Contents already classified are skipped unless [again]; a
     * re-run replaces the model's answer and keeps the user's corrections, unless [startOver]: then the
     * user's type, date and review are dropped when, and only when, the new answer is saved.
     */
    override suspend fun request(folderId: Long, fileHashes: Set<FileHash>?, again: Boolean, startOver: Boolean) {
        val targets = withContext(ioDispatcher) {
            val skip = leftOut.fileHashes(folderId)
            (if (again) classifications.targets(folderId) else classifications.pending(folderId)).filter { it.fileHash !in skip }
        }.filter { fileHashes == null || it.fileHash in fileHashes }
        val added = lock.withLock { enqueue(folderId, targets.map { Item(folderId, it, startOver) }) }
        val which = if (fileHashes == null) "all" else "${fileHashes.size} selected"
        log.info { "Classification requested for folder #$folderId ($which${if (again) ", again" else ""}): $added document(s) queued" }
        if (added > 0) wakeUp()
    }

    /** Adds the [items] not queued or being classified yet. Under [lock]. */
    private fun enqueue(folderId: Long, items: List<Item>): Int {
        val waiting = queue.mapTo(HashSet()) { it.target.fileHash } + listOfNotNull(current?.target?.fileHash)
        // Asked to start over a content already waiting: its answer, when it comes, drops the user's review too.
        items.filter { it.startOver }.map { it.target.fileHash }.toSet().takeIf { it.isNotEmpty() }?.let { over ->
            (queue + listOfNotNull(current)).filter { it.target.fileHash in over }.forEach { it.startOver = true }
        }
        val add = items.filter { it.target.fileHash !in waiting }.distinctBy { it.target.fileHash }
        if (add.isEmpty()) return 0
        queue.addAll(add)
        val queued = queue.map { it.target.fileHash }
        val running = progress
        progress = running?.copy(total = running.total + add.size, queued = queued) ?: ClassificationProgress(folderId, total = add.size, queued = queued)
        publish(JobState.Running(progress!!))
        return add.size
    }

    override fun ClassificationProgress.working(item: Item) =
        copy(folderId = item.folderId, currentFileHash = item.target.fileHash, currentFile = item.target.relPath, queued = queue.map { it.target.fileHash })

    override fun ClassificationProgress.idle() = copy(currentFileHash = null, currentFile = null, queued = emptyList())

    /** Classifies [item] and stores the answer. */
    override suspend fun process(item: Item) {
        val target = item.target
        var problem: String? = null
        val saved = try {
            val ebook = target.fileType in EBOOK_FILE_TYPES
            val text = if (ebook) null else extractions.textToClassify(target.fileHash)
            if (ebook) {
                classifications.saveResult(ebook(item), startOver(item))
            } else if (text == null) {
                if (!isBlankImage(target.fileHash)) throw NoTextException()
                classifications.saveResult(photo(item), startOver(item))
            } else {
                if (lock.withLock { progress?.modelChecked } == false) {
                    try {
                        classifier.ensureAvailable()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        return fail(e.message ?: e::class.simpleName.orEmpty())
                    }
                    lock.withLock { progress = progress?.copy(modelChecked = true) }
                }
                val image = text.method == ExtractionMethod.GLM_OCR
                val result = classifier.classify(text.text, target.relPath, image)
                val stored = result.toStored(target.fileHash, text.method)
                classifications.saveResult(if (result.type == DocumentType.PHOTO) stored.datedAsPhoto(item) else stored, startOver(item))
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Every further document would fail the same way: Ollama is gone, or refuses the API key.
            if (e is OllamaUnavailableException || e is OllamaAccessDeniedException || e is OllamaConnectionLostException || e is OllamaTimeoutException) return fail(e.message ?: e::class.simpleName.orEmpty())
            problem = e.message ?: e::class.simpleName
            log.warn { "Classification skipped ${target.relPath}: $problem" }
            false
        }
        lock.withLock {
            // Stopped meanwhile: the run is over and already reported.
            val running = itemDone() ?: return
            progress = running.copy(
                done = running.done + if (saved) 1 else 0,
                skipped = running.skipped + if (saved) 0 else 1,
                currentFileHash = null,
                currentFile = null,
                problem = problem ?: running.problem,
            )
            publish(JobState.Running(progress!!))
        }
    }

    /** The model can't be asked: ends the run with [message] and drops the rest of the queue. */
    private suspend fun fail(message: String) {
        lock.withLock {
            val failed = endRun { JobState.Failed(it.idle(), message) } ?: return
            log.warn { "Classification failed after ${failed.done} of ${failed.total}: $message" }
        }
    }

    /** An image whose OCR ran and found no text: a photo. Only image files are read with [ExtractionMethod.GLM_OCR]. */
    private fun isBlankImage(fileHash: FileHash): Boolean =
        extractions.find(fileHash, ExtractionMethod.GLM_OCR)?.let { it.error == null && it.text.isBlank() } == true

    /** A photo found without the model: no confidence, so it waits for the user's review. */
    private fun photo(item: Item): DocumentClassification {
        val dates = photoDates(item.folderId, item.target.relPath)
        log.info { "CLASSIFY: ${item.target.relPath} → photo (no text in the image), date ${dates.date ?: "none"} of ${dates.dates.size}" }
        return DocumentClassification(
            fileHash = item.target.fileHash,
            type = DocumentType.PHOTO,
            confidence = null,
            reason = "No text found in the image: a photo, not a document.",
            date = dates.date,
            dates = dates.dates,
            model = NO_MODEL,
            origin = ClassificationOrigin.PHOTO_WITHOUT_TEXT,
            sourceMethod = ExtractionMethod.GLM_OCR,
            trimmed = false,
            overflow = false,
            classifiedAt = clock(),
        )
    }

    /** An ebook by its magic bytes: certain, so it doesn't need review, only the user's confirmation as any other. */
    private fun ebook(item: Item): DocumentClassification {
        val format = item.target.fileType?.label
        log.info { "CLASSIFY: ${item.target.relPath} → ebook ($format by its magic bytes, without the model)" }
        return DocumentClassification(
            fileHash = item.target.fileHash,
            type = DocumentType.EBOOK,
            confidence = 1.0,
            reason = "Recognised by its magic bytes: $format.",
            date = null,
            dates = emptyList(),
            model = BY_FORMAT,
            origin = ClassificationOrigin.FILE_FORMAT,
            sourceMethod = null,
            trimmed = false,
            overflow = false,
            classifiedAt = clock(),
        )
    }

    /** The model called it a photo: dated by when it was taken rather than by a date in its text, when there is one. */
    private fun DocumentClassification.datedAsPhoto(item: Item): DocumentClassification {
        val photo = photoDates(item.folderId, item.target.relPath)
        return copy(date = photo.date ?: date, dates = photo.dates + dates)
    }


    private fun Classifier.Result.toStored(fileHash: FileHash, method: ExtractionMethod) = DocumentClassification(
        fileHash = fileHash,
        type = type,
        confidence = confidence,
        reason = reason,
        date = date,
        dates = dates,
        model = model,
        sourceMethod = method,
        trimmed = trimmed,
        overflow = overflow,
        classifiedAt = clock(),
    )

    /** [startOver]: guarded by [lock], as it can be set while the item is being classified. */
    class Item internal constructor(val folderId: Long, val target: ClassificationTarget, internal var startOver: Boolean = false)

    private suspend fun startOver(item: Item) = lock.withLock { item.startOver }

    /** The content's text was removed or turned out blank since it was listed. */
    private class NoTextException : Exception("No extracted text")

    companion object {
        /** The model of a photo found without asking one. */
        const val NO_MODEL = "none (no text in the image)"

        /** The model of an ebook, told by its magic bytes. */
        const val BY_FORMAT = "none (an ebook file)"

        /** The model of a document without extracted text whose type the user picked by hand. */
        const val BY_HAND = "none (picked by hand, no text)"

        /**
         * A document without extracted text, typed by the user as [type]: stored
         * as the model's answer and as the user's type, so a later run of the model (once it has
         * text) doesn't replace the user's choice. No confidence and no dates: it waits for the
         * user's confirmation, with a date typed when its folder needs one.
         */
        fun byHand(fileHash: FileHash, type: DocumentType, at: Long) = DocumentClassification(
            fileHash = fileHash,
            type = type,
            confidence = null,
            reason = "",
            date = null,
            dates = emptyList(),
            model = BY_HAND,
            origin = ClassificationOrigin.BY_HAND,
            sourceMethod = null,
            trimmed = false,
            overflow = false,
            classifiedAt = at,
            userType = type,
        )

        /** Contents of these types are [DocumentType.EBOOK] without the model; the `targets` query lists them. */
        val EBOOK_FILE_TYPES = setOf(FileType.EPUB, FileType.MOBI)

        /** Which stored text a document is classified from, best first. */
        val TEXT_PREFERENCE = listOf(
            ExtractionMethod.PDF_OCR,
            ExtractionMethod.GLM_OCR,
            ExtractionMethod.OFFICE_DOCUMENT,
            ExtractionMethod.PLAIN_TEXT,
            ExtractionMethod.PDF_TEXT_LAYER,
        )
    }
}

/**
 * The text a document is classified from, as the Classification screen also shows it: the fullest one stored for
 * [fileHash] ([ClassificationService.TEXT_PREFERENCE]), a scanned PDF's OCR text over its (empty or partial) text
 * layer. Null when none has readable text. Blocking.
 */
fun ExtractionRepository.textToClassify(fileHash: FileHash): ExtractedText? =
    ClassificationService.TEXT_PREFERENCE.asSequence()
        .mapNotNull { find(fileHash, it) }
        .firstOrNull { it.error == null && it.text.isNotBlank() }
