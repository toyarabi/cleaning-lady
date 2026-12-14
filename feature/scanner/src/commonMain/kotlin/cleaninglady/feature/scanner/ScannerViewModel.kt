package cleaninglady.feature.scanner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cleaninglady.core.designsystem.format.TimeLabels
import cleaninglady.core.designsystem.state.RELOAD_AT_MOST_EVERY_MS
import cleaninglady.core.designsystem.state.WhileOnScreen
import cleaninglady.core.designsystem.state.WhileUsed
import cleaninglady.core.designsystem.state.atMostEvery
import cleaninglady.core.filesystem.FilePreview
import cleaninglady.core.filesystem.FilePreviewer
import cleaninglady.core.filesystem.FileProblem
import cleaninglady.core.filesystem.fileProblem
import cleaninglady.core.model.ArchiveCheck
import cleaninglady.core.model.DuplicateGroup
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FileType
import cleaninglady.core.model.Folder
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.JobState
import cleaninglady.core.model.KnownContent
import cleaninglady.core.model.KnownContentFinder
import cleaninglady.core.model.Scan
import cleaninglady.core.model.ScanProgress
import cleaninglady.core.model.ScanRepository
import cleaninglady.core.model.ScanRunner
import cleaninglady.core.model.ScanStatus
import cleaninglady.core.model.ScannedFile
import cleaninglady.core.model.folderName
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.scanning.DuplicateRemover
import cleaninglady.core.scanning.ScanService
import cleaninglady.core.scanning.TrashResult
import cleaninglady.core.scanning.unreadableReason
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.decodeToImageBitmap

private val log = KotlinLogging.logger {}

