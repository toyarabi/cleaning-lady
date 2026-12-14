package cleaninglady.feature.extraction

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cleaninglady.core.designsystem.component.QuickLookPages
import cleaninglady.core.designsystem.component.Thumbnail
import cleaninglady.core.designsystem.component.clicked
import cleaninglady.core.designsystem.format.TimeLabels
import cleaninglady.core.designsystem.state.RELOAD_AT_MOST_EVERY_MS
import cleaninglady.core.designsystem.state.WhileOnScreen
import cleaninglady.core.designsystem.state.WhileUsed
import cleaninglady.core.designsystem.state.atMostEvery
import cleaninglady.core.extraction.ExtractionService
import cleaninglady.core.filesystem.FileOpener
import cleaninglady.core.filesystem.FilePreview
import cleaninglady.core.filesystem.FilePreviewer
import cleaninglady.core.filesystem.FileProblem
import cleaninglady.core.filesystem.PdfPage
import cleaninglady.core.filesystem.PdfPages
import cleaninglady.core.filesystem.fileProblem
import cleaninglady.core.model.CheckAction
import cleaninglady.core.model.CheckedRows
import cleaninglady.core.model.ExtractionProgress
import cleaninglady.core.model.ExtractionRepository
import cleaninglady.core.model.ExtractionRunner
import cleaninglady.core.model.ExtractionStatus
import cleaninglady.core.model.FileChecks
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FileType
import cleaninglady.core.model.Folder
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.JobState
import cleaninglady.core.model.LeftOutRepository
import cleaninglady.core.model.ScannedFile
import cleaninglady.core.model.value.FileHash
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.decodeToImageBitmap

private val log = KotlinLogging.logger {}

