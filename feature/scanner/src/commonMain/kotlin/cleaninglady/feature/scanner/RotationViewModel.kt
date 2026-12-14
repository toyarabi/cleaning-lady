package cleaninglady.feature.scanner

import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cleaninglady.core.designsystem.format.plural
import cleaninglady.core.designsystem.state.RELOAD_AT_MOST_EVERY_MS
import cleaninglady.core.designsystem.state.WhileOnScreen
import cleaninglady.core.designsystem.state.WhileUsed
import cleaninglady.core.designsystem.state.atMostEvery
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FileType
import cleaninglady.core.model.Folder
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.JobState
import cleaninglady.core.model.PageRotation
import cleaninglady.core.model.RotationRepository
import cleaninglady.core.model.ScanRunner
import cleaninglady.core.model.ScannedFile
import cleaninglady.core.model.folderName
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.rotation.PageThumbnails
import cleaninglady.core.rotation.RotationRequest
import cleaninglady.core.rotation.RotationResult
import cleaninglady.core.rotation.RotationRunner
import cleaninglady.core.rotation.RotationService
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap

private val log = KotlinLogging.logger {}

/**
 * The Rotation tab: the selected folder's flagged pages from the app-wide [RotationService], with
 * the turns, "Keep original" and "Checked" marks the user sets here until the files are rotated.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RotationViewModel(
    private val folders: FolderRepository,
    private val files: FileRepository,
    private val rotations: RotationRepository,
    private val service: RotationRunner,
    private val scanner: ScanRunner,
    private val thumbnails: PageThumbnails,
    private val selection: FolderSelection,
    private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val ui = MutableStateFlow(Ui())
    private val small = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    private val large = MutableStateFlow<PagePicture?>(null)

    private val folder: Flow<Folder?> = selection.selectedId.flatMapLatest { id ->
        if (id == null) flowOf(null) else folders.observeAll().map { all -> all.find { it.id == id } }
    }.distinctUntilChanged()

    /** The folder's flagged pages with the files holding them; reloaded when either changes. */
    private val flagged: Flow<Flagged?> = selection.selectedId.flatMapLatest { id ->
        if (id == null) {
            flowOf(null)
        } else {
            combine(rotations.observe(id), files.observeSummary(id)) { pages, _ -> pages }
                .atMostEvery(RELOAD_AT_MOST_EVERY_MS)
                .mapLatest { pages -> withContext(ioDispatcher) { Flagged(id, pages, copiesOf(id, pages)) } }
        }
    }.shareIn(viewModelScope, WhileUsed, replay = 1)

    private val job = combine(service.state, service.detector) { state, detector -> state to detector }
    private val pictures = combine(small, large) { s, l -> s to l }

    /** The screen without the pictures still to read: [state] reads them while it runs. */
    private val screen: StateFlow<RotationState> = combine(folder, flagged, ui, job, pictures) { folder, flagged, ui, (job, detector), (small, large) ->
        val running = (job as? JobState.Running)?.progress?.takeIf { it.folderId == folder?.id }
        val status = when {
            detector == false -> RotationStatus.NoDetector
            folder != null && !folder.options.checkRotation -> RotationStatus.CheckOff
            running != null -> RotationStatus.Checking(running.done, running.total)
            else -> RotationStatus.Ready
        }
        val sections = if (folder == null || flagged == null || flagged.folderId != folder.id) emptyList() else sections(folder, flagged, ui)
        val listed = sections.flatMap { s -> s.files.flatMap { it.pages } }
        val selectedKey = ui.selected?.takeIf { key -> listed.any { it.key == key } } ?: listed.firstOrNull()?.key
        RotationState(
            status = status,
            sections = sections,
            selectedKey = selectedKey,
            largePreview = ui.large,
            fullSize = ui.full && listed.isNotEmpty(),
            thumbnails = small,
            preview = large?.takeIf { it.key == selectedKey },
            confirm = ui.confirm,
            applying = ui.applying,
            report = ui.report,
            message = ui.message,
        )
    }.stateIn(viewModelScope, WhileUsed, RotationState())

    /** Thumbnails of listed pages, one at a time; a page already shown isn't read again. */
    private val readThumbnails: Flow<Nothing> = flow {
        combine(folder, screen.map { it.sections }.distinctUntilChanged()) { f, s -> f to s }.collectLatest { (folder, sections) ->
            folder ?: return@collectLatest
            for (file in sections.flatMap { it.files }) {
                for (page in file.pages) {
                    if (page.key in small.value) continue
                    val bitmap = picture(folder.path, file, page, SMALL_SIDE) ?: continue
                    small.update { it + (page.key to bitmap) }
                }
            }
        }
    }

    /** The selected page sharp enough for the side panel and the full-size view. */
    private val readPreview: Flow<Nothing> = flow {
        combine(folder, screen.map { it.selectedFile to it.selected }.distinctUntilChanged { a, b -> a.second?.key == b.second?.key }) { f, s -> f to s }
            .collectLatest { (folder, selected) ->
                val (file, page) = selected
                if (folder == null || file == null || page == null || large.value?.key == page.key) return@collectLatest
                picture(folder.path, file, page, LARGE_SIDE)?.let { large.value = PagePicture(page.key, it) }
            }
    }

    /** Pictures are read only while the tab is on screen. */
    val state: StateFlow<RotationState> = merge(screen, readThumbnails, readPreview).stateIn(viewModelScope, WhileOnScreen, RotationState())

    init {
        // Another folder starts from nothing.
        viewModelScope.launch {
            selection.selectedId.collect {
                ui.value = Ui()
                small.value = emptyMap()
                large.value = null
            }
        }
    }

    fun onAction(action: RotationAction) {
        log.info { "Rotation: $action" }
        when (action) {
            is RotationAction.Select -> ui.update { it.copy(selected = action.key) }
            RotationAction.SelectPrevious -> moveSelection(-1)
            RotationAction.SelectNext -> moveSelection(1)
            is RotationAction.Turn -> turn(action.key, action.degrees)
            is RotationAction.TurnSelected -> selectedKey()?.let { turn(it, action.degrees) }
            is RotationAction.LooksRight -> ui.update {
                it.copy(
                    looksRight = if (action.value) it.looksRight + action.key else it.looksRight - action.key,
                    selected = action.key,
                )
            }
            RotationAction.Accept -> selectedKey()?.let { accept(it) }
            is RotationAction.AcceptPage -> accept(action.key)
            RotationAction.ToggleLargePreview -> ui.update { it.copy(large = !it.large) }
            RotationAction.ToggleFullSize -> ui.update { it.copy(full = !it.full) }
            RotationAction.CloseFullSize -> ui.update { it.copy(full = false) }
            RotationAction.DismissAll -> dismissAll()
            RotationAction.Rotate -> openConfirmation()
            RotationAction.CancelRotate -> ui.update { it.copy(confirm = null) }
            RotationAction.ConfirmRotate -> rotate()
            RotationAction.DismissReport -> ui.update { it.copy(report = null) }
            RotationAction.TurnOnCheck -> turnOnCheck()
        }
    }

    /**
     * The selected page, from [ui] rather than [state]: [state] catches up one dispatch later, so a key
     * pressed right after another (↓ then →) acted on the page selected before the first.
     */
    private fun selectedKey(pages: List<RotationPage> = state.value.pages): String? =
        ui.value.selected?.takeIf { key -> pages.any { it.key == key } } ?: pages.firstOrNull()?.key

    private fun moveSelection(by: Int) {
        val pages = state.value.pages
        val selected = selectedKey(pages)
        val index = pages.indexOfFirst { it.key == selected }
        if (index < 0) return
        val next = pages[(index + by).coerceIn(0, pages.lastIndex)]
        ui.update { it.copy(selected = next.key) }
    }

    /** Turns [key] by [degrees] more than it gets now; that undoes "Keep original" and "Checked". */
    private fun turn(key: String, degrees: Int) {
        val page = state.value.pages.find { it.key == key } ?: return
        // From the Ui being updated, not page.turn: two turns in a row add up.
        ui.update {
            it.copy(
                turns = it.turns + (key to quarter(it.turnOf(key, page.suggested) + degrees)),
                looksRight = it.looksRight - key,
                checked = it.checked - key,
                selected = key,
            )
        }
    }

    /** Marks [key] "Checked" with the turn it gets now and selects the page after it. */
    private fun accept(key: String) {
        val pages = state.value.pages
        val page = pages.find { it.key == key } ?: return
        val next = pages.getOrNull(pages.indexOf(page) + 1) ?: page
        ui.update { it.copy(checked = it.checked + page.key, selected = next.key) }
    }

    private fun dismissAll() {
        val keys = state.value.pages.map { it.key }
        if (keys.isEmpty()) return
        ui.update {
            Ui(large = it.large, message = "Dismissed ${plural(keys.size.toLong(), "page", "pages")}. Nothing was changed on disk.")
        }
        viewModelScope.launch { service.dismiss(keys) }
    }

    private fun openConfirmation() {
        val s = state.value
        if (s.applying != null || s.filesToRotate == 0) return
        val lines = s.sections.flatMap { it.files }.flatMap { file ->
            val turned = file.pages.count { it.turn != 0 && !it.looksRight }
            if (turned == 0) {
                emptyList()
            } else {
                val what = if (file.isImage) "Saved upright · original to the Trash" else "${plural(turned.toLong(), "page", "pages")} turned"
                file.copies.map { RotationConfirmLine(it.name, what) }
            }
        }
        ui.update { it.copy(confirm = RotationConfirmation(lines)) }
    }

    private fun rotate() {
        val folderId = selection.selectedId.value ?: return
        val s = state.value
        if (s.confirm == null || s.applying != null) return
        // Kept as they are for good: "Keep original", and "Correct" on a page left unturned.
        val dismissed = s.pages.filter { it.looksRight || (it.checked && it.turn == 0) }.map { it.key }
        val requests = s.sections.flatMap { it.files }.flatMap { file ->
            val turns = file.pages.filter { it.turn != 0 && !it.looksRight }.associate { it.page to it.turn }
            if (turns.isEmpty()) emptyList() else file.copies.map { RotationRequest(it.fileId, turns) }
        }
        ui.update { it.copy(confirm = null, applying = requests.size, report = null, message = null) }
        viewModelScope.launch {
            var report: RotationReport? = null
            var done = false
            var problem: String? = null
            try {
                if (dismissed.isNotEmpty()) service.dismiss(dismissed)
                val name = withContext(ioDispatcher) { folders.folder(folderId)?.path }?.let(::folderName).orEmpty()
                report = when (val result = service.rotate(folderId, requests)) {
                    RotationResult.Busy -> RotationReport(0, 0, emptyList(), note = "A scan is running. Nothing was rotated; try again when it finishes.")
                    is RotationResult.Done -> RotationReport(
                        rotated = result.rotated.size,
                        trashed = result.trashed,
                        problems = result.skipped.map { "${folderPrefix(name)}${it.file.relPath} — ${it.reason}" },
                    ).also { done = true }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn(e) { "Rotation of folder #$folderId failed" }
                problem = "Couldn't rotate: ${e.message ?: e::class.simpleName}"
            } finally {
                ui.update { u ->
                    when {
                        // Another folder is on screen now: its own turns aren't touched.
                        selection.selectedId.value != folderId -> u.copy(applying = null)
                        // Done: the turns are on disk, the rescan lists what's left.
                        done -> Ui(large = u.large, report = report)
                        // Busy, failed or stopped: nothing changed, so the user's turns stay (bug: Busy wiped them).
                        else -> u.copy(applying = null, report = report, message = problem ?: u.message)
                    }
                }
            }
        }
    }

    private fun turnOnCheck() {
        val folderId = selection.selectedId.value ?: return
        viewModelScope.launch {
            withContext(ioDispatcher) {
                val folder = folders.folder(folderId) ?: return@withContext
                folders.updateOptions(folderId, folder.options.copy(checkRotation = true))
            }
            scanner.start(folderId)
        }
    }

    /** The files holding each flagged content, by path. Blocking. */
    private fun copiesOf(folderId: Long, pages: List<PageRotation>): Map<FileHash, List<ScannedFile>> {
        if (pages.isEmpty()) return emptyMap()
        val hashes = pages.mapTo(HashSet()) { it.fileHash }
        return files.files(folderId)
            .filter { it.error == null && it.fileHash in hashes && it.detectedType != null }
            .sortedBy { it.relPath }
            .groupBy { it.fileHash!! }
    }

    private fun sections(folder: Folder, flagged: Flagged, ui: Ui): List<RotationSection> {
        val name = folderName(folder.path)
        val filesOf = flagged.pages.groupBy { it.fileHash }.mapNotNull { (sha, pages) ->
            val copies = flagged.copies[sha] ?: return@mapNotNull null
            val first = copies.first()
            RotationFile(
                fileHash = sha,
                type = first.detectedType ?: FileType.UNKNOWN,
                copies = copies.map { RotationCopy(it.id, it.name, it.relPath, subfolder(name, it.relPath), it.extension) },
                pageCount = pages.first().pageCount,
                pages = pages.sortedBy { it.page }.map { it.toPage(ui) },
            )
        }.sortedBy { it.copies.first().relPath }
        return listOf(true, false).mapNotNull { sure ->
            val files = filesOf.mapNotNull { f -> f.pages.filter { it.sure == sure }.takeIf { it.isNotEmpty() }?.let { f.copy(pages = it) } }
            if (files.isEmpty()) null else RotationSection(sure, files)
        }
    }

    private fun PageRotation.toPage(ui: Ui): RotationPage {
        val looksRight = key in ui.looksRight
        val chosen = ui.turns[key]
        val turn = ui.turnOf(key, suggested)
        return RotationPage(
            fileHash = fileHash,
            page = page,
            pageCount = pageCount,
            suggested = suggested,
            confidence = confidence,
            turn = turn,
            changed = !looksRight && chosen != null && turn != (suggested ?: 0),
            looksRight = looksRight,
            checked = key in ui.checked && !looksRight,
        )
    }

    /** The turn page [key] gets: 0 while "Keep original", else the user's turn, else the [suggested] one. */
    private fun Ui.turnOf(key: String, suggested: Int?): Int = if (key in looksRight) 0 else turns[key] ?: suggested ?: 0

    private suspend fun picture(root: String, file: RotationFile, page: RotationPage, side: Int): ImageBitmap? = try {
        withContext(ioDispatcher) {
            thumbnails.render(root, file.copies.first().relPath, file.type, page.page, side).decodeToImageBitmap()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn(e) { "No thumbnail of ${file.copies.first().relPath} page ${page.page}" }
        null
    }

    private data class Ui(
        /** Turns the user chose, by page key: 0, 90, 180 or 270. */
        val turns: Map<String, Int> = emptyMap(),
        val looksRight: Set<String> = emptySet(),
        val checked: Set<String> = emptySet(),
        val selected: String? = null,
        val large: Boolean = false,
        val full: Boolean = false,
        val confirm: RotationConfirmation? = null,
        val applying: Int? = null,
        val report: RotationReport? = null,
        val message: String? = null,
    )

    private class Flagged(val folderId: Long, val pages: List<PageRotation>, val copies: Map<FileHash, List<ScannedFile>>)

    private companion object {
        /** Row thumbnails are 56dp boxes; twice that for sharp pixels. */
        const val SMALL_SIDE = 112
        const val LARGE_SIDE = 1400
    }
}

private fun quarter(degrees: Int) = ((degrees % 360) + 360) % 360

private fun folderPrefix(name: String) = if (name.isEmpty()) "" else "$name/"

/** "Inbox/bank/" for "bank/invoice.pdf" in Inbox. */
private fun subfolder(folderName: String, relPath: String): String {
    val parent = relPath.substringBeforeLast('/', missingDelimiterValue = "")
    return if (parent.isEmpty()) "$folderName/" else "$folderName/$parent/"
}
