package cleaninglady.feature.classification

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cleaninglady.core.classification.ClassificationService
import cleaninglady.core.classification.textToClassify
import cleaninglady.core.designsystem.component.QuickLook
import cleaninglady.core.designsystem.component.QuickLookContent
import cleaninglady.core.designsystem.component.QuickLookPage
import cleaninglady.core.designsystem.component.QuickLookPages
import cleaninglady.core.designsystem.component.Thumbnail
import cleaninglady.core.designsystem.component.clicked
import cleaninglady.core.designsystem.state.RELOAD_AT_MOST_EVERY_MS
import cleaninglady.core.designsystem.state.WhileOnScreen
import cleaninglady.core.designsystem.state.WhileUsed
import cleaninglady.core.designsystem.state.atMostEvery
import cleaninglady.core.filesystem.FilePreview
import cleaninglady.core.filesystem.FilePreviewer
import cleaninglady.core.filesystem.PdfPage
import cleaninglady.core.filesystem.PdfPages
import cleaninglady.core.filesystem.TextLocator
import cleaninglady.core.model.CheckAction
import cleaninglady.core.model.CheckedRows
import cleaninglady.core.model.ClassificationProgress
import cleaninglady.core.model.ClassificationRepository
import cleaninglady.core.model.ClassificationRunner
import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.ClassificationTarget
import cleaninglady.core.model.DocumentClassification
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractionRepository
import cleaninglady.core.model.FileChecks
import cleaninglady.core.model.FileKind
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.JobState
import cleaninglady.core.model.LeftOutRepository
import cleaninglady.core.model.value.FileHash
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.decodeToImageBitmap

private val log = KotlinLogging.logger {}