/**
 * The selected folder's files with what content extraction read from them. Extraction only runs
 * when asked here, and only for the types some extractor of the app-wide [ExtractionService] reads.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ExtractionViewModel(
    private val folders: FolderRepository,
    private val files: FileRepository,
    private val extractions: ExtractionRepository,
    private val extraction: ExtractionRunner,
    private val previewer: FilePreviewer,
    private val pdfPages: PdfPages,
    private val opener: FileOpener,
    private val selection: FolderSelection,
    private val ioDispatcher: CoroutineDispatcher,
    /** How a stored absolute path is shown, e.g. with the home folder as `~`. */
    private val displayPath: (String) -> String,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    /** The files checked on this screen and on Classification. */
    private val checks: FileChecks,
    /** Contents left out of every step. */
    private val leftOutStore: LeftOutRepository,
) : ViewModel() {

    private val labels = TimeLabels(timeZone)
    private val states = ExtractionStates(extraction, displayPath, labels)
    private val ui = MutableStateFlow(ExtractionUi())

    private val folderData: StateFlow<ExtractionFolder?> = selection.selectedId.flatMapLatest { id ->
        if (id == null) flowOf(null) else observeFolder(id)
    }.stateIn(viewModelScope, WhileUsed, null)

    private val progress: Flow<ExtractionProgress?> = extraction.state.map { (it as? JobState.Running)?.progress }.distinctUntilChanged()

    /** The run in progress or the last one, for why files were skipped. */
    private val lastRun: Flow<ExtractionProgress?> = extraction.state.map {
        when (it) {
            is JobState.Running -> it.progress
            is JobState.Completed -> it.result
            is JobState.Cancelled -> it.progress
            else -> null
        }
    }.distinctUntilChanged()

    /** The file the detail panel shows, with what is stored for it. */
    private val selected: Flow<Selected?> = combine(folderData, ui) { data, ui ->
        data?.let { d ->
            val file = d.pick(ui.filter, ui.selectedId, ui.sort) ?: return@let null
            Selected(d.folder, file, d.stored(file))
        }
    }.distinctUntilChanged()

    private val preview: StateFlow<Loaded<Thumbnail>?> = selected
        .map { it?.let { s -> PreviewKey(s.folder.path, s.file.id, s.file.relPath, s.file.detectedType ?: FileType.UNKNOWN, s.file.fileHash) } }
        .distinctUntilChanged()
        .transformLatest { key ->
            if (key == null) {
                emit(null)
            } else {
                emit(Loaded<Thumbnail>(key.fileId, Thumbnail.Loading))
                emit(Loaded(key.fileId, withContext(ioDispatcher) { loadPreview(key) }))
            }
        }.stateIn(viewModelScope, WhileUsed, null)

    /** Read again whenever what is stored for the file changes, e.g. after a re-run. */
    private val text: StateFlow<Loaded<DetailText>?> = selected
        .map { s -> s?.stored?.takeIf { it.error == null && it.chars > 0 }?.let { TextKey(s.file.id, it) } }
        .distinctUntilChanged()
        .transformLatest { key ->
            if (key == null) {
                emit(null)
            } else {
                emit(Loaded<DetailText>(key.fileId, DetailText.Loading))
                emit(Loaded(key.fileId, withContext(ioDispatcher) { loadText(key.status) }))
            }
        }.stateIn(viewModelScope, WhileUsed, null)

    /** The quick look's PDF pages: read once per file while the quick look is open. Null inside: unreadable. */
    private val quickLookPdf: StateFlow<Loaded<List<PdfPage>?>?> = combine(selected, ui.map { it.quickLook }.distinctUntilChanged()) { s, open ->
        s?.takeIf { open && it.file.type == FileType.PDF }?.let { PreviewKey(it.folder.path, it.file.id, it.file.relPath, it.file.type, it.file.fileHash) }
    }
        .distinctUntilChanged()
        .transformLatest { key ->
            if (key == null) emit(null) else emit(Loaded(key.fileId, withContext(ioDispatcher) { readPdf(key) }))
        }.stateIn(viewModelScope, WhileUsed, null)

    /** The quick look's rendered PDF pages, of one file; the UI asks for a page as it comes into view. */
    private val pageImages = QuickLookPages(viewModelScope, ioDispatcher)

    /** Pages being rendered: (file id, page index). Touched on the main thread only. */

    private val details = combine(preview, text, quickLookPdf, pageImages.pages) { p, t, pdf, images -> Details(p, t, pdf, images) }

    /** The folder again whenever the extractors turned on in Settings change. */
    private val folderAndSettings = combine(folderData, extraction.settings) { data, _ -> data }

    private val checked: Flow<Set<Long>> = selection.selectedId.flatMapLatest { id ->
        if (id == null) flowOf(emptySet()) else checks.observe(id)
    }

    private val folderAndChecks = combine(folderAndSettings, checked) { data, checked -> data to checked }

    val state: StateFlow<ExtractionState> = combine(folderAndChecks, progress, lastRun, ui, details) { (data, checked), progress, lastRun, ui, details ->
        data?.let { with(states) { it.toState(progress, lastRun, ui, details, checked) } } ?: ExtractionState()
    }.flowOn(ioDispatcher).stateIn(viewModelScope, WhileOnScreen, ExtractionState())

    init {
        // Another folder starts from the defaults.
        viewModelScope.launch { selection.selectedId.collect { ui.value = ExtractionUi() } }
    }

    fun onAction(action: ExtractionAction) {
        log.info { "Extraction: $action" }
        when (action) {
            is ExtractionAction.Open -> ui.update { it.copy(filter = action.filter, selectedId = action.fileId ?: it.selectedId) }
            is ExtractionAction.SelectFile -> ui.update { it.copy(selectedId = action.fileId) }
            is ExtractionAction.SortBy -> ui.update { it.copy(sort = it.sort.clicked(action.column)) }
            ExtractionAction.SelectPrevious -> moveSelection(-1)
            ExtractionAction.SelectNext -> moveSelection(1)
            is ExtractionAction.Extract -> extractFile(action.fileId, again = false)
            is ExtractionAction.ExtractAgain -> extractFile(action.fileId, again = true)
            ExtractionAction.ExtractAll -> extractFiltered(again = false)
            ExtractionAction.ExtractAllAgain -> extractFiltered(again = true)
            ExtractionAction.Stop -> extraction.cancel()
            is ExtractionAction.ToggleLeftOut -> toggleLeftOut(action.fileId)
            ExtractionAction.LeaveOutChecked -> leaveOutChecked()
            is ExtractionAction.Check -> check(action.action)
            ExtractionAction.OpenFile -> handOver("open") { root, rel -> opener.open(root, rel) }
            ExtractionAction.ShowInFolder -> handOver("show in folder") { root, rel -> opener.reveal(root, rel) }
            // Opens on the file itself, where it can be shown.
            ExtractionAction.ToggleQuickLook -> if (ui.value.quickLook) closeQuickLook() else ui.update { it.copy(quickLook = selectedRow() != null, quickLookText = false) }
            ExtractionAction.CloseQuickLook -> closeQuickLook()
            ExtractionAction.ToggleQuickLookText -> ui.update { it.copy(quickLookText = !it.quickLookText) }
            is ExtractionAction.ShowQuickLookPage -> renderPage(action.index)
        }
    }

    private fun closeQuickLook() {
        ui.update { it.copy(quickLook = false) }
        pageImages.clear()
    }

    /** Renders the selected PDF's page [index] for the quick look, unless it is rendered or rendering. */
    private fun renderPage(index: Int) {
        val row = selectedRow() ?: return
        val root = folderData.value?.folder?.path ?: return
        if (row.type != FileType.PDF) return
        pageImages.render(row.id.toString(), index, render = { pdfPages.render(root, row.relPath, index, QuickLookPages.WIDTH_PX) }, onError = { e ->
            log.warn(e) { "Quick look: page ${index + 1} of ${row.relPath} failed" }
        })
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

    private fun extractFile(fileId: Long, again: Boolean) {
        val data = folderData.value ?: return
        val file = data.files.find { it.id == fileId } ?: return
        if (!extraction.supports(file.type, file.extension)) return
        ui.update { it.copy(selectedId = fileId) }
        viewModelScope.launch { extraction.request(data.folder.id, file.fileHash?.let { setOf(it) }, again) }
    }

    /** The rows the filter shows that can be checked: not the left-out ones. */
    private fun checkable(): List<ContentRow> = state.value.rows.filter { !it.leftOut }

    /** Leaves [fileId]'s content out of every step, or takes it back in; a file left out is unchecked. */
    private fun toggleLeftOut(fileId: Long) {
        val data = folderData.value ?: return
        val sha = data.files.find { it.id == fileId }?.fileHash ?: return
        val out = sha !in data.leftOut
        setLeftOut(data, setOf(sha), out)
    }

    /** Leaves out every checked file. */
    private fun leaveOutChecked() {
        val data = folderData.value ?: return
        val checked = checks.ids(data.folder.id)
        val shas = data.files.filter { it.id in checked }.mapNotNullTo(LinkedHashSet()) { it.fileHash }
        if (shas.isNotEmpty()) setLeftOut(data, shas, true)
    }

    private fun setLeftOut(data: ExtractionFolder, shas: Set<FileHash>, out: Boolean) {
        log.info { "${if (out) "Leave out" else "Include again"} ${shas.size} content(s)" }
        if (out) {
            val ids = data.files.filter { it.fileHash in shas }.mapTo(HashSet()) { it.id }
            checks.update(data.folder.id) { it - ids }
        }
        viewModelScope.launch { withContext(ioDispatcher) { leftOutStore.set(data.folder.id, shas, out) } }
    }

    /** A check action on the files the filter shows. */
    private fun check(action: CheckAction<Long>) {
        val folderId = folderData.value?.folder?.id ?: return
        val outcome = CheckedRows(state.value.rows.map { it.id }, checkable().mapTo(HashSet()) { it.id }, ::setOf)
            .apply(action, selected = selectedRow()?.id, anchor = ui.value.anchorId) { idsFor(it, checkable()) } ?: return
        checks.update(folderId, outcome.change)
        ui.update { it.copy(anchorId = outcome.anchor ?: it.anchorId, selectedId = outcome.select ?: it.selectedId) }
    }

    /**
     * The checked files when there are any (also those the filter hides), otherwise the files the
     * filter shows. Without [again] only those without a result (the service skips the rest).
     */
    private fun extractFiltered(again: Boolean) {
        val data = folderData.value ?: return
        val filter = ui.value.filter
        val checked = checks.ids(data.folder.id)
        val scope = if (checked.isEmpty()) data.files.filter { passes(it, filter, data.leftOut) } else data.files.filter { it.id in checked }
        val hashes = scope.filter { it.fileHash !in data.leftOut && extraction.supports(it.type, it.extension) }.mapNotNullTo(HashSet()) { it.fileHash }
        if (hashes.isEmpty()) return
        log.info { "Extract ${if (again) "again " else ""}${hashes.size} content(s) " + if (checked.isEmpty()) "shown by $filter" else "checked" }
        viewModelScope.launch { extraction.request(data.folder.id, hashes, again) }
    }

    /**
     * The selected row, from [ui] rather than [state]: [state] catches up one dispatch later, so ↓ ↓
     * moved one row and Open right after ↓ opened the file before it.
     */
    private fun selectedRow(rows: List<ContentRow> = state.value.rows): ContentRow? {
        val u = ui.value
        val id = folderData.value?.pick(u.filter, u.selectedId, u.sort)?.id ?: return null
        return rows.find { it.id == id }
    }

    private fun moveSelection(by: Int) {
        val rows = state.value.rows
        val current = rows.indexOfFirst { it.id == selectedRow(rows)?.id }
        if (current < 0) return
        val next = rows[(current + by).coerceIn(0, rows.lastIndex)]
        ui.update { it.copy(selectedId = next.id) }
    }

    /** Opens or reveals the selected file; a failure is shown under the buttons. */
    private fun handOver(what: String, act: (root: String, relPath: String) -> Unit) {
        val row = selectedRow() ?: return
        val root = folderData.value?.folder?.path ?: return
        viewModelScope.launch {
            val error = withContext(ioDispatcher) {
                try {
                    act(root, row.relPath)
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.warn(e) { "Could not $what ${row.relPath}" }
                    handOverError(e)
                }
            }
            ui.update { it.copy(openError = error?.let { row.id to it }) }
        }
    }

    private fun observeFolder(id: Long): Flow<ExtractionFolder?> {
        val folder = folders.observeAll().map { all -> all.find { it.id == id } }.distinctUntilChanged()
        // The summary query re-emits whenever the file table changes, i.e. per saved batch of a scan.
        val list = files.observeSummary(id).atMostEvery(RELOAD_AT_MOST_EVERY_MS).mapLatest {
            withContext(ioDispatcher) { files.files(id).filter { it.error == null && it.fileHash != null && it.detectedType != null } }
        }
        val stored = extractions.observeStatuses(id).map { all -> all.associateBy { it.fileHash to it.method } }
        return combine(folder, list, stored, leftOutStore.observe(id)) { f, l, s, out -> f?.let { states.FolderData(it, l, s, out) } }
    }

    private suspend fun loadPreview(key: PreviewKey): Thumbnail = try {
        when (val preview = previewer.preview(key.root, key.relPath, key.type)) {
            is FilePreview.Image -> Thumbnail.Image(preview.encoded.decodeToImageBitmap())
            is FilePreview.Page -> Thumbnail.Page(preview.png.decodeToImageBitmap())
            is FilePreview.Text -> Thumbnail.Text(preview.text.take(PREVIEW_TEXT_LIMIT))
            is FilePreview.Unsupported -> Thumbnail.None
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn(e) { "Preview failed: ${key.relPath}" }
        Thumbnail.None
    }

    /** Blocking. */
    private fun loadText(status: ExtractionStatus): DetailText = try {
        val stored = extractions.find(status.fileHash, status.method)
        if (stored == null) {
            DetailText.Failed("The text is no longer stored")
        } else {
            DetailText.Loaded(
                text = stored.text.take(TEXT_DISPLAY_LIMIT),
                fullText = stored.text,
                method = status.method,
                truncated = stored.truncated,
                cutForDisplay = stored.text.length > TEXT_DISPLAY_LIMIT,
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn(e) { "Reading the extracted text failed: ${status.fileHash}" }
        DetailText.Failed("Couldn’t read the stored text")
    }

    private data class Selected(val folder: Folder, val file: ScannedFile, val stored: ExtractionStatus?)

    /** [fileHash] is part of it so a file changed by a rescan is read again. */
    private data class PreviewKey(val root: String, val fileId: Long, val relPath: String, val type: FileType, val fileHash: FileHash?)

    private data class TextKey(val fileId: Long, val status: ExtractionStatus)

}


/** Longer texts are shown up to here: a Compose text of megabytes is slow to lay out. */
private const val TEXT_DISPLAY_LIMIT = 100_000

/** The detail panel's small preview only needs the first lines. */
private const val PREVIEW_TEXT_LIMIT = 2_000



private fun handOverError(e: Exception): String = when (e.fileProblem()) {
    FileProblem.MISSING -> "The file is no longer there"
    FileProblem.PERMISSION_DENIED -> "Permission denied"
    FileProblem.OTHER -> "The system couldn’t open it"
}
