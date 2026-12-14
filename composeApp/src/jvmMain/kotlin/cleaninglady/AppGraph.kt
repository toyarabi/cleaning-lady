package cleaninglady

import cleaninglady.core.filesystem.resolveInside
import cleaninglady.core.classification.ClassificationService
import cleaninglady.core.classification.DocumentClassifier
import cleaninglady.core.classification.ExifPhotoDates
import cleaninglady.core.classification.PhotoDates
import cleaninglady.core.database.AppDatabase
import cleaninglady.core.database.DatabaseBackup
import cleaninglady.core.database.DatabaseFactory
import cleaninglady.core.extraction.ExtractionService
import cleaninglady.core.extraction.GlmOcr
import cleaninglady.core.extraction.GlmOcrExtractor
import cleaninglady.core.extraction.OfficeDocumentExtractor
import cleaninglady.core.extraction.PdfOcrExtractor
import cleaninglady.core.extraction.PdfTextLayerExtractor
import cleaninglady.core.extraction.PlainTextExtractor
import cleaninglady.core.filesystem.DesktopFileOpener
import cleaninglady.core.filesystem.DesktopTrash
import cleaninglady.core.filesystem.FolderPaths
import cleaninglady.core.filesystem.JvmFilePreviewer
import cleaninglady.core.filesystem.PdfBoxPages
import cleaninglady.core.filesystem.NioFileTransfer
import cleaninglady.core.filesystem.NioFolderWalker
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.filesystem.TesseractTextLocator
import cleaninglady.core.model.FileChecks
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.ollama.HttpOllamaClient
import cleaninglady.core.rotation.JvmFileRotator
import cleaninglady.core.rotation.JvmPageThumbnails
import cleaninglady.core.rotation.RotationService
import cleaninglady.core.rotation.TesseractOrientationCheck
import cleaninglady.core.sorting.KnownContentService
import cleaninglady.core.sorting.SortService
import cleaninglady.core.scanning.DuplicateTrash
import cleaninglady.core.scanning.ScanService
import cleaninglady.core.scanning.WorkLock
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Manual DI for the desktop app: owns the database and the app-scoped background jobs.
 * Call [start] before showing the window and [shutdown] after it closes.
 */
private val log = KotlinLogging.logger {}