/**
 * The selected folder's documents with extracted text, how the model classified them, and the
 * user's review. Classification only runs when asked here, on the app-wide [ClassificationService].
 * Documents the app could read but has no text for are listed too ([DocumentStatus.NoText]): the
 * user types them by hand.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ClassificationViewModel(
    private val folders: FolderRepository,
    private val files: FileRepository,
    private val extractions: ExtractionRepository,
    private val classifications: ClassificationRepository,
    private val service: ClassificationRunner,
    private val previewer: FilePreviewer,
    private val pdfPages: PdfPages,
    private val selection: FolderSelection,
    private val ioDispatcher: CoroutineDispatcher,
    /** How a stored absolute path is shown, e.g. with the home folder as `~`. */
    private val displayPath: (String) -> String,
    /** The saved Settings → Classification: where each type's documents go. */
    private val settings: StateFlow<ClassificationSettings>,
    /** The files checked on this screen and on Content Extraction. */
    private val checks: FileChecks,
    /** Contents left out of every step. */
    private val leftOutStore: LeftOutRepository,
    /**
     * Whether Content Extraction can read a file of this type and extension (lowercase): such a file
     * without text is listed as [DocumentStatus.NoText].
     */
    private val couldRead: (FileType, String) -> Boolean,
    /** Epoch ms, for a type picked by hand. */
    private val clock: () -> Long,
    /** Finds where the text is on images and scanned pages, so the found dates are framed there too. */
    private val locator: TextLocator,
) : ViewModel() {

    private val ui = MutableStateFlow(ClassificationUi())
    private val states = ClassificationStates(displayPath)

    private val _effects = Channel<ClassificationEffect>(Channel.BUFFERED)
    val effects: Flow<ClassificationEffect> = _effects.receiveAsFlow()

    /** Runs on every screen: the tab's badge ([reviewCount]) comes from it. */
    private val folderData: StateFlow<ClassificationFolder?> = selection.selectedId.flatMapLatest { id ->
        if (id == null) flowOf(null) else observeFolder(id)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val progress: Flow<ClassificationProgress?> = service.state.map { (it as? JobState.Running)?.progress }.distinctUntilChanged()

    private val checked: Flow<Set<Long>> = selection.selectedId.flatMapLatest { id ->
        if (id == null) flowOf(emptySet()) else checks.observe(id)
    }

    private val uiAndChecks = combine(ui, checked) { ui, checked -> ui to checked }

    /** The state without what is read from the selected document's file and text. */
    private val listed: StateFlow<ClassificationState> = combine(folderData, progress, service.state, uiAndChecks, settings) { data, progress, job, (ui, checked), settings ->
        data?.let { with(states) { it.toState(progress, job, ui, settings, checked) } } ?: ClassificationState()
    }.flowOn(ioDispatcher).stateIn(viewModelScope, WhileUsed, ClassificationState())

    /** The selected document's file, for its thumbnail. */
    private val selectedFile: Flow<PreviewKey?> = listed
        .map { s ->
            val row = s.detail?.row ?: return@map null
            val root = folderData.value?.folder?.path ?: return@map null
            PreviewKey(row.fileHash, root, row.relPath, row.fileType)
        }
        .distinctUntilChanged()

    private val thumbnail: StateFlow<Loaded<Thumbnail>?> = selectedFile
        .transformLatest { key ->
            if (key == null) {
                emit(null)
            } else {
                emit(Loaded<Thumbnail>(key.fileHash, Thumbnail.Loading))
                emit(Loaded(key.fileHash, withContext(ioDispatcher) { loadThumbnail(key) }))
            }
        }.stateIn(viewModelScope, WhileUsed, null)

    /**
     * The text the model read, for the quick look and the found dates' excerpts: while the quick look
     * is open or the selected document has found dates. Null inside: the document has none.
     */
    private val selectedText: StateFlow<Loaded<String?>?> = combine(listed, ui) { s, ui ->
        s.detail?.takeIf { ui.quickLook || it.foundDates.isNotEmpty() }?.row?.fileHash
    }
        .distinctUntilChanged()
        .transformLatest { fileHash ->
            if (fileHash == null) emit(null) else emit(Loaded(fileHash, withContext(ioDispatcher) { loadText(fileHash) }))
        }.stateIn(viewModelScope, WhileUsed, null)

    /** The quick look's PDF, its pages with their text: read once per document while the quick look is open. Null inside: unreadable. */
    private val quickLookPdf: StateFlow<Loaded<List<PdfPage>?>?> = combine(selectedFile, ui.map { it.quickLook }.distinctUntilChanged()) { key, open ->
        key?.takeIf { open && it.type == FileType.PDF }
    }
        .distinctUntilChanged()
        .transformLatest { key ->
            if (key == null) emit(null) else emit(Loaded(key.fileHash, withContext(ioDispatcher) { readPdf(key) }))
        }.stateIn(viewModelScope, WhileUsed, null)

    /** The quick look's rendered PDF pages, of one document; the UI asks for a page as it comes into view. */
    private val pageImages = QuickLookPages(viewModelScope, ioDispatcher)

    /**
     * Where the text is on the quick look's pages the text layer doesn't give the found dates on
     * (scans), read from the rendered page: of one document, by page index.
     */
    private val locatedPages = MutableStateFlow<Pair<FileHash?, Map<Int, PdfPage>>>(null to emptyMap())

    /** Pages being located: (hash, page index). Touched on the main thread only. */
    private val locating = mutableSetOf<Pair<FileHash, Int>>()

    /** Where the text is on the quick look's image, while it is open on an image with found dates. Null inside: not found. */
    private val locatedImage: StateFlow<Loaded<PdfPage?>?> = combine(listed, ui.map { it.quickLook }.distinctUntilChanged()) { s, open ->
        val detail = s.detail?.takeIf { open && it.row.kind == FileKind.IMAGE && it.foundDates.isNotEmpty() } ?: return@combine null
        val root = folderData.value?.folder?.path ?: return@combine null
        PreviewKey(detail.row.fileHash, root, detail.row.relPath, detail.row.fileType)
    }
        .distinctUntilChanged()
        .transformLatest { key ->
            if (key == null) emit(null) else emit(Loaded(key.fileHash, withContext(ioDispatcher) { locateImage(key) }))
        }.stateIn(viewModelScope, WhileUsed, null)

    private val pdfView = combine(quickLookPdf, pageImages.pages, locatedPages, locatedImage) { pdf, images, pages, image ->
        PdfView(pdf, images, pages, image)
    }

    val state: StateFlow<ClassificationState> = combine(listed, thumbnail, selectedText, ui, pdfView) { s, thumb, loaded, ui, view ->
        val detail = s.detail ?: return@combine s
        val fileHash = detail.row.fileHash
        val shown = thumb?.takeIf { it.fileHash == fileHash }?.value ?: Thumbnail.Loading
        val text = loaded?.takeIf { it.fileHash == fileHash }
        val foundDates = text?.value?.let { t -> detail.foundDates.map { it.copy(excerpt = dateExcerpt(t, it.context)) } } ?: detail.foundDates
        s.copy(
            detail = detail.copy(thumbnail = shown, foundDates = foundDates),
            quickLook = if (ui.quickLook) quickLook(s, detail.copy(foundDates = foundDates), shown, text, ui, view) else null,
        )
    }.stateIn(viewModelScope, WhileOnScreen, ClassificationState())

    /** Documents that need review, for the tab's badge on every screen: without building [state]. */
    val reviewCount: StateFlow<Int> = combine(folderData, progress) { data, progress ->
        data?.let { with(states) { it.reviewCount(progress) } } ?: 0
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    init {
        // Another folder starts from the defaults.
        viewModelScope.launch { selection.selectedId.collect { ui.value = ClassificationUi() } }
    }

    fun onAction(action: ClassificationAction) {
        log.info { "Classification: $action" }
        when (action) {
            is ClassificationAction.Open -> ui.update { it.copy(filter = action.filter, selected = action.fileHash ?: it.selected, dateDraft = null) }
            is ClassificationAction.SelectDocument -> select(action.fileHash)
            is ClassificationAction.SortBy -> ui.update { it.copy(sort = it.sort.clicked(action.column)) }
            ClassificationAction.DateTypingDone -> ui.update { it.copy(dateDraft = null) }
            ClassificationAction.SelectPrevious -> moveSelection(-1)
            ClassificationAction.SelectNext -> moveSelection(1)
            ClassificationAction.ClassifyAll -> request(fileHashes = checkedScope(), again = false)
            ClassificationAction.ClassifyAllAgain -> {
                if (userParts().isNotEmpty()) ui.update { it.copy(confirmRerun = true) } else rerunAll()
            }
            ClassificationAction.ConfirmRerun -> {
                ui.update { it.copy(confirmRerun = false) }
                rerunAll()
            }
            ClassificationAction.CancelRerun -> ui.update { it.copy(confirmRerun = false) }
            is ClassificationAction.ToggleLeftOut -> toggleLeftOut(action.fileHash)
            ClassificationAction.LeaveOutChecked -> leaveOutChecked()
            // Without text the model has nothing to read: a re-run would only drop the user's review.
            is ClassificationAction.Classify -> if (state.value.rows.none { it.fileHash == action.fileHash && it.leftOut } &&
                folderData.value?.noText?.contains(action.fileHash) != true
            ) {
                select(action.fileHash)
                // Re-running one file starts it over: the new answer replaces the corrections.
                // Dropped by the service with the answer, so Stop or Ollama down leaves the review as it was.
                request(setOf(action.fileHash), again = true, startOver = true)
            }
            ClassificationAction.Stop -> service.cancel()
            is ClassificationAction.Check -> check(action.action)
            is ClassificationAction.PickType -> if (!typeByHand(action.type)) withClassified { c ->
                // Picking the model's own type keeps it: no correction. Only Confirm marks it reviewed.
                write { classifications.setUserType(c.fileHash, action.type.takeIf { it != c.type }) }
            }
            ClassificationAction.ResetType -> withClassified { c -> write { classifications.setUserType(c.fileHash, null) } }
            is ClassificationAction.EditDate -> editDate(action.text)
            is ClassificationAction.PickDate -> withClassified { c -> setDate(c, action.date) }
            ClassificationAction.ResetDate -> withClassified { c ->
                ui.update { it.copy(dateDraft = null) }
                write { classifications.setUserDate(c.fileHash, null) }
            }
            ClassificationAction.Confirm -> confirm()
            ClassificationAction.ViewText -> selectedRow()?.let { _effects.trySend(ClassificationEffect.ShowText(it.fileId)) }
            ClassificationAction.ToggleQuickLook -> if (ui.value.quickLook) closeQuickLook() else openQuickLook()
            ClassificationAction.CloseQuickLook -> closeQuickLook()
            ClassificationAction.ToggleQuickLookText -> ui.update { it.copy(quickLookText = !it.quickLookText) }
            is ClassificationAction.ShowQuickLookPage -> renderPage(action.index)
        }
    }

    /** Opens on the document itself, where it can be shown. */
    private fun openQuickLook() = ui.update { it.copy(quickLook = selectedRow() != null, quickLookText = false) }

    private fun closeQuickLook() {
        ui.update { it.copy(quickLook = false) }
        pageImages.clear()
        locatedPages.value = null to emptyMap()
    }

    /** Renders the selected PDF's page [index] for the quick look, unless it is rendered or rendering. */
    private fun renderPage(index: Int) {
        val row = selectedRow() ?: return
        val root = folderData.value?.folder?.path ?: return
        val fileHash = row.fileHash
        if (row.fileType != FileType.PDF) return
        pageImages.render(
            fileHash.value, index,
            render = { pdfPages.render(root, row.relPath, index, QuickLookPages.WIDTH_PX) },
            onError = { e -> log.warn(e) { "Quick look: page ${index + 1} of ${row.relPath} failed" } },
            then = { png -> locatePage(fileHash, index, png) },
        )
    }

    /**
     * Finds where the text is on page [index] of [fileHash] from its rendering [png], when the page has
     * found dates the text layer doesn't place (a scan): once per page while the quick look is open.
     */
    private fun locatePage(fileHash: FileHash, index: Int, png: ByteArray) {
        val detail = selectedDetail()?.takeIf { it.row.fileHash == fileHash && it.foundDates.isNotEmpty() } ?: return
        val page = quickLookPdf.value?.takeIf { it.fileHash == fileHash }?.value?.getOrNull(index) ?: return
        if (dateMarks(page, detail.foundDates).isNotEmpty()) return
        val located = locatedPages.value
        if ((located.first == fileHash && index in located.second) || !locating.add(fileHash to index)) return
        viewModelScope.launch {
            try {
                // The page is rendered QuickLookPages.WIDTH_PX wide; its width is in points, 72 to the inch.
                val dpi = (QuickLookPages.WIDTH_PX * 72 / page.width.coerceAtLeast(1f)).toInt()
                val found = locator.locate(png, dpi) ?: return@launch
                if (!ui.value.quickLook || selectedRow()?.fileHash != fileHash) return@launch
                locatedPages.update { (s, pages) -> fileHash to (if (s == fileHash) pages else emptyMap()) + (index to found) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn(e) { "Quick look: can't find the text on page ${index + 1}" }
            } finally {
                locating.remove(fileHash to index)
            }
        }
    }

    /** Where the text is on the image [key], null when it can't be told. */
    private suspend fun locateImage(key: PreviewKey): PdfPage? = try {
        (previewer.preview(key.root, key.relPath, key.type) as? FilePreview.Image)?.let { locator.locate(it.encoded) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn(e) { "Quick look: can't find the text on ${key.relPath}" }
        null
    }

    /** The rows the filter shows that can be checked: not the left-out ones. */
    private fun checkable(): List<DocumentRow> = state.value.rows.filter { !it.leftOut }

    /** Leaves the document [fileHash] out of every step, or takes it back in; a document left out is unchecked. */
    private fun toggleLeftOut(fileHash: FileHash) {
        val data = folderData.value ?: return
        setLeftOut(data, listOf(fileHash), out = fileHash !in data.leftOut)
    }

    /** Leaves out every checked document. */
    private fun leaveOutChecked() {
        val data = folderData.value ?: return
        val fileHashes = state.value.checkedFileHashes
        if (fileHashes.isNotEmpty()) setLeftOut(data, fileHashes, out = true)
    }

    private fun setLeftOut(data: ClassificationFolder, fileHashes: Collection<FileHash>, out: Boolean) {
        log.info { "${if (out) "Leave out" else "Include again"} ${fileHashes.size} document(s)" }
        if (out) {
            val ids = fileHashes.flatMapTo(HashSet(), ::idsOf)
            checks.update(data.folder.id) { it - ids }
        }
        viewModelScope.launch { withContext(ioDispatcher) { leftOutStore.set(data.folder.id, fileHashes, out) } }
    }

    private fun idsOf(fileHash: FileHash): Set<Long> = folderData.value?.idsBySha?.get(fileHash).orEmpty()

    /** A check action on the documents the filter shows; a document's copies are checked with it. */
    private fun check(action: CheckAction<FileHash>) {
        val folderId = folderData.value?.folder?.id ?: return
        val rows = state.value.rows
        val outcome = CheckedRows(rows.map { it.fileHash }, checkable().mapTo(HashSet()) { it.fileHash }, ::idsOf)
            .apply(action, selected = selectedRow(rows)?.fileHash, anchor = ui.value.anchor) { shasFor(it, checkable()) } ?: return
        checks.update(folderId, outcome.change)
        val next = outcome.select
        ui.update { if (next == null) it.copy(anchor = outcome.anchor ?: it.anchor) else it.copy(anchor = outcome.anchor, selected = next, dateDraft = null) }
    }

    /** The checked documents when there are any (also those the filter hides), else null: the whole folder. */
    private fun checkedScope(): Set<FileHash>? = state.value.checkedFileHashes.takeIf { it.isNotEmpty() }

    private fun select(fileHash: FileHash) = ui.update { it.copy(selected = fileHash, dateDraft = null) }

    /**
     * The selected document's row, from [ui] rather than [state]: [state] catches up one dispatch later,
     * so ↓ ↓ moved one row and a key right after ↓ acted on the row before it. The first row by default,
     * as in the state.
     */
    private fun selectedRow(rows: List<DocumentRow> = state.value.rows): DocumentRow? =
        rows.find { it.fileHash == ui.value.selected } ?: rows.firstOrNull()

    /** The selected document's detail, built from [ui] now (a date typed just before Enter counts). */
    private fun selectedDetail(rows: List<DocumentRow> = state.value.rows): DocumentDetail? {
        val row = selectedRow(rows) ?: return null
        val data = folderData.value ?: return null
        return with(states) { data.detail(row, ui.value, settings.value) }
    }

    private fun request(fileHashes: Set<FileHash>?, again: Boolean, startOver: Boolean = false) {
        val folderId = folderData.value?.folder?.id ?: return
        viewModelScope.launch { service.request(folderId, fileHashes, again, startOver) }
    }

    /** Every document of the folder (or the checked ones) again, from the model's answers: corrections and confirmations go first. */
    private fun rerunAll() = request(fileHashes = checkedScope(), again = true, startOver = true)

    /** The classifications with a user's type, date or confirmation: the checked documents' if any are checked, else the folder's. */
    private fun userParts(): List<DocumentClassification> {
        val scope = checkedScope()
        val out = folderData.value?.leftOut.orEmpty()
        val noText = folderData.value?.noText.orEmpty()
        return folderData.value?.stored?.values.orEmpty()
            .filter { scope == null || it.fileHash in scope }
            .filter { it.fileHash !in out }
            // Not run again (no text), so their type picked by hand isn't dropped.
            .filter { it.fileHash !in noText }
            .filter { it.userType != null || it.userDate != null || it.reviewed }
    }

    /**
     * The selected document has no text and no classification: stores [type] as picked by hand and
     * returns true. Only Confirm marks it reviewed, as for any other document.
     */
    private fun typeByHand(type: DocumentType): Boolean {
        val row = selectedRow()?.takeIf { it.status == DocumentStatus.NoText && !it.leftOut } ?: return false
        log.info { "Type picked by hand for ${row.relPath} (no text): ${type.name}" }
        val at = clock()
        write { classifications.saveResult(ClassificationService.byHand(row.fileHash, type, at)); classifications.setUserType(row.fileHash, type) }
        return true
    }

    /** Runs [block] with the selected document's classification, if it has one. */
    private fun withClassified(block: (DocumentClassification) -> Unit) {
        val fileHash = selectedRow()?.fileHash ?: return
        folderData.value?.stored?.get(fileHash)?.let(block)
    }

    private fun write(block: () -> Unit) {
        viewModelScope.launch { withContext(ioDispatcher) { block() } }
    }

    private fun setDate(c: DocumentClassification, date: LocalDate) {
        ui.update { it.copy(dateDraft = null) }
        write { classifications.setUserDate(c.fileHash, date.takeIf { it != c.date }) }
    }

    /** Keeps what is typed; a complete date is stored at once. */
    private fun editDate(text: String) = withClassified { c ->
        ui.update { it.copy(dateDraft = c.fileHash to text) }
        parseDate(text)?.let { date -> write { classifications.setUserDate(c.fileHash, date.takeIf { it != c.date }) } }
    }

    /** Marks the selected document reviewed and moves to the next one that needs review, else the next row. */
    private fun confirm() {
        val rows = state.value.rows
        val detail = selectedDetail(rows) ?: return
        val status = detail.row.status as? DocumentStatus.Classified ?: return
        if (detail.dateInvalid || (status.date == null && status.dateRequired)) {
            log.info { "Confirm refused for ${detail.row.relPath}: date missing or invalid" }
            return
        }
        val index = rows.indexOfFirst { it.fileHash == detail.row.fileHash }
        val next = (1..rows.size).asSequence()
            .map { rows[(index + it) % rows.size] }
            .firstOrNull { it.fileHash != detail.row.fileHash && (it.status as? DocumentStatus.Classified)?.needsReview == true }
            ?: rows.getOrNull(index + 1)
            ?: detail.row
        log.info { "Confirm ${detail.row.relPath}, next ${next.relPath}" }
        write { classifications.confirm(detail.row.fileHash) }
        select(next.fileHash)
    }

    private fun moveSelection(by: Int) {
        val rows = state.value.rows
        val current = rows.indexOfFirst { it.fileHash == selectedRow(rows)?.fileHash }
        if (current < 0) return
        select(rows[(current + by).coerceIn(0, rows.lastIndex)].fileHash)
    }

    /**
     * A PDF shows its pages and an image itself, unless T asked for the text; any other document, and
     * a PDF that can't be read, its text, a line per row. The found dates are marked on both.
     */
    private fun quickLook(
        s: ClassificationState,
        detail: DocumentDetail,
        thumbnail: Thumbnail,
        text: Loaded<String?>?,
        ui: ClassificationUi,
        view: PdfView,
    ): QuickLook {
        val fileHash = detail.row.fileHash
        val (pdf, images) = view.pdf to view.images
        val located = view.pages.takeIf { it.first == fileHash }?.second.orEmpty()
        val original: QuickLookContent? = when {
            detail.row.fileType == FileType.PDF -> {
                val read = pdf?.takeIf { it.fileHash == fileHash }
                when {
                    read == null -> QuickLookContent.Loading
                    read.value == null -> null
                    else -> QuickLookContent.Pdf(
                        read.value.mapIndexed { i, page ->
                            QuickLookPage(
                                page.width / page.height.coerceAtLeast(1f),
                                images.of(fileHash.value)[i],
                                dateMarks(page, detail.foundDates).ifEmpty { located[i]?.let { dateMarks(it, detail.foundDates) }.orEmpty() },
                            )
                        },
                    )
                }
            }
            thumbnail is Thumbnail.Image -> QuickLookContent.Image(
                thumbnail.bitmap,
                view.image?.takeIf { it.fileHash == fileHash }?.value?.let { dateMarks(it, detail.foundDates) }.orEmpty(),
            )
            detail.row.kind == FileKind.IMAGE && thumbnail is Thumbnail.Loading -> QuickLookContent.Loading
            else -> null
        }
        val showingText = original == null || ui.quickLookText
        val content = when {
            !showingText -> original!!
            text == null -> QuickLookContent.Loading
            else -> text.value?.let { quickLookPage(it, detail.foundDates) } ?: QuickLookContent.None
        }
        return QuickLook(
            name = detail.row.name,
            position = s.rows.indexOfFirst { it.fileHash == fileHash } + 1,
            count = s.rows.size,
            content = content,
            switchable = original != null,
            showingText = showingText,
        )
    }

    /** Null when the PDF can't be read (damaged, password-protected): the quick look shows its text then. */
    private suspend fun readPdf(key: PreviewKey): List<PdfPage>? = try {
        pdfPages.read(key.root, key.relPath).takeIf { it.isNotEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn(e) { "Quick look: can't read ${key.relPath}" }
        null
    }

    private suspend fun loadThumbnail(key: PreviewKey): Thumbnail = try {
        when (val preview = previewer.preview(key.root, key.relPath, key.type)) {
            is FilePreview.Image -> Thumbnail.Image(preview.encoded.decodeToImageBitmap())
            is FilePreview.Page -> Thumbnail.Page(preview.png.decodeToImageBitmap())
            is FilePreview.Text -> Thumbnail.Text(preview.text.take(THUMBNAIL_TEXT_LIMIT))
            is FilePreview.Unsupported -> Thumbnail.None
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn(e) { "Preview failed: ${key.relPath}" }
        Thumbnail.None
    }

    /** Blocking. The text classification reads for [fileHash], null when there is none. */
    private fun loadText(fileHash: FileHash): String? = extractions.textToClassify(fileHash)?.text

    private fun observeFolder(id: Long): Flow<ClassificationFolder?> {
        val folder = folders.observeAll().map { all -> all.find { it.id == id } }.distinctUntilChanged()
        // The documents to list change when a scan saves files or extraction stores text.
        val targets = combine(files.observeSummary(id), extractions.observeStatuses(id)) { _, _ -> }
            .atMostEvery(RELOAD_AT_MOST_EVERY_MS)
            .mapLatest {
                withContext(ioDispatcher) {
                    val all = files.files(id)
                    val byPath = all.associateBy { it.relPath }
                    val idsBySha = all.filter { it.fileHash != null }.groupBy({ it.fileHash!! }, { it.id }).mapValues { it.value.toSet() }
                    val withText = classifications.targets(id)
                    val listed = withText.mapTo(HashSet()) { it.fileHash }
                    // One file per content (the lowest id), as the targets query picks them.
                    val noText = all
                        .filter { it.fileHash != null }
                        .filter { it.error == null && it.fileHash!! !in listed && it.size > 0 && it.detectedType != FileType.EMPTY }
                        .groupBy { it.fileHash!! }
                        .map { (_, copies) -> copies.minBy { it.id } }
                        .filter { couldRead(it.detectedType ?: FileType.UNKNOWN, it.extension) }
                        .map { ClassificationTarget(it.fileHash!!, it.relPath, it.detectedType) }
                    val documents = (withText + noText).sortedBy { it.relPath }.mapNotNull { t -> byPath[t.relPath]?.let { t to it } }
                    Targets(documents, idsBySha, noText.mapTo(HashSet()) { it.fileHash })
                }
            }
        val stored = classifications.observe(id).map { all -> all.associateBy { it.fileHash } }
        return combine(folder, targets, stored, leftOutStore.observe(id)) { f, t, s, out -> f?.let { ClassificationFolder(it, t.documents, s, t.idsBySha, out, t.noText) } }
    }

    /** What the quick look shows of a PDF or image besides the list: see the flows of the same names. */
    private class PdfView(
        val pdf: Loaded<List<PdfPage>?>?,
        val images: QuickLookPages.Rendered,
        val pages: Pair<FileHash?, Map<Int, PdfPage>>,
        val image: Loaded<PdfPage?>?,
    )

    private data class PreviewKey(val fileHash: FileHash, val root: String, val relPath: String, val type: FileType)

    /** [value] read for the document with [fileHash]; a newer selection may not have its own yet. */
    private class Loaded<T>(val fileHash: FileHash, val value: T)

}
/** The thumbnail only needs the first lines. */
private const val THUMBNAIL_TEXT_LIMIT = 2_000
