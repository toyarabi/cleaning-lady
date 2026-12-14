package cleaninglady.feature.cleaning

import cleaninglady.core.model.value.FileHash
import cleaninglady.core.filesystem.PdfBoxPages
import cleaninglady.core.filesystem.JvmFilePreviewer
import cleaninglady.core.filesystem.FileOpener
import cleaninglady.core.testing.Watching
import cleaninglady.core.testing.DeletingTrash
import cleaninglady.core.testing.InMemorySettings
import cleaninglady.core.testing.ScannedFolder
import cleaninglady.core.testing.await
import cleaninglady.core.testing.classify
import cleaninglady.core.testing.hashOfText
import cleaninglady.core.testing.sha256Hex
import cleaninglady.core.testing.write
import cleaninglady.core.model.SortMode
import cleaninglady.core.filesystem.FolderPaths
import cleaninglady.core.filesystem.NioFileTransfer
import cleaninglady.core.filesystem.NioFolderWalker
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.sorting.SortService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CleaningViewModelTest {
    /** Main, the database, the app scope and IO: one thread, virtual time. */
    private val dispatcher = StandardTestDispatcher()

    /** Collects the screen's state, as the app does while it is shown. */
    private val watching = Watching(dispatcher)
    private val folder = ScannedFolder(dispatcher)
    private val inbox = folder.root
    private val inbox2: Path = Files.createTempDirectory("Inbox2")
    private val archive: Path = Files.createTempDirectory("Archive")
    private val db = folder.db
    private val scanner = folder.scanner
    private val settings = InMemorySettings(ClassificationSettings(destination = FolderPaths.normalize(archive.toString())))
    private val trash = DeletingTrash()
    private val service = SortService(
        db.folders, db.files, db.classifications, db.filings, settings, NioFolderWalker(), Sha256FileHasher(ioDispatcher = dispatcher), NioFileTransfer(), trash,
        scanner, folder.lock, dispatcher, FolderPaths::normalize, clock = { 1_000L }, leftOut = db.leftOut,
        // The test's documents are ".pdf"; anything else is an "other file".
        readable = { _, extension -> extension == "pdf" },
    )
    private val selection = FolderSelection()
    private lateinit var vm: CleaningViewModel

    /** What "Open" handed to the system. */
    private val opened = mutableListOf<String>()
    private val opener = object : FileOpener {
        override fun open(root: String, relPath: String) { opened += relPath }
        override fun reveal(root: String, relPath: String) { opened += "reveal $relPath" }
    }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        watching.stop()
        Dispatchers.resetMain()
        folder.close()
        inbox2.toFile().deleteRecursively()
        archive.toFile().deleteRecursively()
    }

    private fun write(root: Path, rel: String, text: String) = root.write(rel, text)

    private fun classify(text: String, type: DocumentType, date: LocalDate?, confirmed: Boolean = true) = db.classify(text, type, date, confirmed)

    /** An invoice (twice), an official letter already archived, a medical note not confirmed. */
    private suspend fun start() {
        write(inbox, "faktura.pdf", "F")
        write(inbox, "copies/faktura kopia.pdf", "F")
        Files.setLastModifiedTime(inbox.resolve("faktura.pdf"), FileTime.fromMillis(1_000_000))
        write(inbox, "pismo.pdf", "O")
        write(inbox, "wyniki.pdf", "M")
        write(archive, "Official/2025-01/pismo z urzedu.pdf", "O")
        val id = folder.addAndScan()
        classify("F", DocumentType("INVOICE"), LocalDate(2026, 3, 4))
        classify("O", DocumentType("OFFICIAL"), LocalDate(2025, 1, 2))
        classify("M", DocumentType("MEDICAL"), LocalDate(2026, 1, 1), confirmed = false)
        selection.select(id)
        vm = newViewModel()
    }

    /** A fresh screen on the same database, as after a restart. */
    private fun newViewModel(autoDryRun: Boolean = false) =
        CleaningViewModel(db.files, db.classifications, service, db.sortChoices, selection, settings.classification, dispatcher, displayPath = { it }, clock = { 0L }, autoDryRun = autoDryRun,
            previewer = JvmFilePreviewer(ioDispatcher = dispatcher), pdfPages = PdfBoxPages(dispatcher), opener = opener).also { watching.watch(it.state) }

    private suspend fun await(what: (CleaningState) -> Boolean): CleaningState = vm.state.await(what = what)

    private fun CleaningState.statuses() = rows.associate { it.key to it.status }

    @Test
    fun opensWithADryRunAlreadyDone() = runTest {
        start()
        vm = newViewModel(autoDryRun = true)
        val dry = await { it.dryRun != null }
        assertEquals(RowStatus.Conflict("Already there · you choose", resolvable = true), dry.statuses()["pismo.pdf"])
    }

    @Test
    fun previewDryRunAndMove() = runTest {
        start()
        val preview = await { it.rows.size == 4 }
        assertEquals("3 files to check against the archive. Dry run shows which are new.", preview.summary)
        assertEquals(3, preview.readyCount)
        assertEquals(3, vm.readyCount.await { it == 3 })
        // No number before a dry run: the archive isn't read yet.
        assertEquals("Move files", preview.runLabel)
        assertTrue(preview.modeText.startsWith("Move · files leave "))
        assertEquals(RowStatus.Held("Not confirmed"), preview.statuses()["wyniki.pdf"])
        assertEquals(FileHash(sha256Hex("M")), preview.rows.first { it.key == "wyniki.pdf" }.reviewHash)

        vm.onAction(CleaningAction.DryRun)
        val dry = await { it.dryRun != null }
        assertEquals(DryRunSummary("00:00", new = 1, alreadyThere = 1, twice = 1), dry.dryRun!!.copy(at = "00:00"))
        assertEquals(RowStatus.WillFile("New"), dry.statuses()["faktura.pdf"])
        assertEquals(RowStatus.Conflict("Already there · you choose", resolvable = true), dry.statuses()["pismo.pdf"])
        assertEquals(PathStyle.STRUCK, dry.rows.first { it.key == "pismo.pdf" }.destinationStyle)
        assertTrue(dry.trashLine!!.endsWith(" files go to the Trash"))
        assertEquals(null, dry.splitLine)
        assertEquals("Move 1 file", dry.runLabel)

        vm.onAction(CleaningAction.Run)
        val done = await { it.done != null && it.run == null }
        assertEquals("1 file moved · 2 to Trash", done.done!!.text)
        assertEquals(RowStatus.Filed("Moved"), done.statuses()["faktura.pdf"])
        assertEquals(RowStatus.Settled("Moved to Trash"), done.statuses()["copies/faktura kopia.pdf"])
        assertTrue(Files.exists(archive.resolve("Invoice/2026-03/faktura__${sha256Hex("F").take(8)}.pdf")))

        vm.onAction(CleaningAction.Undo)
        val undone = await { it.statuses()["faktura.pdf"] == RowStatus.Settled("Put back") }
        assertEquals(false, undone.done!!.canUndo)
        assertEquals("F", Files.readString(inbox.resolve("faktura.pdf")))
    }

    @Test
    fun onlyTheCheckedTypesAreListedAndFiled() = runTest {
        start()
        await { it.rows.size == 4 }
        vm.onAction(CleaningAction.ToggleAll)
        vm.onAction(CleaningAction.ToggleType(DocumentType("OFFICIAL")))
        val official = await { it.rows.size == 1 }
        assertEquals("1 file to check against the archive in 1 of ${DocumentType.entries.size} types. Dry run shows which are new.", official.summary)
        assertEquals(1, vm.readyCount.await { it == 1 })
        vm.onAction(CleaningAction.Run)
        await { it.done != null && it.run == null }
        assertTrue(Files.exists(inbox.resolve("faktura.pdf")))
        assertTrue(!Files.exists(inbox.resolve("pismo.pdf")))
    }

    @Test
    fun aFileAlreadyArchivedCanUseItsNewLocation() = runTest {
        start()
        await { it.rows.size == 4 }
        vm.onAction(CleaningAction.DryRun)
        await { it.dryRun != null }
        vm.onAction(CleaningAction.ToggleResolve("pismo.pdf"))
        val open = await { it.rows.first { r -> r.key == "pismo.pdf" }.resolve?.open == true }
        val resolve = open.rows.first { it.key == "pismo.pdf" }.resolve!!
        assertEquals(false, resolve.useNew)
        assertEquals(PathLine("Official/2025-01/pismo z urzedu.pdf", LineKind.KEPT), resolve.keep.first())
        assertEquals(PathLine("Official/2025-01/pismo z urzedu.pdf → Trash", LineKind.TRASHED), resolve.replace.last())
        assertEquals(null, resolve.blocked)

        vm.onAction(CleaningAction.Choose("pismo.pdf", useNew = true))
        val chosen = await { it.statuses()["pismo.pdf"] == RowStatus.Conflict("Replace archived", resolvable = true) }
        assertEquals(1, chosen.dryRun!!.archivedToTrash)
        assertEquals("Move 2 files", chosen.runLabel)
        assertEquals("1 new · 1 replaces an archived copy", chosen.splitLine)
        assertTrue(chosen.trashLine!!.endsWith(" file goes to the Trash"))

        vm.onAction(CleaningAction.Run)
        val done = await { it.done != null && it.run == null }
        assertEquals("1 file moved · 1 replaced in archive · 2 to Trash", done.done!!.text)
        assertEquals(RowStatus.Filed("Replaced"), done.statuses()["pismo.pdf"])
        assertTrue(Files.exists(archive.resolve("Official/2025-01/pismo__${sha256Hex("O").take(8)}.pdf")))
        assertTrue(!Files.exists(archive.resolve("Official/2025-01/pismo z urzedu.pdf")))
    }

    @Test
    fun theChoiceIsKeptAfterARestartAndDoneWithOnceCarriedOut() = runTest {
        start()
        await { it.rows.size == 4 }
        vm.onAction(CleaningAction.DryRun)
        await { it.dryRun != null }
        vm.onAction(CleaningAction.Choose("pismo.pdf", useNew = true))
        await { it.statuses()["pismo.pdf"] == RowStatus.Conflict("Replace archived", resolvable = true) }

        // Restart: the dry run is done again by itself and the choice is back.
        vm = newViewModel(autoDryRun = true)
        val back = await { it.dryRun != null && it.statuses()["pismo.pdf"] == RowStatus.Conflict("Replace archived", resolvable = true) }
        assertEquals(true, back.rows.first { it.key == "pismo.pdf" }.resolve!!.useNew)

        vm.onAction(CleaningAction.Run)
        val done = await { it.done != null && it.run == null }
        assertEquals(RowStatus.Filed("Replaced"), done.statuses()["pismo.pdf"])
        db.sortChoices.observeUseNew(selection.selectedId.value!!).await { it.isEmpty() }
    }

    @Test
    fun keysPressedInARowActOnWhatThePreviousOneDid() = runTest {
        start()
        await { it.rows.size == 4 }
        vm.onAction(CleaningAction.DryRun)
        val dry = await { it.dryRun != null }
        val keys = dry.rows.filter { it.focusable }.map { it.key }
        val at = keys.indexOf("pismo.pdf")
        val from = if (at > 0) at - 1 else at + 1
        vm.onAction(CleaningAction.Focus(keys[from]))
        await { s -> s.rows.any { it.key == keys[from] && it.focused } }

        // ↓ onto the choice, → and Enter at once: the arrow was dropped before the choice showed as open.
        vm.onAction(CleaningAction.MoveFocus(at - from))
        vm.onAction(CleaningAction.PickWithArrow(useNew = true))
        vm.onAction(CleaningAction.ConfirmFocus)
        await { it.statuses()["pismo.pdf"] == RowStatus.Conflict("Replace archived", resolvable = true) }
    }

    @Test
    fun otherFilesHaveTheirOwnCheckbox() = runTest {
        write(inbox, "kasprowy.zip", "Z")
        write(inbox, "empty.txt", "")
        start()
        await { it.rows.any { r -> r.key == "kasprowy.zip" } }
        vm.onAction(CleaningAction.DryRun)
        val dry = await { it.dryRun != null }
        assertEquals(RowStatus.WillFile("New"), dry.statuses()["kasprowy.zip"])
        assertEquals("other/kasprowy.zip", dry.rows.first { it.key == "kasprowy.zip" }.destination)
        assertTrue(dry.rows.first { it.key == "kasprowy.zip" }.other)
        assertEquals(RowStatus.ToTrash("Empty · to Trash"), dry.statuses()["empty.txt"])
        // wyniki.pdf isn't confirmed: warned about before filing.
        assertEquals(HeldWarning(1, listOf("Not confirmed" to 1)), dry.heldWarning)
        // The zip is filed, the empty file goes to the Trash.
        assertEquals(OthersCheck(true, 2), dry.others)
        assertEquals("Move 2 files", dry.runLabel)

        vm.onAction(CleaningAction.ToggleOthers)
        val off = await { !it.others.checked }
        assertTrue(off.rows.none { it.other })
        assertEquals(false, off.allChecked)
        assertEquals("Move 1 file", off.runLabel)

        vm.onAction(CleaningAction.ToggleAll)
        val on = await { it.others.checked }
        assertTrue(on.allChecked)
    }

    @Test
    fun aFileHeldInOneRunIsFiledOnceConfirmed() = runTest {
        start()
        await { it.rows.size == 4 }
        vm.onAction(CleaningAction.DryRun)
        await { it.dryRun != null }
        vm.onAction(CleaningAction.Run)
        val first = await { it.done != null && it.run == null }
        assertEquals(RowStatus.Held("Not confirmed"), first.statuses()["wyniki.pdf"])

        // Confirmed afterwards (a bug: the next run left it out as "done" in the last one).
        db.classifications.confirm(hashOfText("M"))
        await { it.rows.any { r -> r.key == "wyniki.pdf" && r.status is RowStatus.WillFile } }
        vm.onAction(CleaningAction.DryRun)
        val dry = await { it.dryRun != null && it.statuses()["wyniki.pdf"] == RowStatus.WillFile("New") }
        assertEquals("Move 1 file", dry.runLabel)
        vm.onAction(CleaningAction.Run)
        val second = await { it.statuses()["wyniki.pdf"] == RowStatus.Filed("Moved") }
        assertTrue(second.run == null || second.run!!.total == 1)
    }

    @Test
    fun aSkippedFileCanBePreviewedByClickingItsName() = runTest {
        write(inbox, "empty.txt", "")
        start()
        // Copy: the empty file is held, not sent to the Trash.
        settings.saveClassification(settings.classification.value.copy(mode = SortMode.COPY))
        await { it.statuses()["empty.txt"] == RowStatus.Held("Empty file") }
        vm.onAction(CleaningAction.Preview("empty.txt"))
        val shown = await { it.quickLook != null }
        assertEquals("empty.txt", shown.quickLook!!.name)
        assertTrue(shown.quickLookDetails.contains("empty file, 0 bytes"))
        vm.onAction(CleaningAction.CloseQuickLook)
        await { it.quickLook == null }

        // A click on another row only selects it.
        vm.onAction(CleaningAction.Focus("wyniki.pdf"))
        val focused = await { s -> s.rows.any { it.key == "wyniki.pdf" && it.focused } }
        assertEquals(null, focused.quickLook)
    }

    @Test
    fun aRunInOneFolderDoesNotCountForAnotherAndUndoPutsEachFileBackInItsOwnFolder() = runTest {
        start()
        val first = selection.selectedId.value!!
        // A second folder with a file at the same path, different content.
        write(inbox2, "faktura.pdf", "F2")
        val second = db.folders.add(FolderPaths.normalize(inbox2.toString()), ScanOptions(), now = 1).id
        folder.scan(second)
        classify("F2", DocumentType("INVOICE"), LocalDate(2026, 4, 5))

        await { it.rows.size == 4 }
        vm.onAction(CleaningAction.ToggleAll)
        vm.onAction(CleaningAction.ToggleType(DocumentType("INVOICE")))
        vm.onAction(CleaningAction.Run)
        await { it.statuses()["faktura.pdf"] == RowStatus.Filed("Moved") && it.run == null }

        // Bug: the other folder's faktura.pdf showed "Moved" and was never filed.
        selection.select(second)
        val other = await { it.rows.map { r -> r.key } == listOf("faktura.pdf") }
        assertTrue(other.statuses()["faktura.pdf"] !is RowStatus.Filed, "${other.statuses()}")
        assertEquals(null, other.done)
        vm.onAction(CleaningAction.Run)
        await { it.statuses()["faktura.pdf"] == RowStatus.Filed("Moved") && it.run == null }
        assertTrue(Files.exists(archive.resolve("Invoice/2026-04/faktura__${sha256Hex("F2").take(8)}.pdf")))

        // Undo here puts back only this folder's file, into this folder.
        vm.onAction(CleaningAction.Undo)
        await { it.statuses()["faktura.pdf"] == RowStatus.Settled("Put back") }
        assertEquals("F2", Files.readString(inbox2.resolve("faktura.pdf")))
        assertTrue(Files.exists(archive.resolve("Invoice/2026-03/faktura__${sha256Hex("F").take(8)}.pdf")))

        // The first folder still has its own last run to undo.
        selection.select(first)
        val back = await { it.statuses()["faktura.pdf"] == RowStatus.Filed("Moved") }
        assertEquals(true, back.done!!.canUndo)
        vm.onAction(CleaningAction.Undo)
        await { it.statuses()["faktura.pdf"] == RowStatus.Settled("Put back") }
        assertEquals("F", Files.readString(inbox.resolve("faktura.pdf")))
    }
}
