package cleaninglady.core.model

import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.flow.StateFlow

// The background jobs as the screens and the other jobs see them: only what they call, so they
// don't depend on the services' construction (and a test can stand in for one).

/** Scans folders in the background, one at a time. */
interface ScanRunner : BackgroundJob<ScanProgress> {
    /** Starts scanning [folderId]; false when a scan or another file job (Trash, rotation, filing) is running. */
    suspend fun start(folderId: Long): Boolean
}

/** Reads the text of a folder's files in the background, and says which files it can read. */
interface ExtractionRunner : BackgroundJob<ExtractionProgress> {
    /** Which extraction methods are on; a change applies to the next request. */
    val settings: StateFlow<ExtractionSettings>

    /** The file types some method reads when on. */
    val fileTypes: Set<FileType>

    /** Whether some method that is on reads a file of [type] with [extension] (lowercase, "" for none). */
    fun supports(type: FileType, extension: String): Boolean

    /** Whether some method reads such a file when it is on. */
    fun couldRead(type: FileType, extension: String): Boolean

    /** The methods on (or, [evenIfOff], all) that read such a file, in order; OCR steps aren't listed. */
    fun methodsFor(type: FileType, extension: String, evenIfOff: Boolean = false): List<ExtractionMethod>

    /** The OCR step that is on (or, [evenIfOff], any) and reads the pages [method] marks. */
    fun followUpFor(method: ExtractionMethod, evenIfOff: Boolean = false): ExtractionMethod?

    /** Queues [folderId]'s files (only [fileHashes] when given); with [again] also those already read. */
    suspend fun request(folderId: Long, fileHashes: Set<FileHash>? = null, again: Boolean = false)
}

/** Classifies a folder's documents in the background. */
interface ClassificationRunner : BackgroundJob<ClassificationProgress> {
    /**
     * Queues [folderId]'s documents with text (only [fileHashes] when given); with [again] also those
     * classified; [startOver] drops the user's review when the new answer is saved.
     */
    suspend fun request(folderId: Long, fileHashes: Set<FileHash>? = null, again: Boolean = false, startOver: Boolean = false)
}
