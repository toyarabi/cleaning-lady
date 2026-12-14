package cleaninglady.feature.dashboard

import cleaninglady.core.testing.Watching
import cleaninglady.core.testing.DeletingTrash
import cleaninglady.core.testing.ScannedFolder
import cleaninglady.core.testing.await
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.scanning.DuplicateTrash
import cleaninglady.core.scanning.TrashResult
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {
    /** Main, the database, the app scope and IO: one thread, virtual time. */
    private val dispatcher = StandardTestDispatcher()

    /** Collects the screen's state, as the app does while it is shown. */
    private val watching = Watching(dispatcher)

    private val folder = ScannedFolder(dispatcher, "dashboard")
    private val root = folder.root
    private val path = folder.path
    private val db = folder.db
    private val lock = folder.lock
    private val scanner = folder.scanner

    private fun viewModel() = DashboardViewModel(
        db.folders, db.scans, db.files, scanner, FolderSelection(), dispatcher, System::currentTimeMillis,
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

    private fun write(rel: String, text: String) = folder.write(rel, text)

    private suspend fun DashboardViewModel.awaitState(predicate: (DashboardState) -> Boolean): DashboardState =
        state.await(what = predicate)

    @Test
    fun `picking a folder adds and selects it, unscanned`() = runTest {
        val vm = viewModel()
        vm.onAction(DashboardAction.FolderPicked(path))

        val state = vm.awaitState { it.folder != null && it.recentFolders.isNotEmpty() }
        val folder = state.folder!!
        assertEquals("~/Inbox", folder.path)
        // The top bar's copy, shown on every screen.
        assertEquals("~/Inbox", vm.folderPath.await { it != null })
        assertEquals(ScanInfo.Never, folder.scan)
        assertEquals(emptyList(), folder.attention)
        assertEquals(listOf(RecentFolder(folder.id, "~/Inbox", "Today")), state.recentFolders)
    }

    @Test
    fun `choose folder asks the app for the picker`() = runTest {
        val vm = viewModel()
        vm.onAction(DashboardAction.ChooseFolder)
        assertEquals(DashboardEffect.PickFolder, withTimeout(1_000) { vm.effects.first() })
    }

    @Test
    fun `scan now fills in the last scan and what needs attention`() = runTest {
        write("a.txt", "same")
        write("copy/a.txt", "same")
        write("receipt.pdf", "not a pdf")
        write("notes.txt", "unique")
        val vm = viewModel()
        vm.onAction(DashboardAction.FolderPicked(path))
        vm.awaitState { it.folder != null }

        vm.onAction(DashboardAction.ScanNow)
        assertEquals(DashboardEffect.ShowScanner(), withTimeout(1_000) { vm.effects.first() })

        val folder = vm.awaitState { (it.folder?.scan as? ScanInfo.Finished)?.fileCount == 4L }.folder!!
        val scan = assertIs<ScanInfo.Finished>(folder.scan)
        assertEquals(ScanOutcome.COMPLETED, scan.outcome)
        assertEquals(4 + 4 + 9 + 6L, scan.totalBytes)
        assertEquals(
            listOf(
                AttentionItem.Duplicates(groupCount = 1, fileCount = 2, reclaimableBytes = 4),
                AttentionItem.ExtensionMismatches(count = 1, example = MismatchExample("receipt.pdf", "Text")),
            ),
            folder.attention,
        )
    }

    @Test
    fun `after moving duplicates to the trash they no longer need attention`() = runTest {
        write("a.txt", "same")
        write("copy/a.txt", "same")
        write("notes.txt", "unique")
        val vm = viewModel()
        vm.onAction(DashboardAction.FolderPicked(path))
        val id = vm.awaitState { it.folder != null }.folder!!.id
        vm.onAction(DashboardAction.ScanNow)
        // Finished, not just the first batch saved: the attention rows appear while the scan still runs.
        vm.awaitState { s -> (s.folder?.scan as? ScanInfo.Finished)?.fileCount == 3L && s.folder.attention.any { it is AttentionItem.Duplicates } }

        val trash = DuplicateTrash(db.folders, db.files, Sha256FileHasher(ioDispatcher = dispatcher), DeletingTrash(), scanner, lock, dispatcher)
        assertIs<TrashResult.Done>(trash.moveToTrash(id, emptyMap()))

        val folder = vm.awaitState { (it.folder?.scan as? ScanInfo.Finished)?.fileCount == 2L }.folder!!
        assertEquals(emptyList(), folder.attention)
    }

    @Test
    fun `reviewing duplicates opens the scanner on its duplicates tab`() = runTest {
        val vm = viewModel()
        vm.onAction(DashboardAction.ReviewAttention(AttentionItem.Duplicates(1, 2, 4)))
        assertEquals(DashboardEffect.ShowScanner(duplicates = true), withTimeout(1_000) { vm.effects.first() })
    }

    @Test
    fun `reviewing mismatches opens content extraction on the mismatch filter`() = runTest {
        val vm = viewModel()
        vm.onAction(DashboardAction.ReviewAttention(AttentionItem.ExtensionMismatches(1, MismatchExample("receipt.png", "PDF document"))))
        assertEquals(DashboardEffect.ShowMismatches, withTimeout(1_000) { vm.effects.first() })
    }

    @Test
    fun `scan options are stored with the selected folder`() = runTest {
        val vm = viewModel()
        vm.onAction(DashboardAction.FolderPicked(path))
        val id = vm.awaitState { it.folder != null }.folder!!.id

        vm.onAction(DashboardAction.ToggleSkipHiddenFiles)

        vm.awaitState { !it.scanOptions.skipHiddenFiles }
        assertEquals(true, db.folders.folder(id)!!.options.includeHidden)
    }

    @Test
    fun `changing one option keeps the folder's others`() = runTest {
        val vm = viewModel()
        vm.onAction(DashboardAction.FolderPicked(path))
        val id = vm.awaitState { it.folder != null }.folder!!.id
        db.folders.updateOptions(id, db.folders.folder(id)!!.options.copy(checkRotation = false))

        vm.onAction(DashboardAction.ToggleIncludeSubfolders)

        vm.awaitState { !it.scanOptions.includeSubfolders }
        assertEquals(false, db.folders.folder(id)!!.options.checkRotation)
    }

    @Test
    fun `options chosen before picking apply to the new folder`() = runTest {
        val vm = viewModel()
        vm.onAction(DashboardAction.ToggleIncludeSubfolders)
        vm.onAction(DashboardAction.FolderPicked(path))
        val id = vm.awaitState { it.folder != null }.folder!!.id

        assertEquals(false, db.folders.folder(id)!!.options.includeSubfolders)
    }

    @Test
    fun `change folder goes back to choosing one`() = runTest {
        val vm = viewModel()
        vm.onAction(DashboardAction.FolderPicked(path))
        val id = vm.awaitState { it.folder != null }.folder!!.id

        vm.onAction(DashboardAction.ChangeFolder)
        assertNull(vm.awaitState { it.folder == null }.folder)

        vm.onAction(DashboardAction.SelectRecentFolder(id))
        assertEquals(id, vm.awaitState { it.folder != null }.folder!!.id)
    }
}
