package cleaninglady

import cleaninglady.core.classification.ClassificationService
import cleaninglady.core.extraction.ExtractionService
import cleaninglady.core.filesystem.FileOpener
import cleaninglady.core.filesystem.FilePreviewer
import cleaninglady.core.filesystem.PdfPages
import cleaninglady.core.filesystem.TextLocator
import cleaninglady.core.model.ClassificationRepository
import cleaninglady.core.model.ExtractionRepository
import cleaninglady.core.model.FileChecks
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.LeftOutRepository
import cleaninglady.core.model.RotationRepository
import cleaninglady.core.model.ScanRepository
import cleaninglady.core.model.SettingsStore
import cleaninglady.core.model.SortChoiceRepository
import cleaninglady.core.ollama.OllamaClient
import cleaninglady.core.rotation.PageThumbnails
import cleaninglady.core.rotation.RotationService
import cleaninglady.core.scanning.DuplicateTrash
import cleaninglady.core.scanning.ScanService
import cleaninglady.core.model.KnownContentFinder
import cleaninglady.core.sorting.SortService
import kotlinx.coroutines.CoroutineDispatcher

/** App-wide objects the screens' view models are built from. Created by the platform entry point. */
class AppDependencies(
    val folders: FolderRepository,
    val scans: ScanRepository,
    val files: FileRepository,
    val scanService: ScanService,
    val duplicateTrash: DuplicateTrash,
    val rotations: RotationRepository,
    val rotationService: RotationService,
    val pageThumbnails: PageThumbnails,
    val extractions: ExtractionRepository,
    val extractionService: ExtractionService,
    val classifications: ClassificationRepository,
    val classificationService: ClassificationService,
    /** Sorting's dry run and apply; no screen uses it yet (the design's Sorting screen is to come). */
    val sortService: SortService,
    /** Which of a folder's contents the user already has: the Folder Scanner's "Already have". */
    val knownContent: KnownContentFinder,
    /** The Cleaning screen's "Use new location" choices. */
    val sortChoices: SortChoiceRepository,
    val filePreviewer: FilePreviewer,
    /** A PDF's pages and text positions, for the Classification quick look. */
    val pdfPages: PdfPages,
    /** Where the text is on images and scanned pages, to frame the found dates on them. */
    val textLocator: TextLocator,
    val fileOpener: FileOpener,
    val selection: FolderSelection,
    /** The files checked on Content Extraction and Classification. */
    val checks: FileChecks,
    /** Contents left out of extraction, classification and Cleaning. */
    val leftOut: LeftOutRepository,
    val settings: SettingsStore,
    /** An Ollama client for a URL and API key other than the saved ones (the Settings screen's draft). */
    val ollamaAt: (url: String, apiKey: String?) -> OllamaClient,
    val ioDispatcher: CoroutineDispatcher,
    val clock: () -> Long,
    /** How a stored absolute path is shown to the user. */
    val displayPath: (String) -> String,
    /** The user's home folder, what "~" in a path stands for. */
    val homeDir: String,
)
