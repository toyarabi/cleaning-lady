package cleaninglady.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cleaninglady.core.designsystem.format.TimeLabels
import cleaninglady.core.designsystem.state.RELOAD_AT_MOST_EVERY_MS
import cleaninglady.core.designsystem.state.WhileOnScreen
import cleaninglady.core.designsystem.state.atMostEvery
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.Folder
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.FolderSummary
import cleaninglady.core.model.JobState
import cleaninglady.core.model.Scan
import cleaninglady.core.model.ScanOptions as FolderScanOptions
import cleaninglady.core.model.ScanRepository
import cleaninglady.core.model.ScanRunner
import cleaninglady.core.model.ScanStatus
import cleaninglady.core.model.folderName
import cleaninglady.core.scanning.ScanService
import cleaninglady.core.scanning.unreadableReason
import io.github.oshai.kotlinlogging.KotlinLogging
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone

private val log = KotlinLogging.logger {}

/**
 * Folders, their latest scan and what needs attention, read from the database. Scans run in the
 * app-wide [ScanService]; this screen only starts them and watches.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(
    private val folders: FolderRepository,
    private val scans: ScanRepository,
    private val files: FileRepository,
    private val scanner: ScanRunner,
    private val selection: FolderSelection,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
    /** How a stored absolute path is shown, e.g. with the home folder as `~`. */
    private val displayPath: (String) -> String,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
) : ViewModel() {

    private val labels = TimeLabels(timeZone)

    /** Options for the next folder added. A selected folder has its own, stored with it. */
    private val defaultOptions = MutableStateFlow(FolderScanOptions())

    private val _effects = Channel<DashboardEffect>(Channel.BUFFERED)
    val effects: Flow<DashboardEffect> = _effects.receiveAsFlow()

    /** Changes when a scan starts or ends, not on every file. */
    private val scanLifecycle = scanner.state.map { it::class to (it as? JobState.Running)?.progress?.scanId }.distinctUntilChanged()

    private val selected: Flow<FolderData?> = selection.selectedId.flatMapLatest { id ->
        if (id == null) flowOf(null) else observeFolder(id)
    }

    private val recent: Flow<List<Pair<Folder, Long>>> =
        combine(folders.observeAll(), scanLifecycle) { all, _ -> all }.mapLatest { all ->
            withContext(ioDispatcher) {
                all.map { it to (scans.latest(it.id)?.startedAt ?: it.addedAt) }
            }.sortedByDescending { it.second }.take(RECENT_LIMIT)
        }

    val state: StateFlow<DashboardState> = combine(selected, recent, defaultOptions) { selected, recent, defaults ->
        val now = clock()
        DashboardState(
            folder = selected?.toUi(now),
            scanOptions = (selected?.folder?.options ?: defaults).toUi(),
            recentFolders = recent.map { (folder, lastUsed) ->
                RecentFolder(folder.id, displayPath(folder.path), labels.day(lastUsed, now))
            },
        )
    }.stateIn(viewModelScope, WhileOnScreen, DashboardState())

    /** The selected folder's path as shown, for the top bar on every screen: cheaper than [state]. */
    val folderPath: StateFlow<String?> = selection.selectedId.flatMapLatest { id ->
        if (id == null) flowOf(null) else folders.observeAll().map { all -> all.find { it.id == id }?.path?.let(displayPath) }
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun onAction(action: DashboardAction) {
        log.info { "Dashboard: $action" }
        when (action) {
            DashboardAction.ChooseFolder -> _effects.trySend(DashboardEffect.PickFolder)
            is DashboardAction.FolderPicked -> viewModelScope.launch {
                val folder = withContext(ioDispatcher) { folders.add(action.path, defaultOptions.value, clock()) }
                log.info { "Folder #${folder.id} selected: ${folder.path} (${folder.options})" }
                selection.select(folder.id)
            }
            DashboardAction.ChangeFolder -> selection.select(null)
            is DashboardAction.SelectRecentFolder -> selection.select(action.id)
            DashboardAction.ScanNow -> selection.selectedId.value?.let { id ->
                viewModelScope.launch {
                    // Also when a scan is already running: the scanner screen shows it.
                    scanner.start(id)
                    _effects.send(DashboardEffect.ShowScanner())
                }
            }
            DashboardAction.ToggleIncludeSubfolders -> updateOptions { it.copy(includeSubfolders = !it.includeSubfolders) }
            DashboardAction.ToggleSkipHiddenFiles -> updateOptions { it.copy(includeHidden = !it.includeHidden) }
            is DashboardAction.ReviewAttention -> when (action.item) {
                is AttentionItem.Duplicates -> _effects.trySend(DashboardEffect.ShowScanner(duplicates = true))
                is AttentionItem.Unreadable -> _effects.trySend(DashboardEffect.ShowScanner(unreadable = true))
                is AttentionItem.ExtensionMismatches -> _effects.trySend(DashboardEffect.ShowMismatches)
            }
        }
    }

    private fun updateOptions(change: (FolderScanOptions) -> FolderScanOptions) {
        // The selection, not the screen's state: that may not have loaded the folder yet.
        val folderId = selection.selectedId.value
        if (folderId == null) {
            val options = defaultOptions.updateAndGet(change)
            log.info { "Scan options for the next folder: $options" }
        } else {
            // From the stored options, not the screen's copy: that has 2 of the 3 (bug: checkRotation went back to its default).
            viewModelScope.launch(ioDispatcher) {
                val options = change(folders.folder(folderId)?.options ?: return@launch)
                log.info { "Scan options for folder #$folderId: $options" }
                folders.updateOptions(folderId, options)
            }
        }
    }

    private fun observeFolder(id: Long): Flow<FolderData?> {
        val folder = folders.observeAll().map { all -> all.find { it.id == id } }.distinctUntilChanged()
        val summary = files.observeSummary(id).atMostEvery(RELOAD_AT_MOST_EVERY_MS).mapLatest { summary ->
            summary to withContext(ioDispatcher) { attentionDetails(id, summary) }
        }
        val filesFound = scanner.state.map { job ->
            (job as? JobState.Running)?.progress?.takeIf { it.folderId == id }?.counts?.filesFound
        }.distinctUntilChanged()
        return combine(folder, scans.observeLatest(id), summary, filesFound) { f, scan, (s, details), found ->
            f?.let { FolderData(it, scan, s, details, found) }
        }
    }

    /** The example mismatch and the unreadable reason shown on the attention rows. Blocking. */
    private fun attentionDetails(folderId: Long, summary: FolderSummary): AttentionDetails {
        val mismatch = if (summary.mismatches > 0) files.mismatches(folderId).firstOrNull() else null
        val unreadable = if (summary.unreadable > 0) files.unreadable(folderId) else emptyList()
        return AttentionDetails(
            mismatchExample = mismatch?.let { MismatchExample(it.name, it.detectedType?.label ?: "different type") },
            unreadableReason = unreadableReason(unreadable, folders.folder(folderId)?.path?.let(::folderName).orEmpty()),
        )
    }

    private fun FolderData.toUi(now: Long) = SelectedFolder(
        id = folder.id,
        path = displayPath(folder.path),
        scan = when {
            filesFound != null -> ScanInfo.Running(filesFound)
            scan == null -> ScanInfo.Never
            // Left over from a run that ended without cleanup; the service isn't scanning it.
            scan.status == ScanStatus.RUNNING -> ScanInfo.Running(scan.counts.filesFound)
            else -> ScanInfo.Finished(labels.at(scan.startedAt, now), scan.outcome(), summary.files, summary.bytes)
        },
        attention = buildList {
            if (summary.duplicateGroups > 0) {
                add(AttentionItem.Duplicates(summary.duplicateGroups, summary.duplicateFiles, summary.reclaimableBytes))
            }
            if (summary.mismatches > 0 && details.mismatchExample != null) {
                add(AttentionItem.ExtensionMismatches(summary.mismatches, details.mismatchExample))
            }
            if (summary.unreadable > 0) add(AttentionItem.Unreadable(summary.unreadable, details.unreadableReason))
        },
    )

    private class FolderData(
        val folder: Folder,
        val scan: Scan?,
        val summary: FolderSummary,
        val details: AttentionDetails,
        /** Non-null while the scan service is scanning this folder. */
        val filesFound: Int?,
    )

    private class AttentionDetails(val mismatchExample: MismatchExample?, val unreadableReason: String)

    private companion object {
        const val RECENT_LIMIT = 5
    }
}

private fun Scan.outcome(): ScanOutcome = when (status) {
    ScanStatus.COMPLETED -> ScanOutcome.COMPLETED
    ScanStatus.FAILED -> ScanOutcome.FAILED
    else -> ScanOutcome.STOPPED
}

private fun FolderScanOptions.toUi() = ScanOptions(includeSubfolders = includeSubfolders, skipHiddenFiles = !includeHidden)
