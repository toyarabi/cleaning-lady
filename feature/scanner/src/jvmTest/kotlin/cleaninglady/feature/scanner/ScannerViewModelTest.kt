package cleaninglady.feature.scanner

import cleaninglady.core.testing.Watching
import cleaninglady.core.testing.DeletingTrash
import cleaninglady.core.testing.ScannedFolder
import cleaninglady.core.testing.await
import cleaninglady.core.testing.hashOfText
import cleaninglady.core.filesystem.FolderPaths
import cleaninglady.core.filesystem.JvmFilePreviewer
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.model.ArchiveCheck
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FilingOutcome
import cleaninglady.core.model.FilingRecord
import cleaninglady.core.model.KnownContent
import cleaninglady.core.model.KnownContentFinder
import cleaninglady.core.model.SortMode
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.scanning.DuplicateTrash
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ScannerViewModelTest {
    /** Main, the database, the app scope and IO: one thread, virtual time. */
    private val dispatcher = StandardTestDispatcher()

    /** Collects the screen's state, as the app does while it is shown. */
    private val watching = Watching(dispatcher)

    private val folder = ScannedFolder(dispatcher)
    private val root = folder.root
    private val path = folder.path
    private val db = folder.db
    private val lock = folder.lock
    private val scanner = folder.scanner

    private val trash = DuplicateTrash(db.folders, db.files, Sha256FileHasher(ioDispatcher = dispatcher), DeletingTrash(), scanner, lock, dispatcher)
    private val selection = FolderSelection()

    private val folderName = root.fileName.toString()

    /** What "Already have" finds: set before the scan finishes; [archiveGate] holds the archive's answer back. */
    private val known = object : KnownContentFinder {
        var records: Map<FileHash, KnownContent> = emptyMap()
        var archive: ArchiveCheck = ArchiveCheck.NoDestination
        var archiveGate: CompletableDeferred<Unit>? = null

        override fun fromRecords(folderId: Long) = records

        override suspend fun inArchive(folderId: Long): ArchiveCheck {
            archiveGate?.await()
            return archive
        }
    }

    private fun viewModel() = ScannerViewModel(
        db.folders, db.scans, db.files, scanner, trash, JvmFilePreviewer(ioDispatcher = dispatcher), selection, known, dispatcher,
        System::currentTimeMillis,
        displayPath = { it.replace(path, "~/Inbox") }, timeZone = TimeZone.UTC,
    ).also { watching.watch(it.state) }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        watching.stop()
        Dispatchers.resetMain()
        folder.close()
    }

    /** [day] sets the modified time: day N of 2026-09. */
    private fun write(rel: String, text: String, day: Int = 1) = folder.write(rel, text, modifiedAt = SEP_1_2026 + (day - 1) * DAY)

    private fun addFolder(): Long = folder.addFolder(now = System.currentTimeMillis()).also { selection.select(it) }

    private suspend fun scan(folderId: Long) = folder.scan(folderId)

    private suspend fun ScannerViewModel.awaitState(predicate: (ScannerState) -> Boolean): ScannerState =
        state.await(what = predicate)

    private suspend fun ScannerViewModel.awaitFinished(fileCount: Int): ScannerScan.Finished =
        awaitState { (it.scan as? ScannerScan.Finished)?.files?.size == fileCount }.scan as ScannerScan.Finished

    @Test
    fun `nothing selected, then an unscanned folder`() = runTest {
        val vm = viewModel()
        assertNull(vm.state.value.folderPath)
        assertEquals(ScannerScan.NotScanned, vm.state.value.scan)

        addFolder()
        val state = vm.awaitState { it.folderPath != null }
        assertEquals("~/Inbox", state.folderPath)
        assertEquals(ScannerScan.NotScanned, state.scan)
    }

    @Test
    fun `files the user already has are tagged, archive last, and the tile shows only them`() = runTest {
        write("archived.txt", "in the archive and filed")
        write("filed.txt", "filed before")
        write("elsewhere.txt", "in another folder")
        write("new.txt", "never seen")
        fun filed(text: String, target: String) = FilingRecord(
            runAt = SEP_1_2026, filedAt = SEP_1_2026 + 22 * DAY, fileHash = hashOfText(text), size = null, sourceFolder = "/old",
            sourcePath = "x", destination = "/archive", mode = SortMode.COPY, outcome = FilingOutcome.COPIED, target = target,
            type = null, date = null,
        )
        known.records = mapOf(
            hashOfText("in the archive and filed") to KnownContent(hashOfText("in the archive and filed"), filed = filed("in the archive and filed", "Other/archived.txt")),
            hashOfText("filed before") to KnownContent(hashOfText("filed before"), filed = filed("filed before", "Medical/2026-09/filed.txt")),
            hashOfText("in another folder") to KnownContent(hashOfText("in another folder"), inOtherFolders = listOf("/home/me/Downloads/elsewhere.txt")),
        )
        known.archive = ArchiveCheck.Done("/archive/", mapOf(hashOfText("in the archive and filed") to listOf("Medical/archived.txt")))
        known.archiveGate = CompletableDeferred()
        val id = addFolder()
        val vm = viewModel()
        scan(id)

        // The app's records at once; the archive is still being read.
        val checking = vm.awaitState { (it.scan as? ScannerScan.Finished)?.files?.any { f -> f.known != null } == true }.scan as ScannerScan.Finished
        assertEquals(ArchiveStatus.CHECKING, checking.alreadyHave.archive)
        assertEquals(KnownTag.Filed("2026-09-23", "/archive/Other/archived.txt"), checking.files.single { it.name == "archived.txt" }.known)
        assertEquals("2 filed before · 1 in other folders · checking the archive…", checking.alreadyHave.summary)

        known.archiveGate!!.complete(Unit)
        val done = vm.awaitState { (it.scan as? ScannerScan.Finished)?.alreadyHave?.archive == ArchiveStatus.DONE }.scan as ScannerScan.Finished
        val tags = done.files.associate { it.name to it.known }
        assertEquals(KnownTag.InArchive("/archive/Medical/archived.txt"), tags["archived.txt"])
        assertEquals(KnownTag.Filed("2026-09-23", "/archive/Medical/2026-09/filed.txt"), tags["filed.txt"])
        assertEquals(KnownTag.InOtherFolder("Downloads", "/home/me/Downloads/elsewhere.txt"), tags["elsewhere.txt"])
        assertNull(tags["new.txt"])
        assertEquals(AlreadyHave(inArchive = 1, filed = 1, inOtherFolders = 1, archive = ArchiveStatus.DONE), done.alreadyHave)
        assertEquals("1 in archive · 1 filed before · 1 in other folders", done.alreadyHave.summary)
        assertEquals(listOf("In archive", "Filed 2026-09-23", "Also in Downloads"), listOfNotNull(tags["archived.txt"], tags["filed.txt"], tags["elsewhere.txt"]).map { it.label })

        vm.onAction(ScannerAction.ToggleAlreadyHave)
        val only = vm.awaitState { (it.scan as? ScannerScan.Finished)?.onlyAlreadyHave == true }.scan as ScannerScan.Finished
        assertEquals(setOf("archived.txt", "filed.txt", "elsewhere.txt"), only.files.map { it.name }.toSet())
        vm.onAction(ScannerAction.ToggleAlreadyHave)
        vm.awaitFinished(fileCount = 4)
    }

    @Test
    fun `without a destination only the records are looked at, and that is said`() = runTest {
        write("new.txt", "never seen")
        val id = addFolder()
        val vm = viewModel()
        scan(id)

        val scan = vm.awaitState { (it.scan as? ScannerScan.Finished)?.alreadyHave?.archive == ArchiveStatus.NO_DESTINATION }.scan as ScannerScan.Finished
        assertEquals(0, scan.alreadyHave.files)
        assertEquals("archive not checked: no destination set", scan.alreadyHave.summary)
        assertEquals("None in the archive, filed or in other folders", AlreadyHave(archive = ArchiveStatus.DONE).summary)
    }

    @Test
    fun `a finished first scan lists files, duplicates and what to keep`() = runTest {
        write("invoice.txt", "same", day = 4)
        write("bank/invoice copy.txt", "same", day = 11)
        write("receipt.pdf", "not a pdf")
        write("notes.txt", "unique")
        val id = addFolder()
        val vm = viewModel()
        scan(id)

        val scan = vm.awaitFinished(fileCount = 4)
        assertEquals(ScanOutcome.COMPLETED, scan.outcome)
        assertEquals(Counters(firstScan = true, files = 4, newFiles = 4, bytes = 4 + 4 + 9 + 6L), scan.counters)
        assertEquals(setOf("invoice.txt", "invoice copy.txt"), scan.files.filter { it.duplicate }.map { it.name }.toSet())
        assertEquals(listOf("receipt.pdf"), scan.files.filter { it.extensionMismatch }.map { it.name })
        assertTrue(scan.files.none { it.isNew }, "a first scan marks nothing as new")
        assertNull(scan.unreadable)

        val group = scan.duplicates.groups.single()
        assertEquals(FileType.TEXT, group.type)
        assertEquals(
            listOf(
                DuplicateCopy(group.copies[0].fileId, "invoice.txt", "$folderName/", "2026-09-04", isOldest = true, keep = true),
                DuplicateCopy(group.copies[1].fileId, "invoice copy.txt", "$folderName/bank/", "2026-09-11", isOldest = false, keep = false),
            ),
            group.copies.map { it.copy(modifiedFull = it.modifiedLabel) },
        )
        assertTrue(group.copies[0].modifiedFull.startsWith("2026-09-04 "))
        assertEquals(1, scan.duplicates.markedCount)
        assertEquals(4L, scan.duplicates.markedBytes)
    }

    @Test
    fun `keeping a copy marks every other copy in its group for deletion`() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        write("c.txt", "same", day = 3)
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        val group = vm.awaitFinished(3).duplicates.groups.single()
        val (_, second, third) = group.copies.map { it.fileId }
        assertEquals(listOf(true, false, false), group.copies.map { it.keep })

        fun keeps(state: ScannerState) = (state.scan as? ScannerScan.Finished)?.duplicates?.groups?.single()?.copies?.map { it.keep }

        vm.onAction(ScannerAction.KeepCopy(group.fileHash, second))
        assertEquals(listOf(false, true, false), keeps(vm.awaitState { keeps(it) == listOf(false, true, false) }))

        vm.onAction(ScannerAction.KeepCopy(group.fileHash, third))
        val moved = vm.awaitState { keeps(it) == listOf(false, false, true) }
        assertEquals(2, (moved.scan as ScannerScan.Finished).duplicates.markedCount)

        vm.onAction(ScannerAction.KeepOldest)
        assertEquals(listOf(true, false, false), keeps(vm.awaitState { keeps(it) == listOf(true, false, false) }))
    }

    @Test
    fun `no sequence of keep choices leaves a group without exactly one kept copy`() = runTest {
        (1..3).forEach { write("a$it.txt", "alpha", day = it) }
        (1..4).forEach { write("b$it.txt", "bravo", day = it) }
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        val groups = vm.awaitFinished(7).duplicates.groups
        val oldest = groups.associate { g -> g.fileHash to g.copies.single { it.isOldest }.fileId }
        val allIds = groups.flatMap { g -> g.copies.map { it.fileId } }

        fun kept(state: ScannerState) = (state.scan as? ScannerScan.Finished)?.duplicates?.groups
            ?.associate { g -> g.fileHash to g.copies.filter { it.keep }.map { it.fileId } }

        val expected = oldest.toMutableMap()
        val random = kotlin.random.Random(7)
        repeat(60) { step ->
            val group = groups.random(random)
            val action = when (random.nextInt(5)) {
                0 -> ScannerAction.KeepOldest
                // A copy from the other group, or an id that doesn't exist: must not break the rule.
                1 -> ScannerAction.KeepCopy(group.fileHash, (allIds - group.copies.map { it.fileId }.toSet()).random(random))
                2 -> ScannerAction.KeepCopy(group.fileHash, 9_999)
                else -> ScannerAction.KeepCopy(group.fileHash, group.copies.random(random).fileId)
            }
            vm.onAction(action)
            when (action) {
                ScannerAction.KeepOldest -> expected.putAll(oldest)
                is ScannerAction.KeepCopy ->
                    expected[action.fileHash] = action.fileId.takeIf { it in group.copies.map { c -> c.fileId } } ?: oldest.getValue(action.fileHash)
                else -> Unit
            }
            val want = expected.mapValues { listOf(it.value) }
            val state = withTimeoutOrNull(5_000) { vm.state.first { kept(it) == want } }
            assertEquals(want, kept(state ?: vm.state.value), "step $step after $action")
        }
    }

    @Test
    fun `when the kept copy disappears on a rescan the oldest is kept again`() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        val chosen = write("c.txt", "same", day = 3)
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        val group = vm.awaitFinished(3).duplicates.groups.single()
        vm.onAction(ScannerAction.KeepCopy(group.fileHash, group.copies.last().fileId))
        vm.awaitState { (it.scan as? ScannerScan.Finished)?.duplicates?.groups?.single()?.copies?.last()?.keep == true }

        Files.delete(chosen)
        scan(id)

        val copies = vm.awaitFinished(2).duplicates.groups.single().copies
        assertEquals(listOf("a.txt" to true, "b.txt" to false), copies.map { it.name to it.keep })
    }

    @Test
    fun `move to trash asks first, then leaves no trace of the duplicates`() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        write("unique.txt", "one of a kind")
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        vm.awaitFinished(3)
        vm.onAction(ScannerAction.SelectTab(ScannerTab.DUPLICATES))

        vm.onAction(ScannerAction.MoveToTrash)
        assertEquals(TrashConfirmation(files = 1, bytes = 4), vm.awaitState { it.confirmTrash != null }.confirmTrash)
        vm.onAction(ScannerAction.CancelTrash)
        vm.awaitState { it.confirmTrash == null }
        assertTrue(root.resolve("b.txt").exists(), "cancel moves nothing")

        vm.onAction(ScannerAction.MoveToTrash)
        vm.awaitState { it.confirmTrash != null }
        vm.onAction(ScannerAction.ConfirmTrash)
        val after = vm.awaitState { s ->
            s.trashReport != null && (s.scan as? ScannerScan.Finished)?.files?.size == 2 && s.scan.duplicates.groups.isEmpty()
        }

        assertEquals(TrashReport(moved = 1, bytes = 4, skipped = emptyList()), after.trashReport)
        assertTrue(root.resolve("a.txt").exists())
        assertTrue(!root.resolve("b.txt").exists())
        val finished = after.scan as ScannerScan.Finished
        assertEquals(ScannerTab.ALL_FILES, after.tab)
        assertTrue(finished.files.none { it.duplicate }, "no file is still tagged Duplicate")
        assertEquals(0, finished.duplicates.fileCount)
        assertEquals(0L, db.files.summary(id).duplicateGroups)

        vm.onAction(ScannerAction.DismissTrashReport)
        assertNull(vm.awaitState { it.trashReport == null }.trashReport)
    }

    @Test
    fun `without duplicates the duplicates tab can't be shown`() = runTest {
        write("a.txt", "one")
        write("b.txt", "two")
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        vm.awaitFinished(2)

        vm.onAction(ScannerAction.SelectTab(ScannerTab.DUPLICATES))
        vm.onAction(ScannerAction.MoveToTrash)

        val state = vm.state.value
        assertEquals(ScannerTab.ALL_FILES, state.tab)
        assertNull(state.confirmTrash)
    }

    @Test
    fun `a rescan counts known and new files`() = runTest {
        write("old.txt", "old")
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        vm.awaitFinished(1)

        write("new.txt", "new")
        scan(id)

        val scan = vm.awaitFinished(2)
        assertEquals(Counters(firstScan = false, files = 2, newFiles = 1, bytes = 6), scan.counters)
        assertEquals(listOf("new.txt"), scan.files.filter { it.isNew }.map { it.name })
    }

    @Test
    fun `the rotation tab stays through a rescan, another folder starts on all files`() = runTest {
        write("a.txt", "one")
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        vm.awaitFinished(1)
        vm.onAction(ScannerAction.SelectTab(ScannerTab.ROTATION))
        vm.awaitState { it.tab == ScannerTab.ROTATION }

        // Rotating files or turning the check on rescans from the tab.
        write("b.txt", "two")
        scan(id)
        assertEquals(ScannerTab.ROTATION, vm.awaitState { (it.scan as? ScannerScan.Finished)?.files?.size == 2 }.tab)

        val other = Files.createTempDirectory("Other")
        try {
            selection.select(db.folders.add(FolderPaths.normalize(other.toString()), ScanOptions(), 1).id)
            vm.awaitState { it.tab == ScannerTab.ALL_FILES }
        } finally {
            other.toFile().deleteRecursively()
        }
    }

    @Test
    fun `navigation picks the tab, cancel returns to the dashboard`() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        vm.awaitFinished(2)
        vm.onAction(ScannerAction.Open(ScannerTab.DUPLICATES, showUnreadableFiles = true))
        val state = vm.awaitState { it.tab == ScannerTab.DUPLICATES }
        assertTrue(state.showUnreadableFiles)

        vm.onAction(ScannerAction.Cancel)
        assertIs<ScannerEffect.ShowDashboard>(withTimeout(1_000) { vm.effects.first() })
    }

    @Test
    fun `show results so far asks for Content Extraction`() = runTest {
        val vm = viewModel()
        vm.onAction(ScannerAction.ShowResults)
        assertIs<ScannerEffect.ShowResults>(withTimeout(1_000) { vm.effects.first() })
    }

    @Test
    fun `preview on a copy compares its group side by side, keep works there, another tab closes it`() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        write("unique.txt", "other")
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        val group = vm.awaitFinished(3).duplicates.groups.single()
        val (first, second) = group.copies.map { it.fileId }
        vm.onAction(ScannerAction.SelectTab(ScannerTab.DUPLICATES))

        // Opened from the second copy's Preview, it outlines the copy that stays.
        vm.onAction(ScannerAction.OpenCompare(group.fileHash))
        val open = vm.awaitState { it.compare?.content is PreviewContent.Text }.compare!!
        assertEquals(first, open.focusId)
        assertEquals(listOf("a.txt", "b.txt"), open.group.copies.map { it.name })
        assertEquals(PreviewContent.Text("same", truncated = false), open.content)
        assertFalse(open.group.decided)

        // Keep in the window is the list's Keep: it keeps at once, decides the group and takes the outline.
        vm.onAction(ScannerAction.KeepCopy(group.fileHash, second))
        val kept = vm.awaitState { it.compare?.group?.copies?.map { c -> c.keep } == listOf(false, true) }.compare!!
        assertEquals(second, kept.focusId)
        assertTrue(kept.group.decided)

        vm.onAction(ScannerAction.CloseCompare)
        vm.awaitState { it.compare == null }
        vm.onAction(ScannerAction.OpenCompare(group.fileHash))
        vm.awaitState { it.compare != null }
        vm.onAction(ScannerAction.SelectTab(ScannerTab.ALL_FILES))
        assertNull(vm.awaitState { it.tab == ScannerTab.ALL_FILES }.compare)
    }

    private fun ScannerState.groups() = (scan as? ScannerScan.Finished)?.duplicates?.groups.orEmpty()

    /** Three groups on the Duplicates tab, largest first: a1..a3, b1..b2, c1..c2, each oldest first. */
    private suspend fun threeGroups(): Pair<ScannerViewModel, List<DuplicateGroupRow>> {
        (1..3).forEach { write("a$it.txt", "alpha alpha alpha", day = it) }
        (1..2).forEach { write("b$it.txt", "bravo bravo", day = it) }
        (1..2).forEach { write("c$it.txt", "charlie", day = it) }
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        val groups = vm.awaitFinished(7).duplicates.groups
        assertEquals(listOf("a1.txt", "b1.txt", "c1.txt"), groups.map { it.copies.first().name })
        vm.onAction(ScannerAction.SelectTab(ScannerTab.DUPLICATES))
        return vm to groups
    }

    @Test
    fun `in the compare window the arrows outline a copy, only Enter keeps it and the next group follows`() = runTest {
        val (vm, groups) = threeGroups()
        val (a1, a2, a3) = groups[0].copies.map { it.fileId }

        vm.onAction(ScannerAction.OpenCompare(groups[0].fileHash))
        assertEquals(a1, vm.awaitState { it.compare != null }.compare!!.focusId)

        vm.onAction(ScannerAction.CompareFocusNext)
        val outlined = vm.awaitState { it.compare?.focusId == a2 }.compare!!
        assertEquals(listOf(true, false, false), outlined.group.copies.map { it.keep }, "an arrow keeps nothing")
        assertFalse(outlined.group.decided)

        vm.onAction(ScannerAction.CompareFocusNext)
        vm.awaitState { it.compare?.focusId == a3 }
        // Past the last copy nothing moves, so one step back is a2.
        vm.onAction(ScannerAction.CompareFocusNext)
        vm.onAction(ScannerAction.CompareFocusPrevious)
        vm.awaitState { it.compare?.focusId == a2 }

        vm.onAction(ScannerAction.CompareKeepFocused)
        val next = vm.awaitState { it.compare?.group?.fileHash == groups[1].fileHash }
        assertEquals(groups[1].copies.first().fileId, next.compare!!.focusId)
        assertFalse(next.compare.group.decided)
        assertEquals(listOf(false, true, false), next.groups().first().copies.map { it.keep })
        assertTrue(next.groups().first().decided)

        // Back on the decided group the outline is on its kept copy; a click on Keep drops an arrow's outline.
        vm.onAction(ScannerAction.ComparePreviousGroup)
        assertEquals(a2, vm.awaitState { it.compare?.group?.fileHash == groups[0].fileHash }.compare!!.focusId)
        vm.onAction(ScannerAction.CompareFocusNext)
        vm.awaitState { it.compare?.focusId == a3 }
        vm.onAction(ScannerAction.KeepCopy(groups[0].fileHash, a1))
        val clicked = vm.awaitState { it.compare?.group?.copies?.first()?.keep == true }.compare!!
        assertEquals(a1, clicked.focusId)
        assertEquals(groups[0].fileHash, clicked.group.fileHash, "a click doesn't move on")
    }

    @Test
    fun `up and down go through the groups and drop an outline Enter did not keep`() = runTest {
        val (vm, groups) = threeGroups()
        fun shown(state: ScannerState) = state.compare?.group?.fileHash

        vm.onAction(ScannerAction.OpenCompare(groups[1].fileHash))
        vm.awaitState { shown(it) == groups[1].fileHash }
        vm.onAction(ScannerAction.CompareFocusNext)
        vm.awaitState { it.compare?.focusId == groups[1].copies[1].fileId }

        vm.onAction(ScannerAction.CompareNextGroup)
        val last = vm.awaitState { shown(it) == groups[2].fileHash }.compare!!
        assertEquals(3 to 3, last.group.number to last.groupCount, "the header says Group 3/3")
        // Past the last group nothing moves, so one step back is the middle group.
        vm.onAction(ScannerAction.CompareNextGroup)
        vm.onAction(ScannerAction.ComparePreviousGroup)
        val back = vm.awaitState { shown(it) == groups[1].fileHash }.compare!!
        assertEquals(groups[1].copies[0].fileId, back.focusId, "the outline is back on the kept copy")
        assertEquals(listOf(true, false), back.group.copies.map { it.keep })

        vm.onAction(ScannerAction.ComparePreviousGroup)
        val first = vm.awaitState { shown(it) == groups[0].fileHash }.compare!!
        assertEquals(1 to 3, first.group.number to first.groupCount, "the header says Group 1/3")
        vm.onAction(ScannerAction.ComparePreviousGroup)
        vm.onAction(ScannerAction.CompareNextGroup)
        vm.awaitState { shown(it) == groups[1].fileHash }
        assertTrue(vm.state.value.groups().none { it.decided }, "browsing decides nothing")
    }

    @Test
    fun `Enter alone decides a group as it is, the last group stays, keep oldest and a rescan forget decisions`() = runTest {
        val (vm, groups) = threeGroups()
        fun decided(state: ScannerState) = state.groups().map { it.decided }

        vm.onAction(ScannerAction.OpenCompare(groups[2].fileHash))
        vm.awaitState { it.compare != null }
        vm.onAction(ScannerAction.CompareKeepFocused)
        val last = vm.awaitState { decided(it) == listOf(false, false, true) }.compare!!
        assertEquals(groups[2].fileHash, last.group.fileHash, "the last group stays open")
        assertTrue(last.group.decided)
        assertEquals(listOf(true, false), last.group.copies.map { it.keep }, "still the oldest copy")

        vm.onAction(ScannerAction.CloseCompare)
        vm.onAction(ScannerAction.KeepCopy(groups[0].fileHash, groups[0].copies[2].fileId))
        vm.awaitState { decided(it) == listOf(true, false, true) }

        vm.onAction(ScannerAction.KeepOldest)
        vm.awaitState { decided(it) == listOf(false, false, false) }

        vm.onAction(ScannerAction.KeepCopy(groups[1].fileHash, groups[1].copies[1].fileId))
        vm.awaitState { decided(it) == listOf(false, true, false) }
        scan(selection.selectedId.value!!)
        vm.awaitState { decided(it) == listOf(false, false, false) }
    }

    @Test
    fun `the preview opens on a file and the arrow keys move through the list`() = runTest {
        listOf("a", "b", "c", "d").forEachIndexed { i, name -> write("$name.txt", "text of $name", day = i + 1) }
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        val files = vm.awaitFinished(4).files
        assertNull(vm.state.value.preview)

        fun open(state: ScannerState) = state.preview?.takeIf { it.content !is PreviewContent.Loading }
        suspend fun expect(index: Int): FilePreviewState {
            val preview = open(vm.awaitState { open(it)?.file?.id == files[index].id })!!
            assertEquals(index + 1, preview.position)
            assertEquals(4, preview.total)
            assertEquals("$folderName/${files[index].relPath}", preview.path)
            assertEquals(PreviewContent.Text("text of ${files[index].name.removeSuffix(".txt")}", truncated = false), preview.content)
            return preview
        }

        vm.onAction(ScannerAction.OpenPreview(files[1].id))
        expect(1)
        vm.onAction(ScannerAction.PreviewNext)
        expect(2)
        vm.onAction(ScannerAction.PreviewPrevious)
        expect(1)
        vm.onAction(ScannerAction.PreviewLast)
        expect(3)
        vm.onAction(ScannerAction.PreviewNext)
        expect(3)
        vm.onAction(ScannerAction.PreviewFirst)
        expect(0)
        vm.onAction(ScannerAction.PreviewPrevious)
        expect(0)

        vm.onAction(ScannerAction.ClosePreview)
        vm.awaitState { it.preview == null }
        // With the preview closed the keys do nothing.
        vm.onAction(ScannerAction.PreviewNext)
        assertNull(vm.state.value.preview)
    }

    @Test
    fun `a file that is not in the list can't be previewed`() = runTest {
        write("a.txt", "a")
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        vm.awaitFinished(1)
        vm.onAction(ScannerAction.OpenPreview(fileId = 999))
        assertNull(vm.state.value.preview)
    }

    @Test
    fun `a file deleted since the scan says so, and a rescan closes the preview`() = runTest {
        write("a.txt", "a")
        write("b.txt", "b")
        val id = addFolder()
        val vm = viewModel()
        scan(id)
        val gone = vm.awaitFinished(2).files.first { it.name == "a.txt" }
        Files.delete(root.resolve("a.txt"))

        vm.onAction(ScannerAction.OpenPreview(gone.id))
        val preview = vm.awaitState { it.preview?.content is PreviewContent.Unavailable }.preview!!
        assertEquals(PreviewContent.Unavailable("The file is no longer there"), preview.content)

        scan(id)
        vm.awaitFinished(1)
        assertNull(vm.state.value.preview)
    }

    private companion object {
        const val SEP_1_2026 = 1_788_220_800_000L
        const val DAY = 86_400_000L
    }
}
