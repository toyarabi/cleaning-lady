package cleaninglady.feature.scanner

import cleaninglady.core.testing.Watching
import cleaninglady.core.testing.ScannedFolder
import cleaninglady.core.testing.await
import cleaninglady.core.testing.pngBytes
import cleaninglady.core.testing.write
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.PageRotation
import cleaninglady.core.model.RotationTarget
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.rotation.FileRotator
import cleaninglady.core.rotation.OrientationCheck
import cleaninglady.core.rotation.PageThumbnails
import cleaninglady.core.rotation.RotationService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RotationViewModelTest {
    /** Main, the database, the app scope and IO: one thread, virtual time. */
    private val dispatcher = StandardTestDispatcher()

    /** Collects the screen's state, as the app does while it is shown. */
    private val watching = Watching(dispatcher)

    private val folder = ScannedFolder(dispatcher)
    private val root = folder.root
    private val path = folder.path
    private val db = folder.db
    private val appScope = folder.scope
    private val lock = folder.lock
    private val scanner = folder.scanner
    private val selection = FolderSelection()
    private val folderName = root.fileName.toString()

    /** "sideways" in a file's text: turned 90° (sure); "unsure": a guess of 180°; else upright. */
    private var detectorInstalled = true
    private val check = object : OrientationCheck {
        override suspend fun available() = detectorInstalled
        override suspend fun check(root: String, target: RotationTarget): List<PageRotation> {
            val text = String(Files.readAllBytes(Path.of(root).resolve(target.relPath)), Charsets.ISO_8859_1)
            return when {
                "sideways" in text -> listOf(PageRotation(target.fileHash, PageRotation.IMAGE, null, 90, 90, 12.0))
                "unsure" in text -> listOf(PageRotation(target.fileHash, PageRotation.IMAGE, null, null, 180, 2.0))
                else -> emptyList()
            }
        }
    }

    /** What was turned, by path; the file becomes "upright". */
    private val rotated = mutableListOf<Pair<String, Map<Int, Int>>>()
    private val rotator = object : FileRotator {
        override fun rotate(root: String, relPath: String, type: FileType, turns: Map<Int, Int>): Boolean {
            synchronized(rotated) { rotated += relPath to turns }
            Files.writeString(Path.of(root).resolve(relPath), "upright now $relPath")
            return true
        }
    }

    private val noPictures = object : PageThumbnails {
        override fun render(root: String, relPath: String, type: FileType, page: Int, maxSide: Int): ByteArray = throw IOException("No pictures in tests")
    }

    private val service = RotationService(
        db.folders, db.files, db.rotations, check, rotator, Sha256FileHasher(ioDispatcher = dispatcher), scanner, lock, appScope, dispatcher, System::currentTimeMillis,
    )

    private fun viewModel() = RotationViewModel(db.folders, db.files, db.rotations, service, scanner, noPictures, selection, dispatcher).also { watching.watch(it.state) }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        watching.stop()
        Dispatchers.resetMain()
        folder.close()
    }

    /** A PNG by its magic bytes, followed by [text]. */
    private fun png(name: String, text: String) = root.write(name, pngBytes(text))

    private fun addFolder(options: ScanOptions = ScanOptions()): Long = folder.addFolder(options).also { selection.select(it) }

    private suspend fun scan(id: Long) = folder.scan(id)

    private suspend fun RotationViewModel.await(predicate: (RotationState) -> Boolean): RotationState =
        state.await(what = predicate)

    /** Two sideways copies, one unsure image and an upright one, scanned and checked. */
    private suspend fun flaggedFolder(vm: RotationViewModel): RotationState {
        png("a_sideways.png", "sideways")
        png("scans/a_sideways copy.png", "sideways")
        png("b_unsure.png", "unsure")
        png("c_upright.png", "fine")
        val id = addFolder()
        service.start()
        scan(id)
        return vm.await { it.pages.size == 2 && it.status == RotationStatus.Ready }
    }

    @Test
    fun `flagged pages are listed by section with their copies`() = runTest {
        val vm = viewModel()
        val state = flaggedFolder(vm)

        assertEquals(listOf(true, false), state.sections.map { it.sure })
        val sideways = state.sections[0].files.single()
        assertEquals(listOf("a_sideways.png", "scans/a_sideways copy.png"), sideways.copies.map { it.relPath })
        assertEquals(listOf("$folderName/", "$folderName/scans/"), sideways.copies.map { it.folder })
        assertTrue(sideways.isImage)
        assertEquals(90, sideways.pages.single().turn)
        val unsure = state.sections[1].files.single().pages.single()
        assertEquals(0, unsure.turn, "no suggestion: left as it is")
        assertEquals(state.sections[0].files[0].pages[0].key, state.selected?.key, "the first page is selected")
        assertEquals("2", rotationCount(state))
        assertEquals(1, state.toTurn.size)
        assertEquals(2, state.filesToRotate, "both copies are turned")
    }

    @Test
    fun `turning, keep original, correct and the keys`() = runTest {
        val vm = viewModel()
        val first = flaggedFolder(vm)
        val sure = first.pages[0].key
        val unsure = first.pages[1].key

        vm.onAction(RotationAction.SelectNext)
        vm.onAction(RotationAction.TurnSelected(-90))
        var state = vm.await { s -> s.pages.find { it.key == unsure }?.turn == 270 }
        assertEquals(unsure, state.selected?.key)
        assertTrue(state.pages[1].changed)

        vm.onAction(RotationAction.Turn(sure, 180))
        state = vm.await { s -> s.pages[0].turn == 270 }
        assertTrue(state.pages[0].changed, "changed from the suggested 90°")
        assertEquals(sure, state.selected?.key)

        vm.onAction(RotationAction.LooksRight(sure, true))
        state = vm.await { it.pages[0].looksRight }
        assertEquals(0, state.pages[0].turn)
        assertEquals(listOf(unsure), state.toTurn.map { it.key })
        assertEquals("1", rotationCount(state), "a page kept as it is doesn't count")

        vm.onAction(RotationAction.LooksRight(sure, false))
        state = vm.await { !it.pages[0].looksRight }
        assertEquals(270, state.pages[0].turn, "undo brings the chosen turn back")

        vm.onAction(RotationAction.Select(sure))
        vm.onAction(RotationAction.Accept)
        state = vm.await { it.pages[0].checked }
        assertEquals(unsure, state.selected?.key, "Enter moves on")
        vm.onAction(RotationAction.SelectNext)
        assertEquals(unsure, vm.state.value.selected?.key, "the last page stays selected")

        // The row's "Correct" button: the turn chosen stays and the page is checked.
        vm.onAction(RotationAction.AcceptPage(unsure))
        state = vm.await { it.pages[1].checked }
        assertEquals(270, state.pages[1].turn)
        assertEquals(listOf(sure, unsure), state.toTurn.map { it.key })

        vm.onAction(RotationAction.Turn(sure, 90))
        assertTrue(vm.await { it.pages[0].turn == 0 }.pages[0].checked.not(), "turning again undoes Checked")
    }

    @Test
    fun `keys pressed in a row act on what the previous one did`() = runTest {
        val vm = viewModel()
        val first = flaggedFolder(vm)
        // Before the screen caught up, the second turn started again from the suggested 90°.
        vm.onAction(RotationAction.TurnSelected(90))
        vm.onAction(RotationAction.TurnSelected(90))
        assertEquals(270, vm.await { it.pages[0].turn != 90 }.pages[0].turn)
        // And the turn after a move hit the page selected before it.
        vm.onAction(RotationAction.SelectNext)
        vm.onAction(RotationAction.TurnSelected(90))
        val state = vm.await { it.pages[1].turn != 0 }
        assertEquals(listOf(270, 90), state.pages.map { it.turn })
        assertEquals(first.pages[1].key, state.selected?.key)
    }

    @Test
    fun `rotating asks first, turns every copy, reports and rescans`() = runTest {
        val vm = viewModel()
        val first = flaggedFolder(vm)
        vm.onAction(RotationAction.LooksRight(first.pages[1].key, true))

        vm.onAction(RotationAction.Rotate)
        val confirm = assertNotNull(vm.await { it.confirm != null }.confirm)
        assertEquals(
            listOf("a_sideways.png", "a_sideways copy.png").map { RotationConfirmLine(it, "Saved upright · original to the Trash") },
            confirm.lines,
        )
        assertTrue(rotated.isEmpty(), "nothing happens before confirming")

        vm.onAction(RotationAction.ConfirmRotate)
        val report = assertNotNull(vm.await { it.report != null }.report)
        assertEquals(RotationReport(rotated = 2, trashed = 2, problems = emptyList()), report)
        assertEquals(setOf("a_sideways.png", "scans/a_sideways copy.png"), rotated.map { it.first }.toSet())
        assertTrue(rotated.all { it.second == mapOf(0 to 90) })
        // After the rescan the turned files are upright, and "Looks right" was stored.
        val after = vm.await { it.pages.isEmpty() && it.status == RotationStatus.Ready }
        assertNull(after.confirm)
    }

    @Test
    fun `rotating while a scan holds the lock keeps the user's turns`() = runTest {
        val vm = viewModel()
        val first = flaggedFolder(vm)
        val unsure = first.pages[1].key
        vm.onAction(RotationAction.Turn(unsure, 180))
        vm.await { s -> s.pages.any { it.key == unsure && it.turn == 180 } }
        assertTrue(lock.tryAcquire())

        vm.onAction(RotationAction.Rotate)
        vm.await { it.confirm != null }
        vm.onAction(RotationAction.ConfirmRotate)

        // Bug: "Busy" replaced the whole screen state, so the turn picked by hand was gone.
        val busy = vm.await { it.report != null && it.applying == null }
        assertEquals("A scan is running. Nothing was rotated; try again when it finishes.", busy.report!!.note)
        assertTrue(busy.pages.any { it.key == unsure && it.turn == 180 })
        assertTrue(rotated.isEmpty())
        lock.release()
    }

    @Test
    fun `full size opens on Space, keeps up with the keys and closes`() = runTest {
        val vm = viewModel()
        val first = flaggedFolder(vm)
        val (sure, unsure) = first.pages.map { it.key }

        vm.onAction(RotationAction.ToggleFullSize)
        assertTrue(vm.await { it.fullSize }.largePreview.not(), "the side panel's size is separate")
        vm.onAction(RotationAction.SelectNext)
        vm.onAction(RotationAction.TurnSelected(90))
        var state = vm.await { it.selected?.key == unsure && it.selected?.turn == 90 }
        assertTrue(state.fullSize, "browsing and turning keep it open")
        assertEquals(90, state.pages.first { it.key == sure }.turn, "only the shown page turned")

        vm.onAction(RotationAction.CloseFullSize)
        assertEquals(unsure, vm.await { !it.fullSize }.selected?.key)
        vm.onAction(RotationAction.ToggleFullSize)
        vm.await { it.fullSize }
        vm.onAction(RotationAction.ToggleFullSize)
        vm.await { !it.fullSize }
    }

    @Test
    fun `a page marked correct without a turn is not listed again after rotating`() = runTest {
        val vm = viewModel()
        val first = flaggedFolder(vm)
        val unsure = first.pages[1].key
        assertEquals(0, first.pages[1].turn)

        vm.onAction(RotationAction.AcceptPage(unsure))
        vm.await { s -> s.pages.find { it.key == unsure }?.checked == true }
        vm.onAction(RotationAction.Rotate)
        vm.await { it.confirm != null }
        vm.onAction(RotationAction.ConfirmRotate)
        vm.await { it.report != null }

        // Both gone: the turned file is settled, the unturned one was kept as it is.
        vm.await { it.pages.isEmpty() && it.status == RotationStatus.Ready }
    }

    @Test
    fun `cancelling the confirmation changes nothing`() = runTest {
        val vm = viewModel()
        flaggedFolder(vm)
        vm.onAction(RotationAction.Rotate)
        vm.await { it.confirm != null }

        vm.onAction(RotationAction.CancelRotate)

        assertNull(vm.await { it.confirm == null }.confirm)
        assertTrue(rotated.isEmpty())
    }

    @Test
    fun `dismiss all leaves the files and lists nothing`() = runTest {
        val vm = viewModel()
        flaggedFolder(vm)

        vm.onAction(RotationAction.DismissAll)

        val state = vm.await { it.pages.isEmpty() }
        assertEquals("Dismissed 2 pages. Nothing was changed on disk.", state.message)
        assertTrue(rotated.isEmpty())
    }

    @Test
    fun `turned off check, turned on from the tab`() = runTest {
        png("a.png", "sideways")
        val id = addFolder(ScanOptions(checkRotation = false))
        service.start()
        val vm = viewModel()
        scan(id)
        assertEquals("—", rotationCount(vm.await { it.status == RotationStatus.CheckOff }))

        vm.onAction(RotationAction.TurnOnCheck)

        vm.await { it.pages.size == 1 && it.status == RotationStatus.Ready }
        assertTrue(db.folders.folder(id)!!.options.checkRotation)
    }

    @Test
    fun `without Tesseract nothing is checked`() = runTest {
        detectorInstalled = false
        png("a.png", "sideways")
        val id = addFolder()
        service.start()
        val vm = viewModel()
        scan(id)

        val state = vm.await { it.status == RotationStatus.NoDetector }
        assertTrue(state.pages.isEmpty())
        assertEquals("—", rotationCount(state))
    }
}
