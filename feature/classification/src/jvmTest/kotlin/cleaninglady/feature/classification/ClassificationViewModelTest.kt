package cleaninglady.feature.classification

import cleaninglady.core.model.ClassificationOrigin
import cleaninglady.core.model.CheckAction
import cleaninglady.core.testing.Watching
import cleaninglady.core.testing.TempDatabase
import cleaninglady.core.testing.await
import cleaninglady.core.testing.fakeHash
import cleaninglady.core.classification.ClassificationService
import cleaninglady.core.classification.PhotoDates
import cleaninglady.core.classification.Classifier
import cleaninglady.core.designsystem.component.DateMark
import cleaninglady.core.designsystem.component.QuickLookContent
import cleaninglady.core.designsystem.component.QuickLookLine
import cleaninglady.core.designsystem.component.Thumbnail
import cleaninglady.core.filesystem.FilePreview
import cleaninglady.core.filesystem.FilePreviewer
import cleaninglady.core.filesystem.PdfPage
import cleaninglady.core.filesystem.PdfPages
import cleaninglady.core.filesystem.TextBox
import cleaninglady.core.filesystem.TextLocator
import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractedText
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.FileChecks
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FileWrite
import cleaninglady.core.model.FolderSelection
import cleaninglady.core.model.FoundDate
import cleaninglady.core.model.JobState
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.ollama.OllamaUnavailableException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.datetime.LocalDate
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A content hash for the fixtures: "B" → 63 zeros and "B". */
private fun hash(s: String) = fakeHash(s)

@OptIn(ExperimentalCoroutinesApi::class)
class ClassificationViewModelTest {
    /** Main, the database, the app scope and IO: one thread, virtual time. */
    private val dispatcher = StandardTestDispatcher()

    /** Collects the screen's state, as the app does while it is shown. */
    private val watching = Watching(dispatcher)

    private val database = TempDatabase(dispatcher, "classification-vm-test")
    private val db = database.db
    private val appScope = CoroutineScope(SupervisorJob() + dispatcher)
    private val selection = FolderSelection()
    private val folderId = db.folders.add("/home/me/Inbox", ScanOptions(), now = 1).id

    /** "tax office" → official 95%, "lease" → contract 55% with two dates, "manual" → unclassified 90% without a date, anything else invoice 90%. */
    private var unavailable = false

    /** Set: the model waits on the lease until it is completed. */
    private var leaseGate: CompletableDeferred<Unit>? = null

    /** How many documents the model was asked about, to tell when a re-run has gone through. */
    private val calls = MutableStateFlow(0)
    private val classifier = object : Classifier {
        override suspend fun ensureAvailable() {
            if (unavailable) throw OllamaUnavailableException("http://localhost:11434")
        }

        override suspend fun classify(text: String, label: String, image: Boolean): Classifier.Result {
            calls.update { it + 1 }
            if ("lease" in text) leaseGate?.await()
            return when {
                "tax office" in text -> result(DocumentType("OFFICIAL"), 0.95, listOf("2026-09-18"))
                "lease" in text -> result(DocumentType("CONTRACT"), 0.55, listOf("2026-09-12", "2026-10-01"))
                "manual" in text -> result(DocumentType.UNCLASSIFIED, 0.9, emptyList())
                else -> result(DocumentType("INVOICE"), 0.9, listOf("2026-03-04"))
            }
        }

        private fun result(type: DocumentType, confidence: Double, dates: List<String>) = Classifier.Result(
            type, confidence, "because", dates.map { FoundDate(LocalDate.parse(it), "line with $it") }, dates.firstOrNull()?.let(LocalDate::parse),
            trimmed = false, overflow = false, model = "fake",
        )
    }
    private val service = ClassificationService(db.extractions, db.classifications, classifier, appScope, dispatcher, clock = { 1 }, photoDates = { _, _ -> PhotoDates.NONE }, leftOut = db.leftOut)

    /** Every file previews as the start of a text naming it. */
    private val previewer = object : FilePreviewer {
        override suspend fun preview(root: String, relPath: String, type: FileType): FilePreview = FilePreview.Text("start of $root/$relPath", truncated = false)
    }