class AppGraph(
    private val database: AppDatabase = AppDirs.database.let { file ->
        DatabaseBackup.backup(file, AppDirs.backups)
        DatabaseFactory.open(file)
    },
    private val lastFolder: LastFolder = LastFolder(),
    private val settings: PreferencesSettings = PreferencesSettings(AppDirs.secrets()),
) {

    /** Outlives every screen; background jobs run here. A job's uncaught failure is logged, not rethrown. */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> log.error(e) { "Background job failed" } },
    )

    /** A scan and moving duplicates to the Trash never run at the same time. */
    private val workLock = WorkLock()

    private val hasher = Sha256FileHasher()

    private val trash = DesktopTrash()

    val scanService = ScanService(
        folders = database.folders,
        scans = database.scans,
        files = database.files,
        walker = NioFolderWalker(),
        hasher = hasher,
        scope = scope,
        ioDispatcher = Dispatchers.IO,
        clock = System::currentTimeMillis,
        workLock = workLock,
    )

    private val duplicateTrash = DuplicateTrash(
        folders = database.folders,
        files = database.files,
        hasher = hasher,
        trash = trash,
        scanner = scanService,
        workLock = workLock,
        ioDispatcher = Dispatchers.IO,
    )

    /**
     * Checks images and scanned PDF pages for sideways or upside-down pages after every completed
     * scan (Tesseract, when installed), and turns files on disk when asked on the Rotation tab.
     */
    private val rotationService = RotationService(
        folders = database.folders,
        files = database.files,
        rotations = database.rotations,
        check = TesseractOrientationCheck(),
        rotator = JvmFileRotator(trash),
        hasher = hasher,
        scanner = scanService,
        workLock = workLock,
        scope = scope,
        ioDispatcher = Dispatchers.IO,
        clock = System::currentTimeMillis,
    )

    /** Ollama at the URL and with the API key from Settings (read for every request), for OCR and classification. */
    private val ollama = HttpOllamaClient({ settings.ollama.value.url }, apiKey = { settings.ollama.value.apiKey })

    /** GLM-OCR in Ollama, shared by the PDF page and image steps. The model comes from Settings. */
    private val glmOcr = GlmOcr(ollama, model = { settings.ollama.value.ocrModel })

    /**
     * Reads the text of scanned files, step by step in this order: the text layer of every PDF
     * (which marks pages that need OCR), then GLM-OCR of those marked PDF pages, then the text in
     * images with GLM-OCR. Ollama must already be running; the app doesn't start it. Runs only
     * when asked on the Content Extraction screen.
     */
    private val extractionService = ExtractionService(
        folders = database.folders,
        extractions = database.extractions,
        // Run order: the fast readers for every file first, slow OCR after.
        extractors = listOf(
            PdfTextLayerExtractor(),
            PlainTextExtractor(),
            OfficeDocumentExtractor(),
            PdfOcrExtractor(
                glmOcr,
                maxSide = { settings.extraction.value.imageQuality.maxSide },
                maxDpi = { settings.extraction.value.imageQuality.maxDpi },
            ),
            GlmOcrExtractor(glmOcr, maxSide = { settings.extraction.value.imageQuality.maxSide }),
        ),
        scope = scope,
        ioDispatcher = Dispatchers.IO,
        clock = System::currentTimeMillis,
        settings = settings.extraction,
        leftOut = database.leftOut,
    )

    /**
     * Sorts documents into types and finds their dates with a model in Ollama, from the text
     * extraction stored. Runs only when asked on the Classification screen.
     */
    private val classificationService = ClassificationService(
        extractions = database.extractions,
        classifications = database.classifications,
        // The model becomes a setting on the Ollama tab (classification step 5).
        classifier = DocumentClassifier(
            ollama,
            model = { settings.ollama.value.classificationModel },
            descriptions = { settings.classification.value.descriptions },
        ),
        scope = scope,
        ioDispatcher = Dispatchers.IO,
        clock = System::currentTimeMillis,
        photoDates = { folderId, relPath ->
            database.folders.folder(folderId)?.let { ExifPhotoDates.read(resolveInside(it.path, relPath)) } ?: PhotoDates.NONE
        },
        leftOut = database.leftOut,
    )

    private val selection = FolderSelection()
    private val checks = FileChecks()

    /** A destination as typed, absolute and normalized ("~" is the home folder). */
    private val resolvePath: (String) -> String =
        { FolderPaths.normalize(it.replaceFirst(Regex("^~"), Regex.escapeReplacement(System.getProperty("user.home").orEmpty()))) }

    /** Sorts confirmed documents into the destination from Settings; dry run first, then apply. */
    private val sortService = SortService(
        folders = database.folders,
        files = database.files,
        classifications = database.classifications,
        filings = database.filings,
        settings = settings,
        walker = NioFolderWalker(),
        hasher = hasher,
        transfer = NioFileTransfer(),
        trash = trash,
        scanner = scanService,
        workLock = workLock,
        ioDispatcher = Dispatchers.IO,
        resolvePath = resolvePath,
        clock = System::currentTimeMillis,
        leftOut = database.leftOut,
        // What extraction can't read isn't a document: it goes to other/.
        readable = extractionService::couldRead,
    )

    /** The Folder Scanner's "Already have": other scanned folders, the filing history and the archive. */
    private val knownContent = KnownContentService(
        folders = database.folders,
        files = database.files,
        filings = database.filings,
        settings = settings,
        walker = NioFolderWalker(),
        hasher = hasher,
        transfer = NioFileTransfer(),
        ioDispatcher = Dispatchers.IO,
        resolvePath = resolvePath,
    )

    val dependencies = AppDependencies(
        folders = database.folders,
        scans = database.scans,
        files = database.files,
        scanService = scanService,
        duplicateTrash = duplicateTrash,
        rotations = database.rotations,
        rotationService = rotationService,
        pageThumbnails = JvmPageThumbnails(),
        extractions = database.extractions,
        extractionService = extractionService,
        classifications = database.classifications,
        classificationService = classificationService,
        sortService = sortService,
        knownContent = knownContent,
        sortChoices = database.sortChoices,
        filePreviewer = JvmFilePreviewer(),
        pdfPages = PdfBoxPages(),
        textLocator = TesseractTextLocator(),
        fileOpener = DesktopFileOpener(),
        selection = selection,
        checks = checks,
        leftOut = database.leftOut,
        settings = settings,
        ollamaAt = { url, apiKey -> HttpOllamaClient(url, apiKey = apiKey) },
        ioDispatcher = Dispatchers.IO,
        clock = System::currentTimeMillis,
        displayPath = { FolderPaths.display(it) },
        homeDir = System.getProperty("user.home").orEmpty(),
    )

    suspend fun start() {
        settings.ollama.value.let { log.info { "Ollama at ${it.url}, OCR model ${it.ocrModel}, classification model ${it.classificationModel}, API key: ${if (it.apiKey.isEmpty()) "none" else settings.keySource}" } }
        log.info { "Extraction settings: ${settings.extraction.value}" }
        settings.classification.value.let { c ->
            log.info { "Sorting settings: destination '${c.destination}', ${c.mode}, folders ${c.rules.map { (t, r) -> "$t=${if (r.sort) r.folder else "off"}" }}" }
        }
        scanService.recoverInterrupted()
        rotationService.start()
        restoreSelection()
        // Every later change (a pick, a recent folder, "Change") is remembered for the next launch.
        scope.launch {
            selection.selectedId.drop(1).collect { id ->
                runCatching { lastFolder.save(id) }.onFailure { log.warn(it) { "Could not remember the selected folder" } }
            }
        }
    }

    /** Reopens the folder selected when the app last closed, if it's still in the database. */
    private suspend fun restoreSelection() {
        val id = runCatching { lastFolder.load() }.onFailure { log.warn(it) { "Could not read the last selected folder" } }.getOrNull()
            ?: return
        val folder = withContext(Dispatchers.IO) { database.folders.folder(id) }
        if (folder == null) {
            log.info { "Last selected folder #$id no longer exists" }
            return
        }
        log.info { "Reopening last selected folder #$id: ${folder.path}" }
        selection.select(id)
    }

    /** Stops a running scan (saved as INTERRUPTED), the rotation check, text extraction and classification, then closes the database. */
    suspend fun shutdown() {
        scanService.shutdown()
        rotationService.shutdown()
        extractionService.shutdown()
        classificationService.shutdown()
        scope.cancel()
        database.close()
        log.info { "Database closed" }
    }
}