/**
 * The selected folder's scan: live while the app-wide [ScanService] scans it, otherwise the
 * latest finished scan read from the database. Which copy of each duplicate group to keep lives
 * here until it is acted on; exactly one per group, the oldest unless the user picks another.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScannerViewModel(
    private val folders: FolderRepository,
    private val scans: ScanRepository,
    private val files: FileRepository,
    private val scanner: ScanRunner,
    private val trash: DuplicateRemover,
    private val previewer: FilePreviewer,
    private val selection: FolderSelection,
    /** Which of the folder's contents the user already has elsewhere, looked up after each finished scan. */
    private val known: KnownContentFinder,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
    /** How a stored absolute path is shown, e.g. with the home folder as `~`. */
    private val displayPath: (String) -> String,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
) : ViewModel() {

    private val labels = TimeLabels(timeZone)
    private val ui = MutableStateFlow(UiFlags())

    /**
     * The copy the user chose to keep, by group hash: a group in here is decided, even when the choice is
     * its oldest copy (Enter in the compare window). Groups not in here keep their oldest copy.
     */
    private val kept = MutableStateFlow<Map<FileHash, Long>>(emptyMap())

    private val trashUi = MutableStateFlow(TrashUi())

    private val _effects = Channel<ScannerEffect>(Channel.BUFFERED)
    val effects: Flow<ScannerEffect> = _effects.receiveAsFlow()

    private val progress: Flow<ScanProgress?> = scanner.state.map { (it as? JobState.Running)?.progress }

    // Shared: the screen state and the preview both read it, and each read loads the whole file list.
    private val folderData: Flow<FolderData?> = selection.selectedId.flatMapLatest { id ->
        if (id == null) flowOf(null) else observeFolder(id)
    }.shareIn(viewModelScope, WhileUsed, replay = 1)

    private val previewTarget: Flow<PreviewTarget?> = combine(folderData, ui.map { it.previewId }.distinctUntilChanged()) { data, id ->
        val row = id?.let { data?.contents?.rows?.find { it.id == id } }
        if (data == null || row == null) null else PreviewTarget(data.folder.path, row.id, row.relPath, row.type, row.fileHash)
    }.distinctUntilChanged()

    /** The previewed file's content; reloaded when it's another file or the file changed on disk. */
    private val previewContent: StateFlow<LoadedPreview?> = previewTarget.transformLatest { target ->
        if (target == null) {
            emit(null)
        } else {
            emit(LoadedPreview(target.fileId, PreviewContent.Loading))
            emit(LoadedPreview(target.fileId, withContext(ioDispatcher) { loadPreview(target) }))
        }
    }.stateIn(viewModelScope, WhileUsed, null)

    /** One copy of the compared group: they are identical, so its preview is every copy's. */
    private val compareContent: StateFlow<LoadedPreview?> = combine(folderData, ui.map { it.compare?.fileHash }.distinctUntilChanged()) { data, sha ->
        val row = sha?.let { data?.contents?.rows?.firstOrNull { it.fileHash == sha } }
        if (data == null || row == null) null else PreviewTarget(data.folder.path, row.id, row.relPath, row.type, row.fileHash)
    }.distinctUntilChanged().transformLatest { target ->
        if (target == null) {
            emit(null)
        } else {
            emit(LoadedPreview(target.fileId, PreviewContent.Loading))
            emit(LoadedPreview(target.fileId, withContext(ioDispatcher) { loadPreview(target) }))
        }
    }.stateIn(viewModelScope, WhileUsed, null)

    /**
     * For the latest finished scan: the app's records at once, then the archive (null while it is read). A new
     * scan or another folder starts it over; nothing is looked up while a scan runs.
     */
    private val knownState: StateFlow<KnownState?> = folderData
        .map { data -> data?.contents?.scan?.takeIf { it.status != ScanStatus.RUNNING }?.let { data.folder.id to it.id } }
        .distinctUntilChanged()
        .transformLatest { key ->
            if (key == null) {
                emit(null)
            } else {
                val records = withContext(ioDispatcher) { known.fromRecords(key.first) }
                emit(KnownState(key.second, records, archive = null))
                emit(KnownState(key.second, records, known.inArchive(key.first)))
            }
        }.stateIn(viewModelScope, WhileUsed, null)

    private val overlays = combine(trashUi, previewContent, compareContent, knownState) { trash, preview, compare, known ->
        Overlays(trash, preview, compare, known)
    }

    val state: StateFlow<ScannerState> = combine(folderData, progress, ui, kept, overlays) { data, progress, ui, kept, (trashUi, loaded, compared, knownState) ->
        val scan = data?.toUi(progress?.takeIf { it.folderId == data.folder.id }, kept, knownState, ui.onlyAlreadyHave) ?: ScannerScan.NotScanned
        val groups = (scan as? ScannerScan.Finished)?.duplicates?.groups.orEmpty()
        val hasDuplicates = groups.isNotEmpty()
        val tab = if (ui.tab == ScannerTab.DUPLICATES && !hasDuplicates) ScannerTab.ALL_FILES else ui.tab
        ScannerState(
            folderPath = data?.let { displayPath(it.folder.path) },
            scan = scan,
            // Without duplicates there is no Duplicates tab to be on.
            tab = tab,
            showUnreadableFiles = ui.showUnreadableFiles,
            trashAvailable = trash.isAvailable,
            confirmTrash = trashUi.confirm,
            trashing = trashUi.running,
            trashReport = trashUi.report,
            preview = ui.previewId?.let { id -> previewState(scan, id, data?.folderName.orEmpty(), loaded) },
            // Closes by itself when its group is gone, e.g. after Move to Trash.
            compare = ui.compare?.takeIf { tab == ScannerTab.DUPLICATES }?.let { c ->
                groups.find { it.fileHash == c.fileHash }?.let { group ->
                    val content = compared?.takeIf { l -> group.copies.any { it.fileId == l.fileId } }?.content ?: PreviewContent.Loading
                    // Until an arrow moves it, the outline is on the kept copy.
                    val focus = c.focusId?.takeIf { id -> group.copies.any { it.fileId == id } } ?: group.copies.first { it.keep }.fileId
                    DuplicateCompareState(group, focus, content, groupCount = groups.size)
                }
            },
        )
    }.flowOn(ioDispatcher).stateIn(viewModelScope, WhileOnScreen, ScannerState())

    init {
        // A new folder or a new scan starts from the defaults, as in the design. A rescan from the
        // Rotation tab (after rotating, or turning the check on) comes back to it.
        val scanStarted = scanner.state.map { (it as? JobState.Running)?.progress?.scanId }.distinctUntilChanged().filterNotNull()
        viewModelScope.launch {
            merge(selection.selectedId.map { true }, scanStarted.map { false }).collect { newFolder ->
                val keepRotation = !newFolder && ui.value.tab == ScannerTab.ROTATION
                ui.value = UiFlags(tab = if (keepRotation) ScannerTab.ROTATION else ScannerTab.ALL_FILES)
                kept.value = emptyMap()
            }
        }
        // The report outlives the rescan that follows moving files, but not a change of folder.
        viewModelScope.launch { selection.selectedId.collect { trashUi.update { it.copy(confirm = null, report = null) } } }
    }

    fun onAction(action: ScannerAction) {
        log.info { "Scanner: $action" }
        when (action) {
            is ScannerAction.Open -> ui.value = UiFlags(action.tab, action.showUnreadableFiles)
            is ScannerAction.SelectTab -> ui.update { it.copy(tab = action.tab, compare = null) }
            ScannerAction.ToggleUnreadableFiles -> ui.update { it.copy(showUnreadableFiles = !it.showUnreadableFiles) }
            ScannerAction.ToggleAlreadyHave -> ui.update { it.copy(onlyAlreadyHave = !it.onlyAlreadyHave, tab = ScannerTab.ALL_FILES, compare = null) }
            ScannerAction.ScanNow -> selection.selectedId.value?.let { id ->
                trashUi.update { it.copy(report = null) }
                viewModelScope.launch { scanner.start(id) }
            }
            ScannerAction.Cancel -> {
                scanner.cancel()
                _effects.trySend(ScannerEffect.ShowDashboard)
            }
            ScannerAction.ShowResults -> _effects.trySend(ScannerEffect.ShowResults)
            is ScannerAction.KeepCopy -> {
                kept.update { it + (action.fileHash to action.fileId) }
                // A click keeps at once, so the outline goes to the kept copy.
                ui.update { flags -> flags.copy(compare = flags.compare?.let { if (it.fileHash == action.fileHash) CompareTarget(it.fileHash) else it }) }
            }
            ScannerAction.KeepOldest -> kept.value = emptyMap()
            ScannerAction.MoveToTrash -> {
                val duplicates = (state.value.scan as? ScannerScan.Finished)?.duplicates
                if (trash.isAvailable && duplicates != null && duplicates.markedCount > 0 && !trashUi.value.running) {
                    trashUi.update { it.copy(confirm = TrashConfirmation(duplicates.markedCount, duplicates.markedBytes)) }
                }
            }
            ScannerAction.CancelTrash -> trashUi.update { it.copy(confirm = null) }
            ScannerAction.ConfirmTrash -> confirmTrash()
            ScannerAction.DismissTrashReport -> trashUi.update { it.copy(report = null) }
            is ScannerAction.OpenPreview -> if (listedFiles().any { it.id == action.fileId }) ui.update { it.copy(previewId = action.fileId) }
            ScannerAction.PreviewPrevious -> movePreview { index, _ -> index - 1 }
            ScannerAction.PreviewNext -> movePreview { index, _ -> index + 1 }
            ScannerAction.PreviewFirst -> movePreview { _, _ -> 0 }
            ScannerAction.PreviewLast -> movePreview { _, last -> last }
            ScannerAction.ClosePreview -> ui.update { it.copy(previewId = null) }
            is ScannerAction.OpenCompare -> ui.update { it.copy(compare = CompareTarget(action.fileHash)) }
            ScannerAction.CompareFocusPrevious -> moveCompareFocus(-1)
            ScannerAction.CompareFocusNext -> moveCompareFocus(1)
            ScannerAction.CompareKeepFocused -> keepCompareFocus()
            ScannerAction.ComparePreviousGroup -> moveCompareGroup(-1)
            ScannerAction.CompareNextGroup -> moveCompareGroup(1)
            ScannerAction.CloseCompare -> ui.update { it.copy(compare = null) }
        }
    }

    /** The Duplicates tab's groups, in the order shown. */
    private fun duplicateGroups(): List<DuplicateGroupRow> = (state.value.scan as? ScannerScan.Finished)?.duplicates?.groups.orEmpty()

    /** ← / →: outlines the copy [by] places from the outlined one, which is the kept one at first. */
    private fun moveCompareFocus(by: Int) {
        val target = ui.value.compare ?: return
        val copies = duplicateGroups().find { it.fileHash == target.fileHash }?.copies ?: return
        val at = copies.indexOfFirst { it.fileId == target.focusId }.takeIf { it >= 0 } ?: copies.indexOfFirst { it.keep }
        val next = copies[(at + by).coerceIn(0, copies.lastIndex)]
        ui.update { it.copy(compare = target.copy(focusId = next.fileId)) }
    }

    /** Enter: keeps the outlined copy, which decides the group, then shows the next group. The last one stays. */
    private fun keepCompareFocus() {
        val target = ui.value.compare ?: return
        val groups = duplicateGroups()
        val at = groups.indexOfFirst { it.fileHash == target.fileHash }
        if (at < 0) return
        val group = groups[at]
        val keep = group.copies.find { it.fileId == target.focusId } ?: group.copies.first { it.keep }
        log.info { "Compare: group ${group.number} keeps ${keep.folder}${keep.name}" }
        kept.update { it + (group.fileHash to keep.fileId) }
        ui.update { it.copy(compare = CompareTarget(groups.getOrElse(at + 1) { group }.fileHash)) }
    }

    /** ↑ / ↓: the group [by] places along the list, kept copy outlined. Nothing past the first or last group. */
    private fun moveCompareGroup(by: Int) {
        val target = ui.value.compare ?: return
        val groups = duplicateGroups()
        val at = groups.indexOfFirst { it.fileHash == target.fileHash }
        if (at < 0) return
        val next = groups[(at + by).coerceIn(0, groups.lastIndex)]
        if (next.fileHash != target.fileHash) ui.update { it.copy(compare = CompareTarget(next.fileHash)) }
    }

    /** The files in the list the preview moves through, in the order shown. */
    private fun listedFiles(): List<FileRow> = when (val scan = state.value.scan) {
        is ScannerScan.Running -> scan.files
        is ScannerScan.Finished -> scan.files
        ScannerScan.NotScanned -> emptyList()
    }

    /** [to] gets the previewed file's index and the last index; the result is kept inside the list. */
    private fun movePreview(to: (index: Int, last: Int) -> Int) {
        val current = ui.value.previewId ?: return
        val files = listedFiles()
        val index = files.indexOfFirst { it.id == current }
        if (index < 0) return
        val next = files[to(index, files.lastIndex).coerceIn(0, files.lastIndex)]
        ui.update { it.copy(previewId = next.id) }
    }

    /** Null when the file left the list (gone on a rescan): the preview closes. */
    private fun previewState(
        scan: ScannerScan,
        id: Long,
        folderName: String,
        loaded: LoadedPreview?,
    ): FilePreviewState? {
        val files = when (scan) {
            is ScannerScan.Running -> scan.files
            is ScannerScan.Finished -> scan.files
            ScannerScan.NotScanned -> return null
        }
        val index = files.indexOfFirst { it.id == id }
        if (index < 0) return null
        val file = files[index]
        return FilePreviewState(
            file = file,
            path = "$folderName/${file.relPath}",
            position = index + 1,
            total = files.size,
            content = loaded?.takeIf { it.fileId == id }?.content ?: PreviewContent.Loading,
        )
    }

    private suspend fun loadPreview(target: PreviewTarget): PreviewContent = try {
        when (val preview = previewer.preview(target.root, target.relPath, target.type)) {
            is FilePreview.Image -> PreviewContent.Image(preview.encoded.decodeToImageBitmap())
            is FilePreview.Page -> PreviewContent.Page(preview.png.decodeToImageBitmap(), preview.pageCount)
            is FilePreview.Text -> PreviewContent.Text(preview.text, preview.truncated)
            is FilePreview.Unsupported -> PreviewContent.Unavailable(preview.reason)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn(e) { "Preview failed: ${target.relPath}" }
        PreviewContent.Unavailable(previewError(e))
    }

    private fun confirmTrash() {
        val folderId = selection.selectedId.value ?: return
        if (trashUi.value.confirm == null || trashUi.value.running) return
        val choices = kept.value
        val name = folderName(state.value.folderPath.orEmpty())
        trashUi.update { TrashUi(running = true) }
        viewModelScope.launch {
            var report: TrashReport? = null
            try {
                report = trash.moveToTrash(folderId, choices).toReport(name)
            } finally {
                // Cleared even when it failed or was stopped; the report only for the folder it belongs to.
                trashUi.update { if (report != null && selection.selectedId.value == folderId) TrashUi(report = report) else it.copy(running = false) }
            }
        }
    }

    private fun TrashResult.toReport(folderName: String) = when (this) {
        TrashResult.Busy -> TrashReport(0, 0, emptyList(), note = "A scan is running. Nothing was moved; try again when it finishes.")
        TrashResult.Unavailable -> TrashReport(0, 0, emptyList(), note = "There is no Trash on this system. Nothing was moved.")
        is TrashResult.Done -> TrashReport(
            moved = moved.size,
            bytes = movedBytes,
            skipped = skipped.map { SkippedCopy("$folderName/${it.file.relPath}", it.reason) },
        )
    }

    private fun observeFolder(id: Long): Flow<FolderData?> {
        val folder = folders.observeAll().map { all -> all.find { it.id == id } }.distinctUntilChanged()
        // Counts change with every batch; only a new scan or a status change needs a reload here.
        val latest = scans.observeLatest(id).distinctUntilChanged { a, b -> a?.id == b?.id && a?.status == b?.status }
        // The summary query re-emits whenever the file table changes, i.e. per saved batch.
        val contents = combine(files.observeSummary(id), latest) { _, scan -> scan }
            .atMostEvery(RELOAD_AT_MOST_EVERY_MS)
            .mapLatest { scan -> withContext(ioDispatcher) { load(id, scan) } }
        return combine(folder, contents) { f, c -> f?.let { FolderData(it, c) } }
    }

    /** Reads the folder's files and builds the list rows. Blocking. */
    private fun load(folderId: Long, scan: Scan?): Contents {
        if (scan == null) return Contents(null, firstScan = true, rows = emptyList(), groups = emptyList(), unreadable = emptyList())
        val all = files.files(folderId)
        val firstScan = all.all { it.firstSeenScanId == scan.id }
        val readable = all.filter { it.error == null && it.fileHash != null && it.detectedType != null }
        return if (scan.status == ScanStatus.RUNNING) {
            val seen = readable.filter { it.lastSeenScanId == scan.id }
            val copies = seen.groupingBy { it.fileHash }.eachCount()
            Contents(scan, firstScan, seen.map { it.toRow(scan, firstScan, duplicate = it.size > 0 && copies.getValue(it.fileHash) > 1) }, emptyList(), emptyList())
        } else {
            val groups = files.duplicateGroups(folderId)
            val duplicated = groups.mapTo(HashSet()) { it.fileHash }
            Contents(
                scan = scan,
                firstScan = firstScan,
                rows = readable.map { it.toRow(scan, firstScan, duplicate = it.fileHash in duplicated) },
                groups = groups,
                unreadable = all.filter { it.error != null },
            )
        }
    }

    private fun ScannedFile.toRow(scan: Scan, firstScan: Boolean, duplicate: Boolean) = FileRow(
        id = id,
        name = name,
        relPath = relPath,
        type = detectedType ?: FileType.UNKNOWN,
        extension = extension,
        fileHash = fileHash!!,
        size = size,
        isNew = !firstScan && firstSeenScanId == scan.id,
        extensionMismatch = extensionMismatch,
        duplicate = duplicate,
    )

    private fun FolderData.toUi(running: ScanProgress?, kept: Map<FileHash, Long>, knownState: KnownState?, onlyAlreadyHave: Boolean): ScannerScan {
        val scan = contents.scan
        if (running != null) {
            val counts = running.counts
            return ScannerScan.Running(
                currentFile = running.currentFile,
                counters = Counters(contents.firstScan, counts.filesFound, counts.filesNew, counts.bytesFound),
                // Until the new scan's row is loaded, the rows belong to the previous one.
                files = if (scan?.id == running.scanId) contents.rows else emptyList(),
            )
        }
        if (scan == null) return ScannerScan.NotScanned
        val counts = scan.counts
        // Tags only for the scan they were looked up for; until then the rows show none.
        val current = knownState?.takeIf { it.scanId == scan.id }
        val rows = if (scan.status == ScanStatus.RUNNING) emptyList() else contents.rows.map { it.copy(known = current?.tagFor(it.fileHash)) }
        return ScannerScan.Finished(
            outcome = when (scan.status) {
                ScanStatus.COMPLETED -> ScanOutcome.COMPLETED
                ScanStatus.FAILED -> ScanOutcome.FAILED
                // RUNNING here was left over by a run of the app that ended without cleanup.
                else -> ScanOutcome.STOPPED
            },
            finishedLabel = labels.atShort(scan.finishedAt ?: scan.startedAt, clock()),
            counters = Counters(contents.firstScan, counts.filesFound, counts.filesNew, counts.bytesFound),
            files = if (onlyAlreadyHave) rows.filter { it.known != null } else rows,
            duplicates = Duplicates(contents.groups.mapIndexed { i, group -> toRow(i + 1, group, kept[group.fileHash]) }),
            unreadable = contents.unreadable.takeIf { it.isNotEmpty() }?.let { list ->
                Unreadable(list.size, unreadableReason(list, folderName), list.map { "$folderName/${it.relPath}" })
            },
            alreadyHave = AlreadyHave(
                inArchive = rows.count { it.known is KnownTag.InArchive },
                filed = rows.count { it.known is KnownTag.Filed },
                inOtherFolders = rows.count { it.known is KnownTag.InOtherFolder },
                archive = when (current?.archive) {
                    null -> ArchiveStatus.CHECKING
                    is ArchiveCheck.Done -> ArchiveStatus.DONE
                    ArchiveCheck.NoDestination -> ArchiveStatus.NO_DESTINATION
                    is ArchiveCheck.Failed -> ArchiveStatus.FAILED
                },
            ),
            onlyAlreadyHave = onlyAlreadyHave,
        )
    }

    /** The strongest reason the user already has [fileHash]: in the archive, then filed before, then in another folder. */
    private fun KnownState.tagFor(fileHash: FileHash): KnownTag? {
        val archived = (archive as? ArchiveCheck.Done)?.let { done -> done.found[fileHash]?.firstOrNull()?.let { done.destination.trimEnd('/') + "/" + it } }
        if (archived != null) return KnownTag.InArchive(displayPath(archived))
        val record = records[fileHash] ?: return null
        record.filed?.let { filed ->
            val where = filed.target?.let { filed.destination.trimEnd('/') + "/" + it } ?: filed.destination
            return KnownTag.Filed(labels.fullDate(filed.filedAt), displayPath(where))
        }
        val other = record.inOtherFolders.firstOrNull() ?: return null
        return KnownTag.InOtherFolder(folderName(other.substringBeforeLast('/')), displayPath(other))
    }

    private fun FolderData.copyFolder(file: ScannedFile): String {
        val parent = file.relPath.substringBeforeLast('/', missingDelimiterValue = "")
        return if (parent.isEmpty()) "$folderName/" else "$folderName/$parent/"
    }

    /** [chosen]: the copy the user picked to keep; ignored when a rescan dropped it from the group. */
    private fun FolderData.toRow(number: Int, group: DuplicateGroup, chosen: Long?): DuplicateGroupRow {
        val sorted = group.sorted
        val first = sorted.first()
        val oldest = first.id
        val choice = chosen?.takeIf(group::contains)
        val keep = choice ?: oldest
        return DuplicateGroupRow(
            number = number,
            fileHash = group.fileHash,
            type = first.detectedType ?: FileType.UNKNOWN,
            extension = first.extension,
            size = group.size,
            copies = sorted.map { file ->
                DuplicateCopy(
                    fileId = file.id,
                    name = file.name,
                    folder = copyFolder(file),
                    modifiedLabel = labels.fullDate(file.modifiedAt),
                    modifiedFull = labels.fullDateTime(file.modifiedAt),
                    isOldest = file.id == oldest,
                    keep = file.id == keep,
                )
            },
            decided = choice != null,
        )
    }

    private data class TrashUi(
        val confirm: TrashConfirmation? = null,
        val running: Boolean = false,
        val report: TrashReport? = null,
    )

    private data class UiFlags(
        val tab: ScannerTab = ScannerTab.ALL_FILES,
        val showUnreadableFiles: Boolean = false,
        /** The All files list shows only the files the user already has. */
        val onlyAlreadyHave: Boolean = false,
        /** The previewed file, null while the preview is closed. */
        val previewId: Long? = null,
        /** The group compared side by side, null while that window is closed. */
        val compare: CompareTarget? = null,
    )

    /** [focusId]: the copy ← / → outlined, null for the kept one. */
    private data class CompareTarget(val fileHash: FileHash, val focusId: Long? = null)

    /** [fileHash] is part of it so a file changed by a rescan is read again. */
    private data class PreviewTarget(
        val root: String,
        val fileId: Long,
        val relPath: String,
        val type: FileType,
        val fileHash: FileHash,
    )

    private class LoadedPreview(val fileId: Long, val content: PreviewContent)

    /** [archive] null while the destination is being read. */
    private class KnownState(val scanId: Long, val records: Map<FileHash, KnownContent>, val archive: ArchiveCheck?)

    private data class Overlays(val trash: TrashUi, val preview: LoadedPreview?, val compare: LoadedPreview?, val known: KnownState?)

    private class Contents(
        /** The latest scan, null if the folder was never scanned. */
        val scan: Scan?,
        /** No file was known before [scan]. */
        val firstScan: Boolean,
        val rows: List<FileRow>,
        val groups: List<DuplicateGroup>,
        val unreadable: List<ScannedFile>,
    )

    private class FolderData(val folder: Folder, val contents: Contents) {
        /** As the design writes relative paths: "Inbox/bank/". */
        val folderName: String = folderName(folder.path)
    }
}

/** What the preview says when a file can't be read. */
private fun previewError(e: Exception): String = when (e.fileProblem()) {
    FileProblem.MISSING -> "The file is no longer there"
    FileProblem.PERMISSION_DENIED -> "Permission denied"
    FileProblem.OTHER -> "Couldn’t open this file"
}