    /** PDFs in here have pages; any other PDF can't be read. Rendered pages are a 2×3 PNG. */
    private val pdfs = mutableMapOf<String, List<PdfPage>>()
    private val rendered = mutableListOf<Int>()
    private val pdfPages = object : PdfPages {
        override suspend fun read(root: String, relPath: String): List<PdfPage> = pdfs[relPath] ?: throw java.io.IOException("damaged")

        override suspend fun render(root: String, relPath: String, index: Int, widthPx: Int): ByteArray {
            synchronized(rendered) { rendered += index }
            val image = BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB)
            return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        }
    }

    /** A page 200×100 pt: [text] with each character 10 pt wide, on one line 10 pt high from the top. */
    private fun page(text: String) = PdfPage(200f, 100f, text, text.indices.map { i -> TextBox(i * 10f, 0f, i * 10f + 10f, 10f) })

    private val settings = MutableStateFlow(ClassificationSettings())
    private val checks = FileChecks()

    /** Finds the text on any rendered page as this page; none while null. */
    private var locatedText: PdfPage? = null
    private val locator = object : TextLocator {
        override suspend fun locate(image: ByteArray, dpi: Int?): PdfPage? = locatedText
    }

    private fun viewModel(couldRead: (FileType, String) -> Boolean = { _, _ -> false }) = ClassificationViewModel(
        db.folders, db.files, db.extractions, db.classifications, service, previewer, pdfPages, selection, dispatcher,
        displayPath = { it.replace("/home/me", "~") },
        settings = settings,
        checks = checks,
        leftOutStore = db.leftOut,
        couldRead = couldRead,
        clock = { 42 },
        locator = locator,
    ).also { watching.watch(it.state) }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        watching.stop()
        Dispatchers.resetMain()
        appScope.cancel()
        database.close()
    }

    /** a.pdf: tax office letter, b.pdf: lease, c.pdf: invoice, d.jpg: no text. */
    private fun folder() {
        db.files.saveBatch(
            folderId,
            db.scans.start(folderId, now = 1),
            listOf("a.pdf" to "A", "b.pdf" to "B", "c.pdf" to "C", "d.jpg" to "D").map { (rel, sha) ->
                FileWrite.Upsert(rel, 10, 7, hash(sha), if (rel.endsWith("jpg")) FileType.JPEG else FileType.PDF, extensionMismatch = false, error = null)
            },
        )
        mapOf("A" to "tax office letter", "B" to "lease\nline with 2026-09-12\n\nline with 2026-10-01", "C" to "Faktura").forEach { (sha, text) ->
            db.extractions.save(ExtractedText(hash(sha), ExtractionMethod.PDF_TEXT_LAYER, text, 1, false, null, 5))
        }
        selection.select(folderId)
    }

    private suspend fun ClassificationViewModel.await(what: (ClassificationState) -> Boolean): ClassificationState = state.await(what = what)

    @Test
    fun `while classifying, the bar names the current and next document, queued rows their place, the ring counts`() = runTest(dispatcher) {
        folder()
        leaseGate = CompletableDeferred()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }

        vm.onAction(ClassificationAction.ClassifyAll)
        val running = vm.await { s ->
            s.rows.find { it.fileHash == hash("B") }?.status == DocumentStatus.Classifying &&
                s.rows.find { it.fileHash == hash("A") }?.status is DocumentStatus.Classified
        }
        assertEquals(DocumentStatus.Queued(1), running.rows.single { it.fileHash == hash("C") }.status)
        assertEquals("c.pdf", running.run!!.nextFile)
        assertEquals(hash("B"), running.run.current)
        // a done, b being classified, c queued (d.jpg isn't listed: no text and not readable).
        assertEquals(OverallProgress(done = 1, pending = 2, total = 3), running.overall)

        leaseGate!!.complete(Unit)
        val done = vm.await { it.classifiedCount == 3 && it.run == null }
        assertEquals(OverallProgress(done = 3, pending = 0, total = 3), done.overall)
    }

    private suspend fun ClassificationViewModel.classifyAll(): ClassificationState {
        onAction(ClassificationAction.ClassifyAll)
        return await { it.classifiedCount == 3 && it.run == null }
    }

    /** Waits until the model has been asked about [n] documents in all and the run is over. */
    private suspend fun awaitRunAfter(n: Int) {
        calls.await { it >= n }
        service.state.await { it !is JobState.Running }
    }

    private val ClassificationState.selected: DocumentStatus.Classified get() = detail!!.row.status as DocumentStatus.Classified

    @Test
    fun listsTheDocumentsWithTextNotYetClassified(): Unit = runTest {
        folder()
        val vm = viewModel()

        val state = vm.await { it.documentCount == 3 }

        assertEquals("~/Inbox", state.folderPath)
        assertEquals(listOf("a.pdf", "b.pdf", "c.pdf"), state.rows.map { it.name })
        assertTrue(state.rows.all { it.status == DocumentStatus.NotClassified })
        assertEquals(0, state.classifiedCount)
        assertEquals("a.pdf", state.detail?.row?.name)
    }

    @Test
    fun aDocumentWithoutTextIsListedAndItsTypeIsPickedByHand(): Unit = runTest {
        folder()
        val vm = viewModel(couldRead = { type, _ -> type == FileType.PDF || type == FileType.JPEG })

        val listed = vm.await { it.documentCount == 4 }
        assertEquals(DocumentStatus.NoText, listed.rows.single { it.name == "d.jpg" }.status)
        assertEquals(1, listed.noTextCount)
        assertEquals(3, listed.remainingCount)
        assertEquals(listOf("d.jpg"), listed.rows.filter { it.status == DocumentStatus.NoText }.map { it.name })

        // The model never gets it: it has no text.
        vm.classifyAll()
        vm.onAction(ClassificationAction.Open(DocumentFilter.NoText))
        assertEquals(hash("D"), vm.await { it.rows.size == 1 }.detail!!.row.fileHash)
        vm.onAction(ClassificationAction.PickType(DocumentType("INVOICE")))

        val typed = vm.await { it.detail?.row?.status is DocumentStatus.Classified && it.noTextCount == 0 }.detail!!.row.status as DocumentStatus.Classified
        assertEquals(DocumentType("INVOICE"), typed.type)
        assertTrue(typed.byHand)
        assertFalse(typed.typeCorrected)
        assertFalse(typed.reviewed)
        val stored = db.classifications.find(hash("D"))!!
        assertEquals(ClassificationOrigin.BY_HAND, stored.origin)
        assertEquals(DocumentType("INVOICE"), stored.userType)
        assertEquals(42, stored.classifiedAt)

        // "Re-run this file" does nothing without text; a date and Confirm review it as any other.
        vm.onAction(ClassificationAction.Open(DocumentFilter.All))
        vm.onAction(ClassificationAction.SelectDocument(hash("D")))
        vm.await { it.detail!!.row.fileHash == hash("D") }
        vm.onAction(ClassificationAction.Classify(hash("D")))
        vm.onAction(ClassificationAction.PickType(DocumentType("MEDICAL")))
        vm.await { it.detail!!.row.fileHash == hash("D") && it.selected.type == DocumentType("MEDICAL") }
        vm.onAction(ClassificationAction.PickDate(LocalDate(2026, 11, 2)))
        vm.await { it.detail!!.row.fileHash == hash("D") && it.selected.date == LocalDate(2026, 11, 2) }
        vm.onAction(ClassificationAction.Confirm)
        vm.await { s -> (s.rows.single { it.fileHash == hash("D") }.status as? DocumentStatus.Classified)?.reviewed == true }
        val confirmed = db.classifications.find(hash("D"))!!
        assertEquals(DocumentType("MEDICAL"), confirmed.finalType)
        assertEquals(LocalDate(2026, 11, 2), confirmed.finalDate)
        assertEquals(ClassificationOrigin.BY_HAND, confirmed.origin)
    }

    @Test
    fun withoutAnExtractorForItAFileWithoutTextIsNotListed(): Unit = runTest {
        folder()
        val vm = viewModel(couldRead = { type, _ -> type == FileType.PDF })

        val state = vm.await { it.documentCount == 3 }

        assertEquals(0, state.noTextCount)
        assertTrue(state.rows.none { it.name == "d.jpg" })
    }

    @Test
    fun classifyAllFillsInTypesDatesAndReview(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }

        val state = vm.classifyAll()

        val lease = state.rows.single { it.name == "b.pdf" }.status as DocumentStatus.Classified
        assertEquals(DocumentType("CONTRACT"), lease.type)
        assertEquals(LocalDate(2026, 9, 12), lease.date)
        assertTrue(lease.needsReview)
        assertEquals(1, state.reviewCount)
        assertEquals(1, vm.reviewCount.await { it == 1 })
        assertEquals(mapOf(DocumentType("OFFICIAL") to 1, DocumentType("INVOICE") to 1, DocumentType("CONTRACT") to 1), state.typeCounts.filterValues { it > 0 })
        assertNull(state.problem)
    }

    @Test
    fun rerunningOneFileDropsItsCorrectionsAndReview(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()
        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        vm.await { it.detail!!.row.fileHash == hash("B") }
        vm.onAction(ClassificationAction.PickType(DocumentType("BANK_STATEMENT")))
        vm.onAction(ClassificationAction.PickDate(LocalDate(2026, 10, 1)))
        vm.onAction(ClassificationAction.Confirm)
        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        vm.await { it.detail!!.row.fileHash == hash("B") && it.selected.reviewed && it.selected.typeCorrected && it.selected.dateCorrected }

        vm.onAction(ClassificationAction.Classify(hash("B")))
        awaitRunAfter(4)

        val lease = vm.await { s ->
            s.run == null && s.detail!!.row.fileHash == hash("B") && (s.detail.row.status as? DocumentStatus.Classified)?.reviewed == false
        }.selected
        assertEquals(DocumentType("CONTRACT"), lease.type)
        assertEquals(LocalDate(2026, 9, 12), lease.date)
        assertFalse(lease.corrected)
    }

    @Test
    fun rerunningWhileOllamaIsDownKeepsTheCorrectionsAndReview(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()
        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        vm.await { it.detail!!.row.fileHash == hash("B") }
        vm.onAction(ClassificationAction.PickType(DocumentType("BANK_STATEMENT")))
        vm.onAction(ClassificationAction.Confirm)
        vm.await { it.rows.any { r -> r.fileHash == hash("B") && (r.status as? DocumentStatus.Classified)?.reviewed == true } }

        // Bug: the review was dropped before the model was asked, so a failed re-run lost it.
        unavailable = true
        vm.onAction(ClassificationAction.Classify(hash("B")))
        vm.await { it.problem?.runFailed == true }
        vm.onAction(ClassificationAction.ClassifyAllAgain)
        vm.onAction(ClassificationAction.ConfirmRerun)
        service.state.await { it !is JobState.Running }

        val kept = db.classifications.find(hash("B"))!!
        assertEquals(DocumentType("BANK_STATEMENT"), kept.userType)
        assertTrue(kept.reviewed)
    }

    @Test
    fun rerunningAllAsksThenDropsCorrectionsAndConfirmations(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()
        // Nothing of the user's yet: it runs without asking.
        vm.onAction(ClassificationAction.ClassifyAllAgain)
        // A question would stay open until answered.
        assertNull(vm.state.value.rerunConfirmation)
        awaitRunAfter(6)

        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        vm.await { it.detail!!.row.fileHash == hash("B") }
        vm.onAction(ClassificationAction.PickType(DocumentType("BANK_STATEMENT")))
        vm.await { (it.detail?.row?.status as? DocumentStatus.Classified)?.typeCorrected == true }
        vm.onAction(ClassificationAction.SelectDocument(hash("A")))
        vm.await { it.detail!!.row.fileHash == hash("A") }
        vm.onAction(ClassificationAction.Confirm)
        vm.await { s -> s.rows.any { (it.status as? DocumentStatus.Classified)?.reviewed == true } }

        vm.onAction(ClassificationAction.ClassifyAllAgain)
        assertEquals(RerunConfirmation(corrected = 1, confirmed = 1), vm.await { it.rerunConfirmation != null }.rerunConfirmation)
        vm.onAction(ClassificationAction.CancelRerun)
        val kept = vm.await { it.rerunConfirmation == null }
        assertEquals(1, kept.correctedCount)

        vm.onAction(ClassificationAction.ClassifyAllAgain)
        vm.await { it.rerunConfirmation != null }
        vm.onAction(ClassificationAction.ConfirmRerun)
        awaitRunAfter(9)

        val state = vm.await { s ->
            s.rerunConfirmation == null && s.run == null && s.classifiedCount == 3 &&
                s.rows.all { (it.status as? DocumentStatus.Classified)?.let { c -> !c.reviewed && !c.corrected } == true }
        }
        assertEquals(DocumentType("CONTRACT"), (state.rows.single { it.fileHash == hash("B") }.status as DocumentStatus.Classified).type)
        assertEquals(0, state.correctedCount)
    }

    @Test
    fun goesToTheFolderOfItsTypeAndDate(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()

        vm.onAction(ClassificationAction.SelectDocument(hash("A")))
        assertEquals("Official/2026-09/", vm.await { it.detail!!.row.fileHash == hash("A") }.detail?.destination)

        vm.onAction(ClassificationAction.PickType(DocumentType.UNCLASSIFIED))
        assertEquals("Unclassified/", vm.await { it.selected.type == DocumentType.UNCLASSIFIED }.detail?.destination)

        vm.onAction(ClassificationAction.PickDate(LocalDate(2026, 9, 18)))
        vm.onAction(ClassificationAction.PickType(DocumentType("OFFICIAL")))
        settings.value = ClassificationSettings().let { s ->
            s.copy(rules = s.rules + (DocumentType("OFFICIAL") to s.rule(DocumentType("OFFICIAL")).copy(folder = "Urzędy/{YYYY}")))
        }
        assertEquals("Urzędy/2026/", vm.await { it.detail?.destination?.startsWith("Urzędy") == true }.detail?.destination)

        settings.value = ClassificationSettings().let { s ->
            s.copy(rules = s.rules + (DocumentType("OFFICIAL") to s.rule(DocumentType("OFFICIAL")).copy(sort = false)))
        }
        assertNull(vm.await { it.detail?.destination == null }.detail?.destination)
    }

    @Test
    fun classifyingClassifiesOnlyTheCheckedDocuments(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.onAction(ClassificationAction.Check(CheckAction.Toggle(hash("A"))))
        vm.onAction(ClassificationAction.Check(CheckAction.Toggle(hash("C"))))
        val checked = vm.await { it.checkedFileHashes == setOf(hash("A"), hash("C")) }
        assertEquals(0, checked.checkedClassified)

        vm.onAction(ClassificationAction.ClassifyAll)

        val done = vm.await { it.classifiedCount == 2 && it.run == null }
        assertEquals(DocumentStatus.NotClassified, done.rows.single { it.name == "b.pdf" }.status)
        assertEquals(2, done.checkedClassified)
    }

    @Test
    fun aCheckedCopyChecksTheDocumentAndUncheckingClearsAllCopies(): Unit = runTest {
        folder()
        db.files.saveBatch(
            folderId,
            db.scans.start(folderId, now = 2),
            listOf(FileWrite.Upsert("a_copy.pdf", 10, 7, hash("A"), FileType.PDF, extensionMismatch = false, error = null)),
        )
        val copy = db.files.files(folderId).single { it.relPath == "a_copy.pdf" }.id
        val vm = viewModel()
        vm.await { it.documentCount == 3 }

        // Checked on Content Extraction, by file.
        checks.update(folderId) { it + copy }
        vm.await { it.checkedFileHashes == setOf(hash("A")) }

        vm.onAction(ClassificationAction.Check(CheckAction.Toggle(hash("A"))))
        vm.await { it.checkedFileHashes.isEmpty() }
        assertEquals(emptySet(), checks.ids(folderId))
    }

    @Test
    fun rangeAllShownInvertClearAndExtendChangeTheChecks(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }

        vm.onAction(ClassificationAction.Check(CheckAction.Toggle(hash("A"))))
        vm.onAction(ClassificationAction.Check(CheckAction.Toggle(hash("C"), range = true)))
        vm.await { it.checkedFileHashes == setOf(hash("A"), hash("B"), hash("C")) }

        vm.onAction(ClassificationAction.Check(CheckAction.Invert))
        vm.await { it.checkedFileHashes.isEmpty() }

        vm.onAction(ClassificationAction.Check(CheckAction.ToggleAllShown))
        vm.await { it.checkedFileHashes.size == 3 }
        vm.onAction(ClassificationAction.Check(CheckAction.ToggleAllShown))
        vm.await { it.checkedFileHashes.isEmpty() }

        vm.onAction(ClassificationAction.Check(CheckAction.Extend(1)))
        val extended = vm.await { it.checkedFileHashes == setOf(hash("A"), hash("B")) }
        assertEquals(hash("B"), extended.detail!!.row.fileHash)

        vm.onAction(ClassificationAction.Check(CheckAction.Clear))
        vm.await { it.checkedFileHashes.isEmpty() }
    }

    @Test
    fun theSelectMenuPicksByTypeAndStatus(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()

        vm.onAction(ClassificationAction.Check(CheckAction.Where("type:INVOICE", add = false)))
        vm.await { it.checkedFileHashes == setOf(hash("C")) }
        vm.onAction(ClassificationAction.Check(CheckAction.Where("status:needsReview", add = true)))
        vm.await { it.checkedFileHashes == setOf(hash("B"), hash("C")) }
    }

    @Test
    fun aDocumentLeftOutIsSkippedAndCantBeChecked(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }

        vm.onAction(ClassificationAction.Check(CheckAction.Toggle(hash("A"))))
        vm.await { it.checkedFileHashes == setOf(hash("A")) }
        vm.onAction(ClassificationAction.ToggleLeftOut(hash("A")))
        val out = vm.await { s -> s.rows.single { it.fileHash == hash("A") }.leftOut }
        assertEquals(emptySet(), out.checkedFileHashes)
        assertEquals(1, out.leftOutCount)
        assertEquals(2, out.remainingCount)
        // "Not classified" lists what the model hasn't classified, not the left-out document.
        vm.onAction(ClassificationAction.Open(DocumentFilter.NotClassified))
        assertEquals(setOf(hash("B"), hash("C")), vm.await { it.filter == DocumentFilter.NotClassified }.rows.map { it.fileHash }.toSet())
        vm.onAction(ClassificationAction.Open(DocumentFilter.All))
        vm.await { it.filter == DocumentFilter.All }

        vm.onAction(ClassificationAction.Check(CheckAction.Toggle(hash("A"))))
        vm.onAction(ClassificationAction.Check(CheckAction.ToggleAllShown))
        vm.await { it.checkedFileHashes == setOf(hash("B"), hash("C")) }
        vm.onAction(ClassificationAction.Check(CheckAction.Clear))
        vm.await { it.checkedFileHashes.isEmpty() }

        vm.onAction(ClassificationAction.ClassifyAll)
        val done = vm.await { it.classifiedCount == 2 && it.run == null }
        assertEquals(DocumentStatus.NotClassified, done.rows.single { it.fileHash == hash("A") }.status)

        vm.onAction(ClassificationAction.Open(DocumentFilter.LeftOut))
        assertEquals(listOf("a.pdf"), vm.await { it.filter == DocumentFilter.LeftOut }.rows.map { it.name })
        vm.onAction(ClassificationAction.ToggleLeftOut(hash("A")))
        vm.await { it.leftOutCount == 0 }
    }

    @Test
    fun rerunningEverythingLeavesTheLeftOutDocumentsCorrectionsAlone(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()
        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        vm.await { it.detail!!.row.fileHash == hash("B") }
        vm.onAction(ClassificationAction.PickType(DocumentType("BANK_STATEMENT")))
        vm.await { it.detail!!.row.fileHash == hash("B") && it.selected.typeCorrected }
        vm.onAction(ClassificationAction.ToggleLeftOut(hash("B")))
        vm.await { it.leftOutCount == 1 }

        // Nothing but the left-out document has a correction, so no question and the correction stays.
        vm.onAction(ClassificationAction.ClassifyAllAgain)
        assertNull(vm.state.value.rerunConfirmation)
        // Only the two documents not left out are asked about again.
        awaitRunAfter(5)
        val state = vm.await { it.run == null }
        assertNull(state.rerunConfirmation)
        assertEquals(5, calls.value)
        assertEquals(DocumentType("BANK_STATEMENT"), (state.rows.single { it.fileHash == hash("B") }.status as DocumentStatus.Classified).type)
    }

    @Test
    fun filtersByTypeAndReview(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()

        vm.onAction(ClassificationAction.Open(DocumentFilter.Type(DocumentType("INVOICE"))))
        assertEquals(listOf("c.pdf"), vm.await { it.filter is DocumentFilter.Type }.rows.map { it.name })

        vm.onAction(ClassificationAction.Open(DocumentFilter.NeedsReview))
        val review = vm.await { it.filter == DocumentFilter.NeedsReview }
        assertEquals(listOf("b.pdf"), review.rows.map { it.name })
        assertEquals("b.pdf", review.detail?.row?.name)
    }

    @Test
    fun pickingATypeCorrectsItAndResetGoesBack(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()
        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        vm.await { it.detail?.row?.fileHash == hash("B") }

        vm.onAction(ClassificationAction.PickType(DocumentType("MEDICAL")))
        val corrected = vm.await { it.detail!!.row.fileHash == hash("B") && it.selected.typeCorrected }
        assertEquals(DocumentType("MEDICAL"), corrected.selected.type)
        assertEquals(DocumentType("CONTRACT"), corrected.selected.modelType)
        // A correction isn't a review: it still waits for Confirm.
        assertTrue(corrected.selected.needsReview)
        assertEquals(1, corrected.reviewCount)
        assertEquals(1, corrected.correctedCount)

        vm.onAction(ClassificationAction.ResetType)
        val reset = vm.await { !it.selected.typeCorrected }
        assertEquals(DocumentType("CONTRACT"), reset.selected.type)
        assertFalse(reset.selected.reviewed)
    }

    @Test
    fun theDateCanBeTypedOrPickedAndReset(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()
        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        val start = vm.await { it.detail!!.row.fileHash == hash("B") }
        assertEquals("2026-09-12", start.detail!!.dateText)
        assertEquals(listOf(true, false), start.detail.foundDates.map { it.modelPick })

        vm.onAction(ClassificationAction.EditDate("2026-09-3"))
        val typing = vm.await { it.detail!!.dateText == "2026-09-3" }
        // "2026-09-3" is a date already; "2026-09-" is not.
        vm.await { it.selected.date == LocalDate(2026, 9, 3) }
        vm.onAction(ClassificationAction.EditDate("2026-09-"))
        val invalid = vm.await { it.detail!!.dateText == "2026-09-" }
        assertTrue(invalid.detail!!.dateInvalid)
        assertFalse(typing.detail!!.dateInvalid)

        vm.onAction(ClassificationAction.PickDate(LocalDate(2026, 10, 1)))
        val picked = vm.await { it.selected.date == LocalDate(2026, 10, 1) }
        assertEquals("2026-10-01", picked.detail!!.dateText)
        assertTrue(picked.selected.dateCorrected)
        assertEquals(listOf(false, true), picked.detail.foundDates.map { it.chosen })

        vm.onAction(ClassificationAction.ResetDate)
        assertEquals("2026-09-12", vm.await { !it.selected.dateCorrected }.detail!!.dateText)
    }

    @Test
    fun theTabBadgeKeepsCountingWhileTheScreenIsHidden(): Unit = runTest {
        folder()
        db.extractions.save(ExtractedText(hash("C"), ExtractionMethod.PDF_TEXT_LAYER, "another lease", 1, false, null, 5))
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.onAction(ClassificationAction.ClassifyAll)
        vm.await { it.classifiedCount == 3 && it.run == null && it.reviewCount == 2 }
        assertEquals(2, vm.reviewCount.await { it == 2 })

        // Another screen is shown: this one stops after 5 s, the badge goes on.
        watching.stop()
        advanceTimeBy(6_000)
        db.classifications.confirm(hash("B"))

        assertEquals(1, vm.reviewCount.await { it == 1 })
        advanceUntilIdle()
        assertEquals(2, vm.state.value.reviewCount)
    }

    @Test
    fun confirmMarksReviewedAndMovesToTheNextThatNeedsIt(): Unit = runTest {
        folder()
        db.extractions.save(ExtractedText(hash("C"), ExtractionMethod.PDF_TEXT_LAYER, "another lease", 1, false, null, 5))
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.onAction(ClassificationAction.ClassifyAll)
        vm.await { it.classifiedCount == 3 && it.run == null && it.reviewCount == 2 }
        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        vm.await { it.detail!!.row.fileHash == hash("B") }

        vm.onAction(ClassificationAction.Confirm)

        val next = vm.await { it.detail!!.row.fileHash == hash("C") && it.reviewCount == 1 }
        assertTrue((next.rows.single { it.fileHash == hash("B") }.status as DocumentStatus.Classified).reviewed)
    }

    @Test
    fun onlyATypeWhoseFolderHasADateNeedsOne(): Unit = runTest {
        folder()
        db.extractions.save(ExtractedText(hash("C"), ExtractionMethod.PDF_TEXT_LAYER, "a manual", 1, false, null, 5))
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()
        vm.onAction(ClassificationAction.SelectDocument(hash("C")))
        val unclassified = vm.await { it.detail!!.row.fileHash == hash("C") && it.selected.type == DocumentType.UNCLASSIFIED }
        assertNull(unclassified.selected.date)
        assertFalse(unclassified.detail!!.dateInvalid)

        vm.onAction(ClassificationAction.PickType(DocumentType("OFFICIAL")))
        assertTrue(vm.await { it.selected.type == DocumentType("OFFICIAL") }.detail!!.dateInvalid)
        vm.onAction(ClassificationAction.Confirm)
        vm.onAction(ClassificationAction.PickType(DocumentType.UNCLASSIFIED))
        vm.await { it.selected.type == DocumentType.UNCLASSIFIED && !it.detail!!.dateInvalid }

        vm.onAction(ClassificationAction.Confirm)
        assertTrue(vm.await { s -> (s.rows.single { it.fileHash == hash("C") }.status as DocumentStatus.Classified).reviewed }.rows.isNotEmpty())
    }

    @Test
    fun theSelectedDocumentHasAThumbnail(): Unit = runTest {
        folder()
        val vm = viewModel()

        val state = vm.await { it.detail?.thumbnail is Thumbnail.Text }

        assertEquals("start of /home/me/Inbox/a.pdf", (state.detail!!.thumbnail as Thumbnail.Text).text)
    }

    @Test
    fun aPdfShowsItsPagesWithTheFoundDatesMarkedAndTSwitchesToItsText(): Unit = runTest {
        folder()
        pdfs["b.pdf"] = listOf(page("x 2026-10-01 y 2026-09-12"), page("scan"))
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()
        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        vm.await { it.detail?.row?.fileHash == hash("B") }

        vm.onAction(ClassificationAction.ToggleQuickLook)
        val quickLook = vm.await { it.quickLook?.content is QuickLookContent.Pdf }.quickLook!!

        assertTrue(quickLook.switchable)
        assertFalse(quickLook.showingText)
        val pages = (quickLook.content as QuickLookContent.Pdf).pages
        assertEquals(listOf(2f, 2f), pages.map { it.aspect })
        assertEquals(
            listOf(
                DateMark(LocalDate(2026, 10, 1), chosen = false, left = 0.1f, top = 0f, right = 0.6f, bottom = 0.1f),
                DateMark(LocalDate(2026, 9, 12), chosen = true, left = 0.75f, top = 0f, right = 1.25f, bottom = 0.1f),
            ),
            pages[0].marks,
        )
        assertEquals(emptyList(), pages[1].marks)

        vm.onAction(ClassificationAction.ShowQuickLookPage(1))
        val shown = vm.await { (it.quickLook?.content as? QuickLookContent.Pdf)?.pages?.get(1)?.bitmap != null }
        assertEquals(null, (shown.quickLook!!.content as QuickLookContent.Pdf).pages[0].bitmap)
        assertEquals(listOf(1), rendered)

        vm.onAction(ClassificationAction.ToggleQuickLookText)
        val text = vm.await { it.quickLook?.content is QuickLookContent.Page }.quickLook!!
        assertTrue(text.showingText && text.switchable)

        // Reopening starts on the document itself again.
        vm.onAction(ClassificationAction.ToggleQuickLook)
        vm.await { it.quickLook == null }
        vm.onAction(ClassificationAction.ToggleQuickLook)
        vm.await { it.quickLook?.content is QuickLookContent.Pdf }
    }

    @Test
    fun onAScannedPageTheFoundDatesAreMarkedWhereTheLocatorFindsThem(): Unit = runTest {
        folder()
        pdfs["b.pdf"] = listOf(page("x 2026-10-01"), page(""))
        locatedText = page("on 2026-09-12")
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()
        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        vm.await { it.detail?.row?.fileHash == hash("B") }
        vm.onAction(ClassificationAction.ToggleQuickLook)
        vm.await { it.quickLook?.content is QuickLookContent.Pdf }

        vm.onAction(ClassificationAction.ShowQuickLookPage(0))
        vm.onAction(ClassificationAction.ShowQuickLookPage(1))
        val shown = vm.await { s -> (s.quickLook?.content as? QuickLookContent.Pdf)?.pages?.get(1)?.marks?.isNotEmpty() == true }

        val pages = (shown.quickLook!!.content as QuickLookContent.Pdf).pages
        assertEquals(listOf(DateMark(LocalDate(2026, 9, 12), chosen = true, left = 0.15f, top = 0f, right = 0.65f, bottom = 0.1f)), pages[1].marks)
        // The text layer places the date on the first page: that page isn't read again.
        assertEquals(LocalDate(2026, 10, 1), pages[0].marks.single().date)
    }

    @Test
    fun spaceShowsTheTextWithTheFoundDatesMarkedAndBrowsesWithTheList(): Unit = runTest {
        folder()
        val vm = viewModel()
        vm.await { it.documentCount == 3 }
        vm.classifyAll()
        vm.onAction(ClassificationAction.SelectDocument(hash("B")))
        vm.await { it.detail?.row?.fileHash == hash("B") }

        vm.onAction(ClassificationAction.ToggleQuickLook)
        val open = vm.await { it.quickLook?.content is QuickLookContent.Page }

        val quickLook = open.quickLook!!
        // A PDF that can't be read shows its text, and T has nothing to switch to.
        assertFalse(quickLook.switchable)
        assertEquals("b.pdf", quickLook.name)
        assertEquals(2 to 3, quickLook.position to quickLook.count)
        assertEquals(
            listOf(
                QuickLookLine("lease"),
                QuickLookLine("line with 2026-09-12", LocalDate(2026, 9, 12), chosen = true),
                QuickLookLine(""),
                QuickLookLine("line with 2026-10-01", LocalDate(2026, 10, 1), chosen = false),
            ),
            (quickLook.content as QuickLookContent.Page).lines,
        )

        vm.onAction(ClassificationAction.SelectNext)
        assertEquals("c.pdf", vm.await { it.quickLook?.name == "c.pdf" && it.quickLook.content is QuickLookContent.Page }.quickLook!!.name)

        vm.onAction(ClassificationAction.ToggleQuickLook)
        assertNull(vm.await { it.quickLook == null }.quickLook)
        vm.onAction(ClassificationAction.ToggleQuickLook)
        vm.await { it.quickLook != null }
        vm.onAction(ClassificationAction.CloseQuickLook)
        vm.await { it.quickLook == null }
    }

    @Test
    fun aDateBrokenOverTwoLinesIsNotMarked() {
        val found = listOf(FoundDateOption(LocalDate(2026, 9, 12), "12 września 2026", modelPick = true, chosen = true))

        assertEquals(emptyList(), dateMarks(page("12 września\n2026"), found))
        assertEquals(1, dateMarks(page("12 września 2026"), found).size)
        assertEquals(emptyList(), dateMarks(page("12 września 2026"), emptyList()))
    }

    @Test
    fun aLineMatchesAShortenedContext() {
        val found = listOf(FoundDateOption(LocalDate(2026, 4, 1), "…Wrocław, dnia 01-04-2026…", modelPick = true, chosen = false))

        val page = quickLookPage("Santander\nul. Legnicka 48 B, 54-202 Wrocław, dnia 01-04-2026 r.\nSuma", found)

        assertEquals(listOf(null, LocalDate(2026, 4, 1), null), page.lines.map { it.date })
        assertFalse(page.truncated)
    }

    @Test
    fun anExcerptShowsTheLinesAroundADatesLine() {
        val text = "Umowa\n\n\n\nStrony    umowy\nWrocław, dnia 01-04-2026 r.\nSuma"

        val excerpt = dateExcerpt(text, "…Wrocław, dnia 01-04-2026…")

        // Blank lines count once, spaces are squeezed; the whole line is shown.
        assertEquals(
            DateExcerpt(listOf("Umowa", "", "Strony umowy"), "Wrocław, dnia 01-04-2026 r.", listOf("Suma"), false, false, lineNumber = 6, lineCount = 7),
            excerpt,
        )
        assertEquals(null, dateExcerpt(text, "dnia 02-04-2026"))
    }

    @Test
    fun anExcerptTakesFourLinesOnEachSide() {
        val text = (1..20).joinToString("\n") { if (it == 10) "Data: 01-04-2026" else "wiersz $it" }

        val excerpt = dateExcerpt(text, "Data: 01-04-2026")!!

        assertEquals(listOf("wiersz 6", "wiersz 7", "wiersz 8", "wiersz 9"), excerpt.before)
        assertEquals(listOf("wiersz 11", "wiersz 12", "wiersz 13", "wiersz 14"), excerpt.after)
        assertTrue(excerpt.moreBefore && excerpt.moreAfter)
        assertEquals(10, excerpt.lineNumber)
    }

    @Test
    fun longLinesAreShortenedAtSpaces() {
        val words = List(100) { "słowo$it" }.joinToString(" ")
        val text = "$words\n$words dnia 01-04-2026 $words"

        val excerpt = dateExcerpt(text, "dnia 01-04-2026")!!

        assertTrue(excerpt.before.single().endsWith("…") && excerpt.before.single().length <= 201, excerpt.before.single())
        assertTrue(Regex("…(słowo\\d+ )+dnia 01-04-2026( słowo\\d+)+…").matches(excerpt.line) && excerpt.line.length <= 202, excerpt.line)
    }

    @Test
    fun viewTextAsksToShowTheFile(): Unit = runTest {
        folder()
        val vm = viewModel()
        val state = vm.await { it.documentCount == 3 }

        vm.onAction(ClassificationAction.ViewText)

        val effect = vm.effects.await { true }
        assertEquals(ClassificationEffect.ShowText(state.detail!!.row.fileId), effect)
    }

    @Test
    fun keysPressedInARowActOnWhatThePreviousOneDid(): Unit = runTest {
        folder()
        val vm = viewModel()
        val all = vm.await { it.documentCount == 3 }
        val first = all.detail!!.row.fileHash

        // Before the screen caught up, the second ↓ started again from the first row.
        vm.onAction(ClassificationAction.SelectNext)
        vm.onAction(ClassificationAction.SelectNext)
        assertEquals(all.rows[2].fileHash, vm.await { it.detail!!.row.fileHash != first }.detail!!.row.fileHash)

        // And the action right after a move used the row selected before it.
        vm.onAction(ClassificationAction.SelectPrevious)
        vm.onAction(ClassificationAction.ViewText)
        assertEquals(ClassificationEffect.ShowText(all.rows[1].fileId), vm.effects.await { true })
    }

    @Test
    fun aFailedRunShowsWhy(): Unit = runTest {
        folder()
        unavailable = true
        val vm = viewModel()
        vm.await { it.documentCount == 3 }

        vm.onAction(ClassificationAction.ClassifyAll)

        val problem = vm.await { it.problem != null }.problem!!
        assertTrue(problem.runFailed)
        assertEquals("Ollama isn’t running at http://localhost:11434", problem.message)
    }

    @Test
    fun parsesDatesInIsoForm() {
        assertEquals(LocalDate(2026, 9, 18), parseDate(" 2026-09-18 "))
        assertEquals(LocalDate(2026, 9, 3), parseDate("2026-9-3"))
        assertEquals(LocalDate(2026, 9, 18), parseDate("18-09-2026"))
        assertEquals(LocalDate(2026, 9, 18), parseDate("18.09.2026"))
        assertEquals(LocalDate(2026, 9, 3), parseDate("3/9/2026"))
        assertEquals(LocalDate(2018, 3, 16), parseDate("20180316"))
        assertEquals(LocalDate(2018, 3, 16), parseDate("16032018"))
        assertEquals(LocalDate(2011, 12, 1), parseDate("20111201"))
        assertNull(parseDate("2018031"))
        assertNull(parseDate("16-03-201"))
        assertNull(parseDate("31-02-2018"))
        assertNull(parseDate("16-03-18"))
        assertNull(parseDate("2026-02-30"))
        assertNull(parseDate(""))
        assertEquals("2026-09-18", formatDate(LocalDate(2026, 9, 18)))
        assertEquals("—", formatDate(null))
    }
}
