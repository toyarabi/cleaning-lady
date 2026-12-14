package cleaninglady.feature.cleaning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cleaninglady.core.designsystem.component.QuickLookContent
import cleaninglady.core.designsystem.component.QuickLookLine
import cleaninglady.core.designsystem.component.QuickLookPage
import cleaninglady.core.designsystem.component.QuickLookPages
import cleaninglady.core.designsystem.format.TimeLabels
import cleaninglady.core.designsystem.state.WhileOnScreen
import cleaninglady.core.designsystem.state.WhileUsed
import cleaninglady.core.filesystem.FileOpener
import cleaninglady.core.filesystem.FilePreview
import cleaninglady.core.filesystem.FilePreviewer
import cleaninglady.core.filesystem.PdfPages
import cleaninglady.core.model.ClassificationRepository
import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.SortChoiceRepository
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.sorting.ItemOutcome
import cleaninglady.core.sorting.Outcome
import cleaninglady.core.sorting.SortPlan
import cleaninglady.core.sorting.SortResult
import cleaninglady.core.sorting.SortRunner
import cleaninglady.core.sorting.SortService
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.decodeToImageBitmap

private val log = KotlinLogging.logger {}

/**
 * The Cleaning screen: a preview of what filing would do (from the database, updated as documents
 * are confirmed or the folder rescanned), the dry run that also reads the destination, and Move /
 * Copy on the [SortService], limited to the checked document types.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class CleaningViewModel(
    private val files: FileRepository,
    private val classifications: ClassificationRepository,
    private val service: SortRunner,
    private val choices: SortChoiceRepository,
    private val selection: FolderSelection,
    settings: StateFlow<ClassificationSettings>,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
    /** How a stored absolute path is shown, e.g. with the home folder as `~`. */
    private val displayPath: (String) -> String,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    /** Checks the destination on its own when a folder's plan has files; off in tests that look at the plain preview. */
    autoDryRun: Boolean = true,
    /** Read a file for the Space preview. */
    private val previewer: FilePreviewer,
    private val pdfPages: PdfPages,
    /** "Open" on a skipped file. */
    private val opener: FileOpener,
) : ViewModel() {

    private val labels = TimeLabels(timeZone)
    private val states = CleaningStates(displayPath)
    private val ui = MutableStateFlow(CleaningUi())
    private var job: Job? = null

    private val _effects = Channel<CleaningEffect>(Channel.BUFFERED)
    val effects: Flow<CleaningEffect> = _effects.receiveAsFlow()

    /** The plan without reading the destination, redone when documents, files or rules change. Runs on every screen: the tab's badge ([readyCount]) comes from it. */
    private val preview: StateFlow<SortPlan?> = selection.selectedId.flatMapLatest { id ->
        if (id == null) {
            flowOf(null)
        } else {
            combine(classifications.observe(id), files.observeSummary(id), settings) { _, _, _ -> id }
                .debounce(150)
                .mapLatest { service.plan(it, checkDestination = false) }
                .flowOn(ioDispatcher)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Contents of the selected folder the user moves to the new location instead of keeping the archived copy. */
    private val useNew: StateFlow<Set<FileHash>> = selection.selectedId.flatMapLatest { id ->
        if (id == null) flowOf(emptySet()) else choices.observeUseNew(id)
    }.stateIn(viewModelScope, WhileUsed, emptySet())

    /** The file the preview shows while it is open: the focused row's. */
    private val quickLookTarget: Flow<QuickLookTarget?> = combine(ui.map { it.quickLook to it.focus }.distinctUntilChanged(), preview) { (open, focus), plan ->
        if (!open || plan == null) return@combine null
        plan.items.firstOrNull { it.file.relPath == focus }?.let { QuickLookTarget(plan.folderPath, it.file.relPath, it.file.detectedType ?: FileType.UNKNOWN) }
    }.distinctUntilChanged()

    /** The preview's content, read once per file while it is open; a PDF's pages come without their images. */
    private val quickLookContent: StateFlow<Pair<QuickLookTarget, QuickLookContent>?> = quickLookTarget.transformLatest { target ->
        if (target == null) {
            emit(null)
        } else {
            emit(target to QuickLookContent.Loading)
            emit(target to withContext(ioDispatcher) { readForQuickLook(target) })
        }
    }.stateIn(viewModelScope, WhileUsed, null)

    /** The rendered PDF pages of one file (its path), as the UI asked for them. */
    /** At most QuickLookPages.MAX_PAGES (bug: this screen's own copy kept every page, about 11 MB each). */
    private val pageImages = QuickLookPages(viewModelScope, ioDispatcher)

    private val quickLookData = combine(quickLookContent, pageImages.pages) { content, images -> QuickLookData(content, images) }

    /**
     * Without a dry run the list says "will copy" for everything: the destination isn't read, so existing copies and
     * saved choices don't show. Does one whenever the plan has files and no dry run fits it, while
     * the screen is shown: a hidden one doesn't read the archive on every change, e.g. each batch a scan saves.
     */
    private val autoDryRuns: Flow<Nothing> = flow {
        preview.filterNotNull().collect { plan ->
            val fits = ui.value.dry?.basis == key(plan)
            if (plan.problem == null && plan.items.isNotEmpty() && !fits && job?.isActive != true) dryRun()
        }
    }

    private val screen = combine(preview, ui, useNew, settings.map { it.mode }, quickLookData) { plan, ui, useNew, mode, ql -> states.toState(plan, ui, useNew, mode, ql) }
        .flowOn(ioDispatcher)

    val state: StateFlow<CleaningState> = (if (autoDryRun) merge(screen, autoDryRuns) else screen)
        .stateIn(viewModelScope, WhileOnScreen, CleaningState())

    /** Files ready to file, for the tab's badge on every screen: without building [state]. */
    val readyCount: StateFlow<Int> = combine(preview, ui) { plan, ui -> states.readyCount(plan, ui) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    init {
        // What belongs to the folder on screen goes with it; the type checkboxes and each folder's last run stay.
        viewModelScope.launch {
            selection.selectedId.drop(1).collect {
                ui.update { u -> u.copy(dry = null, open = null, focus = null, pending = null, quickLook = false, problem = null, filter = CleaningFilter.ALL) }
            }
        }
    }

    fun onAction(action: CleaningAction) {
        when (action) {
            is CleaningAction.ToggleType -> ui.update {
                it.copy(checked = if (action.type in it.checked) it.checked - action.type else it.checked + action.type, filter = CleaningFilter.ALL)
            }
            CleaningAction.ToggleAll -> ui.update {
                val all = it.checked.size == DocumentType.entries.size && it.others
                it.copy(checked = if (all) emptySet() else DocumentType.entries.toSet(), others = !all, filter = CleaningFilter.ALL)
            }
            CleaningAction.ToggleOthers -> ui.update { it.copy(others = !it.others, filter = CleaningFilter.ALL) }
            is CleaningAction.SetFilter -> ui.update { it.copy(filter = action.filter) }
            is CleaningAction.ToggleResolve -> ui.update { it.copy(open = if (it.open == action.key) null else action.key, focus = action.key, pending = null) }
            is CleaningAction.Focus -> ui.update { it.copy(focus = action.key, open = it.open.takeIf { o -> o == action.key }, pending = null) }
            is CleaningAction.Preview -> {
                ui.update { it.copy(focus = action.key, pending = null) }
                openQuickLook()
            }
            is CleaningAction.Open -> openFile(action.key)
            CleaningAction.ToggleQuickLook -> if (ui.value.quickLook) closeQuickLook() else openQuickLook()
            CleaningAction.CloseQuickLook -> closeQuickLook()
            is CleaningAction.ShowQuickLookPage -> renderPage(action.index)
            is CleaningAction.MoveFocus -> moveFocus(action.by)
            is CleaningAction.PickWithArrow -> pickWithArrow(action.useNew)
            CleaningAction.ConfirmFocus -> confirmFocus()
            is CleaningAction.Choose -> choose(action.key, action.useNew)
            CleaningAction.DryRun -> dryRun()
            CleaningAction.Run -> run()
            CleaningAction.Stop -> job?.cancel()
            CleaningAction.Undo -> undo()
            is CleaningAction.Review -> _effects.trySend(CleaningEffect.Review(action.fileHash))
            CleaningAction.OpenSettings -> _effects.trySend(CleaningEffect.OpenSettings)
        }
    }

    private fun openFile(key: String) {
        val root = preview.value?.folderPath ?: return
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { opener.open(root, key) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn(e) { "CLEANING: can't open $key" }
                ui.update { it.copy(problem = "Can't open ${key.substringAfterLast('/')}: ${e.message ?: "no app for it"}") }
            }
        }
    }

    private fun openQuickLook() {
        if (ui.value.focus == null) moveFocus(1)
        if (ui.value.focus != null) ui.update { it.copy(quickLook = true) }
    }

    private fun closeQuickLook() {
        ui.update { it.copy(quickLook = false) }
        pageImages.clear()
    }

    /** Renders page [index] of the focused PDF for the preview, unless it is rendered or rendering. */
    private fun renderPage(index: Int) {
        val relPath = ui.value.focus ?: return
        val root = preview.value?.folderPath ?: return
        val pages = pdfPages
        pageImages.render(relPath, index, render = { pages.render(root, relPath, index, QuickLookPages.WIDTH_PX) }, onError = { e ->
            log.warn(e) { "Quick look: page ${index + 1} of $relPath failed" }
        })
    }

    /** Blocking. A PDF shows its pages, an image itself, a text file its start; anything else "No preview available". */
    private suspend fun readForQuickLook(target: QuickLookTarget): QuickLookContent = try {
        if (target.type == FileType.PDF) {
            val pages = pdfPages.read(target.root, target.relPath)
            if (pages.isEmpty()) QuickLookContent.None
            else QuickLookContent.Pdf(pages.map { QuickLookPage(it.width / it.height.coerceAtLeast(1f), null, marks = emptyList()) })
        } else {
            when (val preview = previewer.preview(target.root, target.relPath, target.type)) {
                is FilePreview.Image -> QuickLookContent.Image(preview.encoded.decodeToImageBitmap())
                is FilePreview.Page -> QuickLookContent.Image(preview.png.decodeToImageBitmap())
                is FilePreview.Text -> QuickLookContent.Page(preview.text.split('\n').map { QuickLookLine(it) }, truncated = preview.truncated)
                else -> QuickLookContent.None
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn(e) { "Quick look: can't read ${target.relPath}" }
        QuickLookContent.None
    }

    private fun moveFocus(by: Int) {
        val rows = state.value.rows.filter { it.focusable }
        if (rows.isEmpty()) return
        val at = rows.indexOfFirst { it.key == ui.value.focus }
        val next = rows[(if (at < 0) (if (by > 0) 0 else rows.lastIndex) else at + by).coerceIn(0, rows.lastIndex)]
        // A row with a choice opens as it gets the focus; the others close the one that was open.
        ui.update { it.copy(focus = next.key, open = next.key.takeIf { next.resolve != null }, pending = null) }
    }

    private fun pickWithArrow(useNew: Boolean) {
        val row = state.value.rows.firstOrNull { it.key == ui.value.focus } ?: return
        // Open per [ui], not row.resolve.open: the state catches up one dispatch later (↓ onto a choice, then →).
        val resolve = row.resolve?.takeIf { ui.value.open == row.key } ?: return
        if (useNew && resolve.blocked != null) return
        ui.update { it.copy(pending = useNew) }
    }

    private fun confirmFocus() {
        val key = ui.value.focus ?: return
        val pending = ui.value.pending
        if (pending != null && ui.value.open == key && state.value.rows.firstOrNull { it.key == key }?.resolve != null) choose(key, pending)
        ui.update { it.copy(pending = null) }
        moveFocus(1)
    }

    private fun choose(key: String, useNew: Boolean) {
        val plan = ui.value.dry?.plan ?: return
        val fileHash = plan.items.firstOrNull { it.file.relPath == key }?.fileHash ?: return
        log.info { "CLEANING: $key: ${if (useNew) "use new location" else "keep archived"}" }
        viewModelScope.launch(ioDispatcher) { choices.setUseNew(plan.folderId, fileHash, useNew) }
    }

    private fun dryRun() {
        val id = selection.selectedId.value ?: return
        val basis = preview.value?.let(::key) ?: return
        if (job?.isActive == true) return
        ui.update { it.copy(busy = CleaningBusy.Checking, problem = null, filter = CleaningFilter.ALL) }
        job = viewModelScope.launch {
            try {
                val plan = service.plan(id)
                ui.update { it.copy(dry = Dry(plan, basis, labels.atShort(clock(), clock())), problem = plan.problem?.label) }
            } finally {
                ui.update { it.copy(busy = null) }
            }
        }
    }

    private fun run() {
        val id = selection.selectedId.value ?: return
        if (job?.isActive == true) return
        val current = ui.value
        val done = current.lastRuns[id]
        job = viewModelScope.launch {
            ui.update { it.copy(busy = CleaningBusy.Checking, problem = null) }
            // What the user reviewed, if the dry run still fits; otherwise a fresh one, never the preview.
            val fresh = try {
                current.dry?.takeIf { d -> preview.value?.let(::key) == d.basis }?.plan ?: service.plan(id)
            } finally {
                // Also when Stop or a failure ends it: "checking" must not stay on.
                ui.update { it.copy(busy = null) }
            }
            if (fresh.problem != null) {
                ui.update { it.copy(problem = fresh.problem!!.label) }
                return@launch
            }
            val plan = fresh.only(current.checked, current.others).let { p ->
                // Only what the last run really did is left out: a file it held (Unchanged), skipped or put back
                // is tried again (a bug: a file held in one run, then confirmed, was never copied).
                p.copy(items = p.items.filter { done?.of(it)?.outcome?.let(::handled) != true }, useNewLocation = useNew.value)
            }
            val outcomes = ArrayList<ItemOutcome>()
            ui.update { it.copy(busy = CleaningBusy.Filing(RunProgress(0, plan.items.size, plan.items.firstOrNull()?.file?.name, plan.mode)), filter = CleaningFilter.ALL) }
            try {
                val result = service.apply(plan) { outcome, n, total ->
                    outcomes += outcome
                    ui.update { it.copy(busy = CleaningBusy.Filing(RunProgress(n, total, outcome.item.file.name, plan.mode))) }
                }
                if (result is SortResult.Busy) ui.update { it.copy(problem = "A scan or another job is running. Try again when it has finished.") }
            } finally {
                log.info { "CLEANING: ${outcomes.size} of ${plan.items.size} item(s) handled" }
                // A choice carried out is done with; one not carried out (skipped, stopped) stays.
                outcomes.filter { it.outcome is Outcome.Replaced }.map { it.item.fileHash }.takeIf { it.isNotEmpty() }?.let { done ->
                    viewModelScope.launch(ioDispatcher) { choices.forget(plan.folderId, done) }
                }
                ui.update { u ->
                    // Kept per folder: a run here says nothing about a file at the same path in another folder, and Undo
                    // puts files back into the folder of the plan they were filed with.
                    val before = u.lastRuns[plan.folderId]
                    val merged = (before?.outcomes.orEmpty().filter { o -> outcomes.none { it.item.file.relPath == o.item.file.relPath } } + outcomes)
                    val lastRuns = if (merged.isEmpty()) u.lastRuns else u.lastRuns + (plan.folderId to LastRun(plan, merged))
                    u.copy(busy = null, dry = null, open = null, lastRuns = lastRuns)
                }
            }
        }
    }

    private fun undo() {
        val id = selection.selectedId.value ?: return
        val last = ui.value.lastRuns[id] ?: return
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            when (val result = service.undo(last.plan, last.outcomes)) {
                SortResult.Busy -> ui.update { it.copy(problem = "A scan or another job is running. Try again when it has finished.") }
                is SortResult.Done -> {
                    val back = result.outcomes.filter { it.outcome is Outcome.MovedBack }.associateBy { it.item.file.relPath }
                    val notBack = result.outcomes.filter { it.outcome !is Outcome.MovedBack }
                    ui.update { u ->
                        u.copy(
                            lastRuns = u.lastRuns + (id to LastRun(last.plan, last.outcomes.map { back[it.item.file.relPath] ?: it })),
                            problem = notBack.firstOrNull()?.let { "${files(notBack.size)} couldn't be put back: ${reason(it.outcome)}" },
                        )
                    }
                }
            }
        }
    }

}
