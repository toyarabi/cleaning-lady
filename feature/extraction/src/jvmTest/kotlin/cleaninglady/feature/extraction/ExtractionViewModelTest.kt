package cleaninglady.feature.extraction

import cleaninglady.core.model.FileKind
import cleaninglady.core.model.FileChecks
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.flow.StateFlow
import cleaninglady.core.model.CheckAction
import cleaninglady.core.testing.Watching
import cleaninglady.core.testing.ScannedFolder
import cleaninglady.core.testing.await
import cleaninglady.core.testing.pngBytes
import cleaninglady.core.testing.write
import kotlinx.coroutines.flow.MutableStateFlow
import cleaninglady.core.model.ExtractionSettings
import cleaninglady.core.extraction.ExtractionService
import cleaninglady.core.extraction.TextExtraction
import cleaninglady.core.extraction.TextExtractor
import cleaninglady.core.filesystem.FileOpener
import cleaninglady.core.filesystem.JvmFilePreviewer
import cleaninglady.core.filesystem.PdfBoxPages
import cleaninglady.core.designsystem.component.QuickLookContent
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.JobState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ExtractionViewModelTest {
    /** Main, the database, the app scope and IO: one thread, virtual time. */
    private val dispatcher = StandardTestDispatcher()

    /** Collects the screen's state, as the app does while it is shown. */
    private val watching = Watching(dispatcher)

    private val folder = ScannedFolder(dispatcher)
    private val root = folder.root
    private val path = folder.path
    private val db = folder.db
    private val appScope = folder.scope
    private val selection = FolderSelection()

    /** Files whose name starts with "slow" wait for [gate]. */
    private val gate = CompletableDeferred<Unit>()
    private val slowStarted = CompletableDeferred<Unit>()

    /** Reads every PDF as "Text of <path>", so the tests don't need real PDFs. */
    private val fakeExtractor = object : TextExtractor {
        override val method = ExtractionMethod.PDF_TEXT_LAYER
        override val fileTypes = setOf(FileType.PDF)
        override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
            if (target.relPath.startsWith("slow")) {
                slowStarted.complete(Unit)
                gate.await()
            }
            return TextExtraction.Text("Text of ${target.relPath}", pageCount = 1, truncated = false)
        }
    }
    private fun service(vararg extractors: TextExtractor, settings: StateFlow<ExtractionSettings> = MutableStateFlow(ExtractionSettings())) =
        ExtractionService(db.folders, db.extractions, extractors.toList(), appScope, dispatcher, { dispatcher.scheduler.currentTime }, settings, leftOut = db.leftOut)
    private val extraction = service(fakeExtractor)

    private val opened = mutableListOf<String>()
    private var openFails = false
    private val fakeOpener = object : FileOpener {
        override fun open(root: String, relPath: String) {
            if (openFails) throw AccessDeniedException(relPath)
            opened += "open $relPath"
        }

        override fun reveal(root: String, relPath: String) {
            opened += "reveal $relPath"
        }
    }

    private fun viewModel(service: ExtractionService = extraction) = ExtractionViewModel(
        db.folders, db.files, db.extractions, service, JvmFilePreviewer(ioDispatcher = dispatcher), PdfBoxPages(dispatcher), fakeOpener, selection, dispatcher,
        displayPath = { it.replace(path, "~/Inbox") }, timeZone = TimeZone.UTC, checks = FileChecks(), leftOutStore = db.leftOut,
    ).also { watching.watch(it.state) }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        watching.stop()
        Dispatchers.resetMain()
        gate.complete(Unit)
        folder.close()
    }

    private fun write(rel: String, text: String) = folder.write(rel, text, modifiedAt = SEP_2_2026_1412)

    private fun pdf(rel: String) = write(rel, "%PDF-1.4 $rel")

    /** A PNG signature, which is all the scan looks at; each file differs so it's its own content. */
    private fun png(rel: String) = root.write(rel, pngBytes(rel), modifiedAt = SEP_2_2026_1412)

    /** Adds and selects the folder, then scans it. */
    private suspend fun scannedFolder(): Long {
        val id = folder.addFolder(now = System.currentTimeMillis())
        selection.select(id)
        folder.scan(id)
        return id
    }

    private suspend fun ExtractionViewModel.awaitState(predicate: (ExtractionState) -> Boolean): ExtractionState =
        state.await(what = predicate)

    private fun ExtractionState.row(name: String) = rows.single { it.name == name }

    @Test
    fun aPdfWithPagesThatNeedOcrShowsItUntilItsOcrIsDoneAndCountsAsRemaining() = runTest {
        pdf("scan.pdf")
        pdf("text.pdf")
        /** Files named "scan…" get page 2 of 3 marked; OCR waits for [gate] and is then stored. */
        val marking = object : TextExtractor {
            override val method = ExtractionMethod.PDF_TEXT_LAYER
            override val fileTypes = setOf(FileType.PDF)
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction =
                TextExtraction.Text("Layer of ${target.relPath}", pageCount = 3, truncated = false, ocrPages = if (target.relPath.startsWith("scan")) listOf(2) else emptyList())
        }
        val ocr = object : TextExtractor {
            override val method = ExtractionMethod.PDF_OCR
            override val fileTypes = setOf(FileType.PDF)
            override val followUpOf = ExtractionMethod.PDF_TEXT_LAYER
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                slowStarted.complete(Unit)
                gate.await()
                return TextExtraction.Text("Full text of ${target.relPath}", pageCount = 3, truncated = false)
            }
        }
        val service = service(marking, ocr)
        val vm = viewModel(service)
        scannedFolder()
        vm.awaitState { it.rows.size == 2 }
        service.request(db.folders.folders().single().id, setOf(db.files.files(db.folders.folders().single().id).single { it.relPath == "scan.pdf" }.fileHash!!))
        // Its text layer is stored with the mark, the OCR step is running.
        slowStarted.await()
        val reading = vm.awaitState { it.row("scan.pdf").status == ContentStatus.Extracting && it.row("scan.pdf").method == ExtractionMethod.PDF_OCR }
        assertEquals(ExtractionMethod.PDF_OCR, reading.row("scan.pdf").method)

        service.cancel()
        val marked = vm.awaitState { it.row("scan.pdf").status is ContentStatus.NeedsOcr }
        assertEquals(ContentStatus.NeedsOcr(pages = 1, pageCount = 3, chars = "Layer of scan.pdf".length.toLong()), marked.row("scan.pdf").status)
        assertEquals(0 to 2, marked.panel.extractedFiles to marked.panel.remainingFiles)

        gate.complete(Unit)
        vm.onAction(ExtractionAction.ExtractAll)
        val done = vm.awaitState { it.panel.remainingFiles == 0 && it.panel.run == null }
        assertEquals(ContentStatus.Extracted("Full text of scan.pdf".length.toLong(), 3), done.row("scan.pdf").status)
        assertEquals(ExtractionMethod.PDF_OCR, done.row("scan.pdf").method)
        assertEquals(ContentStatus.Extracted("Layer of text.pdf".length.toLong(), 3), done.row("text.pdf").status)
        vm.onAction(ExtractionAction.SelectFile(done.row("scan.pdf").id))
        val detail = vm.awaitState { (it.detail?.text as? DetailText.Loaded)?.fullText == "Full text of scan.pdf" }
        assertEquals(ExtractionMethod.PDF_OCR, (detail.detail?.text as DetailText.Loaded).method)
    }

    @Test
    fun `why files were skipped is shown until a run skips nothing`() = runTest {
        pdf("invoice.pdf")
        var ollamaRunning = false
        val ocr = object : TextExtractor {
            override val method = ExtractionMethod.GLM_OCR
            override val fileTypes = setOf(FileType.PDF)
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                if (!ollamaRunning) throw IllegalStateException("Ollama isn’t running at http://localhost:11434")
                return TextExtraction.Text("text", pageCount = null, truncated = false)
            }
        }
        val service = service(ocr)
        scannedFolder()
        val vm = viewModel(service)
        vm.awaitState { it.rows.isNotEmpty() }

        vm.onAction(ExtractionAction.ExtractAll)

        val skipped = vm.awaitState { it.panel.problem != null && it.panel.run == null }
        assertEquals("Ollama isn’t running at http://localhost:11434", skipped.panel.problem)
        assertEquals(ContentStatus.NotExtracted, skipped.row("invoice.pdf").status)
        assertEquals(ExtractionMethod.GLM_OCR, skipped.row("invoice.pdf").method)

        ollamaRunning = true
        vm.onAction(ExtractionAction.ExtractAll)

        val done = vm.awaitState { it.row("invoice.pdf").status is ContentStatus.Extracted }
        assertNull(vm.awaitState { it.panel.run == null && it.panel.problem == null }.panel.problem)
        assertEquals(1, done.panel.extractedFiles)
    }

    @Test
    fun `only supported files can be extracted and nothing runs by itself`() = runTest {
        pdf("invoice.pdf")
        pdf("bank/statement.pdf")
        write("notes.txt", "notes")
        scannedFolder()
        val vm = viewModel()

        val state = vm.awaitState { it.rows.size == 3 }
        assertEquals("~/Inbox", state.folderPath)
        assertEquals(ContentStatus.NotExtracted, state.row("invoice.pdf").status)
        assertEquals(ContentStatus.NotExtracted, state.row("statement.pdf").status)
        assertEquals(ContentStatus.NotSupported, state.row("notes.txt").status)
        assertEquals(ExtractionPanel(totalFiles = 3, supportedFiles = 2, extractedFiles = 0, supportedTypes = "PDF"), state.panel)
        assertEquals(
            listOf("All files" to 3, "Documents" to 2, "Images" to 0, "Text" to 1, "Archives" to 0, "Audio & video" to 0, "Unknown" to 0),
            state.categories.map { it.label to it.count },
        )

        advanceUntilIdle()
        assertEquals(JobState.Idle, extraction.state.value)
        // Extract on an unsupported file does nothing.
        vm.onAction(ExtractionAction.Extract(state.row("notes.txt").id))
        advanceUntilIdle()
        assertEquals(JobState.Idle, extraction.state.value)
    }

    @Test
    fun `a hidden screen stops reading the folder and catches up when shown again`() = runTest {
        pdf("a.pdf")
        val id = scannedFolder()
        val vm = viewModel()
        vm.awaitState { it.rows.size == 1 }

        // Another screen is shown: after 5 s this one stops, so a scan doesn't reload it.
        watching.stop()
        advanceTimeBy(6_000)
        pdf("b.pdf")
        folder.scan(id)
        advanceUntilIdle()
        assertEquals(1, vm.state.value.rows.size)

        val shownAgain = Watching(dispatcher)
        try {
            shownAgain.watch(vm.state)
            assertEquals(listOf("a.pdf", "b.pdf"), vm.awaitState { it.rows.size == 2 }.rows.map { it.name }.sorted())
        } finally {
            shownAgain.stop()
        }
    }

    @Test
    fun `extracting one file reads only that file and shows its text`() = runTest {
        pdf("a.pdf")
        pdf("b.pdf")
        scannedFolder()
        val vm = viewModel()
        val b = vm.awaitState { it.rows.size == 2 }.row("b.pdf")

        vm.onAction(ExtractionAction.Extract(b.id))

        val state = vm.awaitState { (it.detail?.text as? DetailText.Loaded) != null }
        assertEquals(b.id, state.detail!!.row.id)
        assertEquals(ContentStatus.Extracted(chars = "Text of b.pdf".length.toLong(), pageCount = 1), state.row("b.pdf").status)
        assertEquals(ContentStatus.NotExtracted, state.row("a.pdf").status)
        assertEquals("Text of b.pdf", (state.detail.text as DetailText.Loaded).fullText)
        assertEquals(1, state.panel.extractedFiles)
        assertEquals("~/Inbox/b.pdf", state.detail.path)
        assertEquals("application/pdf", state.detail.mimeType)
        assertEquals("2026-09-02 14:12", state.detail.modifiedLabel)
    }

    @Test
    fun `start extraction reads the remaining files and shows queued and running ones`() = runTest {
        pdf("a.pdf")
        pdf("slow.pdf")
        pdf("z.pdf")
        scannedFolder()
        val vm = viewModel()
        vm.awaitState { it.rows.size == 3 }

        vm.onAction(ExtractionAction.ExtractAll)
        slowStarted.await()

        val running = vm.awaitState { it.row("slow.pdf").status == ContentStatus.Extracting && it.row("z.pdf").status == ContentStatus.Queued(1) }
        assertEquals(
            RunProgress(position = 2, total = 3, fraction = 1 / 3f, currentFile = "${root.fileName}/slow.pdf", nextFile = "z.pdf", currentId = running.row("slow.pdf").id),
            running.panel.run,
        )
        // slow.pdf is being read and z.pdf waits: the ring's second arc.
        assertEquals(2, running.panel.pendingFiles)
        gate.complete(Unit)

        val done = vm.awaitState { it.panel.extractedFiles == 3 && it.panel.run == null }
        assertTrue(done.rows.all { it.status is ContentStatus.Extracted })
    }

    @Test
    fun `an extractor limited to some extensions supports only those files of its type`() = runTest {
        // A ZIP signature, which is all the scan looks at.
        write("budget.xlsx", "PK\u0003\u0004 budget")
        write("tool.jar", "PK\u0003\u0004 tool")
        val office = object : TextExtractor {
            override val method = ExtractionMethod.OFFICE_DOCUMENT
            override val fileTypes = setOf(FileType.ZIP)
            override val extensions = setOf("xlsx")
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction =
                TextExtraction.Text("Text of ${target.relPath}", pageCount = null, truncated = false)
        }
        val service = service(office)
        scannedFolder()
        val vm = viewModel(service)

        val state = vm.awaitState { it.rows.size == 2 }
        assertEquals(ContentStatus.NotExtracted, state.row("budget.xlsx").status)
        assertEquals(ExtractionMethod.OFFICE_DOCUMENT, state.row("budget.xlsx").method)
        assertEquals(ContentStatus.NotSupported, state.row("tool.jar").status)
        assertEquals(ExtractionPanel(totalFiles = 2, supportedFiles = 1, extractedFiles = 0, supportedTypes = "Office"), state.panel)

        vm.onAction(ExtractionAction.ExtractAll)
        val done = vm.awaitState { it.panel.extractedFiles == 1 && it.panel.run == null }
        assertEquals(ContentStatus.NotSupported, done.row("tool.jar").status)
    }

    @Test
    fun `a file type turned off in settings shows as turned off until turned on again`() = runTest {
        write("budget.xlsx", "PK\u0003\u0004 budget")
        val office = object : TextExtractor {
            override val method = ExtractionMethod.OFFICE_DOCUMENT
            override val fileTypes = setOf(FileType.ZIP)
            override val extensions = setOf("xlsx")
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction =
                TextExtraction.Text("Text of ${target.relPath}", pageCount = null, truncated = false)
        }
        val settings = MutableStateFlow(ExtractionSettings(officeDocuments = false))
        val service = service(office, settings = settings)
        scannedFolder()
        val vm = viewModel(service)

        val off = vm.awaitState { it.rows.size == 1 }
        assertEquals(ContentStatus.TurnedOff, off.row("budget.xlsx").status)
        assertEquals(0, off.panel.supportedFiles)

        settings.value = ExtractionSettings()
        vm.awaitState { it.rows.singleOrNull()?.status == ContentStatus.NotExtracted }
        vm.onAction(ExtractionAction.ExtractAll)
        vm.awaitState { it.panel.extractedFiles == 1 && it.panel.run == null }

        // Turned off again: the text read meanwhile stays.
        settings.value = ExtractionSettings(officeDocuments = false)
        val kept = vm.awaitState { it.panel.supportedFiles == 0 }
        assertIs<ContentStatus.Extracted>(kept.row("budget.xlsx").status)
    }

    @Test
    fun `extracting all covers only the filter's files that have no result yet`() = runTest {
        pdf("a.pdf")
        listOf("p1.png", "p2.png", "p3.png").forEach { png(it) }
        val read = java.util.Collections.synchronizedList(mutableListOf<String>())
        val images = object : TextExtractor {
            override val method = ExtractionMethod.GLM_OCR
            override val fileTypes = setOf(FileType.PNG)
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                read += target.relPath
                return TextExtraction.Text("Text of ${target.relPath}", pageCount = null, truncated = false)
            }
        }
        val service = service(fakeExtractor, images)
        scannedFolder()
        val vm = viewModel(service)
        val all = vm.awaitState { it.rows.size == 4 }
        vm.onAction(ExtractionAction.Extract(all.row("p1.png").id))
        vm.awaitState { it.row("p1.png").status is ContentStatus.Extracted && it.panel.run == null }

        vm.onAction(ExtractionAction.Open(FileFilter.Category(FileCategory.IMAGES)))
        val filtered = vm.awaitState { it.filter != FileFilter.All }
        assertEquals(ExtractionPanel(totalFiles = 3, supportedFiles = 3, extractedFiles = 1, filterLabel = "Images", supportedTypes = "PDF, PNG"), filtered.panel)
        vm.onAction(ExtractionAction.ExtractAll)

        val done = vm.awaitState { it.panel.extractedFiles == 3 && it.panel.run == null }
        // p1 already had a result; the PDF isn't shown by the filter.
        assertEquals(listOf("p1.png", "p2.png", "p3.png"), read.toList())
        vm.onAction(ExtractionAction.Open(FileFilter.All))
        val back = vm.awaitState { it.filter == FileFilter.All }
        assertEquals(ContentStatus.NotExtracted, back.row("a.pdf").status)
        assertEquals(3 to 1, back.panel.extractedFiles to back.panel.remainingFiles)
        assertEquals(3, done.rows.size)
    }

    @Test
    fun `stop empties the queue`() = runTest {
        pdf("slow.pdf")
        pdf("z.pdf")
        scannedFolder()
        val vm = viewModel()
        vm.awaitState { it.rows.size == 2 }
        vm.onAction(ExtractionAction.ExtractAll)
        slowStarted.await()

        vm.onAction(ExtractionAction.Stop)

        val stopped = vm.awaitState { it.panel.run == null }
        assertEquals(ContentStatus.NotExtracted, stopped.row("z.pdf").status)
        assertEquals(ContentStatus.NotExtracted, stopped.row("slow.pdf").status)
    }

    @Test
    fun `filters, keyboard selection, and handing the file to the system`() = runTest {
        pdf("a.pdf")
        pdf("receipt.png")
        write("notes.txt", "notes")
        scannedFolder()
        val vm = viewModel()
        val all = vm.awaitState { it.rows.size == 3 }
        assertEquals(1, all.mismatchCount)
        assertEquals("a.pdf", all.detail!!.row.name)

        vm.onAction(ExtractionAction.SelectNext)
        assertEquals(all.rows[1].id, vm.awaitState { it.detail?.row?.id == all.rows[1].id }.detail!!.row.id)

        vm.onAction(ExtractionAction.Open(FileFilter.Mismatches))
        val mismatches = vm.awaitState { it.filter == FileFilter.Mismatches }
        assertEquals(listOf("receipt.png"), mismatches.rows.map { it.name })
        assertEquals(FileKind.DOCUMENT, mismatches.rows.single().kind)

        vm.onAction(ExtractionAction.Open(FileFilter.Category(FileCategory.TEXT)))
        val text = vm.awaitState { it.filter is FileFilter.Category }
        assertEquals("notes.txt", text.detail!!.row.name)

        vm.onAction(ExtractionAction.ShowInFolder)
        vm.onAction(ExtractionAction.OpenFile)
        advanceUntilIdle()
        assertEquals(setOf("reveal notes.txt", "open notes.txt"), opened.toSet())

        openFails = true
        vm.onAction(ExtractionAction.OpenFile)
        assertEquals("Permission denied", vm.awaitState { it.detail?.openError != null }.detail!!.openError)
        // The error belongs to that file: selecting another one clears it.
        vm.onAction(ExtractionAction.Open(FileFilter.All))
        vm.onAction(ExtractionAction.SelectFile(all.rows[0].id))
        assertNull(vm.awaitState { it.detail?.row?.id == all.rows[0].id }.detail!!.openError)
    }

    @Test
    fun `keys pressed in a row act on what the previous one did`() = runTest {
        pdf("a.pdf")
        pdf("b.pdf")
        write("c.txt", "c")
        scannedFolder()
        val vm = viewModel()
        val all = vm.awaitState { it.rows.size == 3 && it.detail != null }
        val first = all.detail!!.row.id

        // Before the screen caught up, the second ↓ started again from the first row.
        vm.onAction(ExtractionAction.SelectNext)
        vm.onAction(ExtractionAction.SelectNext)
        assertEquals(all.rows[2].id, vm.awaitState { it.detail?.row?.id != first }.detail!!.row.id)

        // And Open right after a move opened the file selected before it.
        vm.onAction(ExtractionAction.SelectPrevious)
        vm.onAction(ExtractionAction.OpenFile)
        advanceUntilIdle()
        assertEquals(listOf("open ${all.rows[1].relPath}"), opened)
    }

    @Test
    fun `space opens the quick look on the selected file and arrows keep browsing`() = runTest {
        // Not real PDFs: PDFBox can't read them, so the quick look shows their extracted text.
        pdf("a.pdf")
        pdf("b.pdf")
        scannedFolder()
        val vm = viewModel()
        val a = vm.awaitState { it.rows.size == 2 }.row("a.pdf")
        vm.onAction(ExtractionAction.Extract(a.id))
        vm.awaitState { (it.detail?.text as? DetailText.Loaded) != null }

        vm.onAction(ExtractionAction.ToggleQuickLook)

        val open = vm.awaitState { it.quickLook?.content is QuickLookContent.Page }.quickLook!!
        assertEquals("a.pdf", open.name)
        assertEquals(1, open.position)
        assertEquals(2, open.count)
        assertEquals(listOf("Text of a.pdf"), (open.content as QuickLookContent.Page).lines.map { it.text })
        // Unreadable as a PDF: there is only the text, nothing to switch to.
        assertEquals(false, open.switchable)

        vm.onAction(ExtractionAction.SelectNext)
        val next = vm.awaitState { it.quickLook?.name == "b.pdf" && it.quickLook.content !is QuickLookContent.Loading }.quickLook!!
        assertEquals(2, next.position)
        // Not extracted yet: nothing to show.
        assertEquals(QuickLookContent.None, next.content)

        vm.onAction(ExtractionAction.ToggleQuickLook)
        vm.awaitState { it.quickLook == null }
        vm.onAction(ExtractionAction.ToggleQuickLook)
        vm.awaitState { it.quickLook != null }
        vm.onAction(ExtractionAction.CloseQuickLook)
        vm.awaitState { it.quickLook == null }
    }

    @Test
    fun `re-run reads a file again`() = runTest {
        pdf("a.pdf")
        scannedFolder()
        val vm = viewModel()
        val a = vm.awaitState { it.rows.size == 1 }.rows.single()
        vm.onAction(ExtractionAction.Extract(a.id))
        vm.awaitState { it.panel.extractedFiles == 1 && it.panel.run == null }
        val first = db.extractions.find(a.fileHash, ExtractionMethod.PDF_TEXT_LAYER)!!.extractedAt
        delay(5)

        vm.onAction(ExtractionAction.ExtractAgain(a.id))

        advanceUntilIdle()
        assertTrue(db.extractions.find(a.fileHash, ExtractionMethod.PDF_TEXT_LAYER)!!.extractedAt > first)
        assertIs<ContentStatus.Extracted>(vm.awaitState { it.panel.run == null }.rows.single().status)
    }

    @Test
    fun `extract reads only the checked files, also those the filter hides`() = runTest {
        listOf("a.pdf", "b.pdf", "c.pdf").forEach { pdf(it) }
        png("p.png")
        scannedFolder()
        val vm = viewModel()
        val all = vm.awaitState { it.rows.size == 4 }
        vm.onAction(ExtractionAction.Check(CheckAction.Toggle(all.row("a.pdf").id)))
        vm.onAction(ExtractionAction.Check(CheckAction.Toggle(all.row("c.pdf").id)))
        vm.onAction(ExtractionAction.Open(FileFilter.Category(FileCategory.IMAGES)))
        val checked = vm.awaitState { it.filter != FileFilter.All && it.checkedIds.size == 2 }
        // Neither checked file is shown by the filter; the panel still counts them.
        assertEquals(2, checked.checkedOutside)
        assertEquals(listOf(2, 2, 2), checked.panel.let { listOf(it.checkedFiles, it.checkedSupported, it.checkedRemaining) })

        vm.onAction(ExtractionAction.ExtractAll)

        val done = vm.awaitState { it.panel.checkedRemaining == 0 && it.panel.run == null }
        assertEquals(setOf("a.pdf", "c.pdf"), db.extractions.let { r ->
            db.files.files(db.folders.folders().single().id).filter { r.find(it.fileHash!!, ExtractionMethod.PDF_TEXT_LAYER) != null }.map { it.relPath }.toSet()
        })
        assertEquals(2, done.panel.checkedFiles)
    }

    @Test
    fun `shift range, all shown, invert and clear change the checks`() = runTest {
        listOf("a.pdf", "b.pdf", "c.pdf", "d.pdf").forEach { pdf(it) }
        scannedFolder()
        val vm = viewModel()
        val rows = vm.awaitState { it.rows.size == 4 }.rows

        vm.onAction(ExtractionAction.Check(CheckAction.Toggle(rows[0].id)))
        vm.onAction(ExtractionAction.Check(CheckAction.Toggle(rows[2].id, range = true)))
        assertEquals(rows.take(3).map { it.id }.toSet(), vm.awaitState { it.checkedIds.size == 3 }.checkedIds)

        vm.onAction(ExtractionAction.Check(CheckAction.Invert))
        assertEquals(setOf(rows[3].id), vm.awaitState { it.checkedIds.size == 1 }.checkedIds)

        vm.onAction(ExtractionAction.Check(CheckAction.ToggleAllShown))
        assertEquals(4, vm.awaitState { it.checkedIds.size == 4 }.checkedIds.size)
        vm.onAction(ExtractionAction.Check(CheckAction.ToggleAllShown))
        vm.awaitState { it.checkedIds.isEmpty() }

        vm.onAction(ExtractionAction.Check(CheckAction.ToggleSelected))
        vm.awaitState { it.checkedIds.size == 1 }
        vm.onAction(ExtractionAction.Check(CheckAction.Clear))
        vm.awaitState { it.checkedIds.isEmpty() }
    }

    @Test
    fun `shift and arrow checks the row and the next one and moves on`() = runTest {
        listOf("a.pdf", "b.pdf", "c.pdf").forEach { pdf(it) }
        scannedFolder()
        val vm = viewModel()
        val rows = vm.awaitState { it.rows.size == 3 }.rows

        vm.onAction(ExtractionAction.Check(CheckAction.Extend(1)))
        vm.awaitState { it.detail?.row?.id == rows[1].id }
        vm.onAction(ExtractionAction.Check(CheckAction.Extend(1)))

        // The checks and the selection are two flows: a state can show the new checks before the move.
        val state = vm.awaitState { it.checkedIds.size == 3 && it.detail?.row?.id == rows.last().id }
        assertEquals(rows.map { it.id }.toSet(), state.checkedIds)
    }

    @Test
    fun `shift and arrow back into the checked rows unchecks the row left behind`() = runTest {
        listOf("a.pdf", "b.pdf", "c.pdf").forEach { pdf(it) }
        scannedFolder()
        val vm = viewModel()
        val rows = vm.awaitState { it.rows.size == 3 }.rows

        vm.onAction(ExtractionAction.Check(CheckAction.Extend(1)))
        vm.awaitState { it.detail?.row?.id == rows[1].id }
        vm.onAction(ExtractionAction.Check(CheckAction.Extend(1)))
        vm.awaitState { it.detail?.row?.id == rows[2].id }
        vm.onAction(ExtractionAction.Check(CheckAction.Extend(-1)))

        vm.awaitState { it.detail?.row?.id == rows[1].id && it.checkedIds == setOf(rows[0].id, rows[1].id) }
    }

    @Test
    fun `a select menu entry replaces the checks, with add it keeps them`() = runTest {
        listOf("a.pdf", "b.pdf").forEach { pdf(it) }
        png("p.png")
        scannedFolder()
        val vm = viewModel()
        val rows = vm.awaitState { it.rows.size == 3 }.rows
        val image = rows.single { it.name == "p.png" }.id

        vm.onAction(ExtractionAction.Check(CheckAction.Toggle(image)))
        vm.awaitState { it.checkedIds == setOf(image) }
        vm.onAction(ExtractionAction.Check(CheckAction.Where("kind:DOCUMENTS", add = false)))
        // The exact set: "image not checked" was already true before the toggle, so the test could pass on the old state.
        val pdfs = rows.filter { it.name.endsWith(".pdf") }.map { it.id }.toSet()
        vm.awaitState { it.checkedIds == pdfs }

        vm.onAction(ExtractionAction.Check(CheckAction.Where("kind:IMAGES", add = true)))
        assertEquals(3, vm.awaitState { it.checkedIds.size == 3 }.checkedIds.size)
    }

    @Test
    fun `a file left out is skipped, can't be checked, and comes back with include again`() = runTest {
        listOf("a.pdf", "b.pdf", "c.pdf").forEach { pdf(it) }
        scannedFolder()
        val vm = viewModel()
        val rows = vm.awaitState { it.rows.size == 3 }.rows
        val a = rows.single { it.name == "a.pdf" }

        vm.onAction(ExtractionAction.Check(CheckAction.Toggle(a.id)))
        vm.awaitState { it.checkedIds == setOf(a.id) }
        vm.onAction(ExtractionAction.ToggleLeftOut(a.id))

        val out = vm.awaitState { s -> s.rows.single { it.name == "a.pdf" }.leftOut }
        // Left out files are unchecked, not counted, and can't be checked.
        assertEquals(emptySet(), out.checkedIds)
        assertEquals(1, out.leftOutCount)
        assertEquals(2, out.panel.supportedFiles)
        vm.onAction(ExtractionAction.Check(CheckAction.Toggle(a.id)))
        vm.onAction(ExtractionAction.Check(CheckAction.ToggleAllShown))
        assertEquals(rows.filter { it.name != "a.pdf" }.map { it.id }.toSet(), vm.awaitState { it.checkedIds.size == 2 }.checkedIds)
        vm.onAction(ExtractionAction.Check(CheckAction.Clear))
        vm.awaitState { it.checkedIds.isEmpty() }

        vm.onAction(ExtractionAction.ExtractAll)
        vm.awaitState { it.panel.extractedFiles == 2 && it.panel.run == null }
        assertEquals(ContentStatus.NotExtracted, vm.state.value.rows.single { it.name == "a.pdf" }.status)

        vm.onAction(ExtractionAction.Open(FileFilter.LeftOut))
        assertEquals(listOf("a.pdf"), vm.awaitState { it.filter == FileFilter.LeftOut }.rows.map { it.name })

        vm.onAction(ExtractionAction.ToggleLeftOut(a.id))
        vm.awaitState { s -> s.leftOutCount == 0 }
    }

    @Test
    fun `leave out takes every checked file out`() = runTest {
        listOf("a.pdf", "b.pdf", "c.pdf").forEach { pdf(it) }
        scannedFolder()
        val vm = viewModel()
        val rows = vm.awaitState { it.rows.size == 3 }.rows

        vm.onAction(ExtractionAction.Check(CheckAction.Toggle(rows[0].id)))
        vm.onAction(ExtractionAction.Check(CheckAction.Toggle(rows[2].id)))
        vm.awaitState { it.checkedIds.size == 2 }
        vm.onAction(ExtractionAction.LeaveOutChecked)

        val state = vm.awaitState { it.leftOutCount == 2 }
        assertEquals(emptySet(), state.checkedIds)
        assertEquals(listOf("b.pdf"), state.rows.filter { !it.leftOut }.map { it.name })
    }

    private companion object {
        /** 2026-09-02 14:12 UTC. */
        const val SEP_2_2026_1412 = 1_788_358_320_000L
    }
}
