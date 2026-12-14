package cleaninglady.core.extraction

import cleaninglady.core.testing.fakeHash
import cleaninglady.core.testing.ScannedFolder
import cleaninglady.core.testing.await
import kotlin.test.assertFalse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import cleaninglady.core.model.ExtractionSettings
import cleaninglady.core.model.ExtractedText
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionProgress
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.FileType
import cleaninglady.core.model.JobState
import cleaninglady.core.ollama.OllamaAccessDeniedException
import cleaninglady.core.ollama.OllamaUnavailableException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.outputStream
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ExtractionServiceTest {
    /** Main, the database, the app scope and IO: one thread, virtual time. */
    private val dispatcher = StandardTestDispatcher()

    private val folder = ScannedFolder(dispatcher)
    private val root = folder.root
    private val path = folder.path
    private val db = folder.db
    private val scope = folder.scope
    private val scanner = folder.scanner
    private val method = ExtractionMethod.PDF_TEXT_LAYER

    @AfterTest
    fun tearDown() {
        folder.close()
    }

    private fun service(vararg extractors: TextExtractor = arrayOf(PdfTextLayerExtractor(ioDispatcher = dispatcher)), settings: StateFlow<ExtractionSettings> = MutableStateFlow(ExtractionSettings())) =
        ExtractionService(db.folders, db.extractions, extractors.toList(), scope, dispatcher, System::currentTimeMillis, settings, leftOut = db.leftOut)

    private suspend fun scannedFolder(): Long = folder.addAndScan(now = System.currentTimeMillis())

    private suspend fun ExtractionService.awaitDone(): JobState<ExtractionProgress> =
        state.await { it is JobState.Completed || it is JobState.Cancelled || it is JobState.Failed }

    private fun hashOf(rel: String) = db.files.files(db.folders.folders().single().id).single { it.relPath == rel }.fileHash!!

    @Test
    fun extractsEachPdfContentOnceAndSkipsOtherTypes() = runTest(dispatcher) {
        writePdf(root.resolve("invoice.pdf"), "Invoice 2026-03\nTotal 120.00")
        // An exact copy: PDFBox writes a new document id each time, so writing it again would differ.
        Files.createDirectories(root.resolve("copies"))
        Files.copy(root.resolve("invoice.pdf"), root.resolve("copies/invoice.pdf"))
        writePdf(root.resolve("scan.pdf"), "")
        writePdf(root.resolve("locked.pdf"), "Secret", userPassword = "pw")
        root.resolve("notes.txt").writeText("not a pdf")
        val folderId = scannedFolder()
        val service = service()

        service.request(folderId)

        val done = assertIs<JobState.Completed<ExtractionProgress>>(service.awaitDone()).result
        // The two invoices are one content.
        assertEquals(ExtractionProgress(folderId, total = 3, done = 3), done)
        assertEquals("Invoice 2026-03\nTotal 120.00", db.extractions.find(hashOf("copies/invoice.pdf"), method)!!.text)
        assertEquals("", db.extractions.find(hashOf("scan.pdf"), method)!!.text)
        assertEquals("Password-protected", db.extractions.find(hashOf("locked.pdf"), method)!!.error)
        assertNull(db.extractions.find(hashOf("notes.txt"), method))
        assertTrue(db.extractions.pending(folderId, setOf(FileType.PDF), method).isEmpty())
    }

    @Test
    fun aSecondRunOnlyDoesNewContent() = runTest(dispatcher) {
        writePdf(root.resolve("a.pdf"), "Alpha")
        val folderId = scannedFolder()
        val counting = CountingExtractor(PdfTextLayerExtractor(ioDispatcher = dispatcher))
        val service = service(counting)
        service.request(folderId)
        service.awaitDone()

        writePdf(root.resolve("b.pdf"), "Bravo")
        // start() publishes Running before it returns, so this waits for the new scan.
        assertTrue(scanner.start(folderId))
        scanner.state.await { it is JobState.Completed }
        val first = service.state.value
        service.request(folderId)

        withTimeout(10_000) { service.state.first { it is JobState.Completed && it !== first } }
        assertEquals(listOf("a.pdf", "b.pdf"), counting.read)
    }

    @Test
    fun aFileThatCantBeReadNowIsSkippedAndTriedAgainNextRun() = runTest(dispatcher) {
        writePdf(root.resolve("a.pdf"), "Alpha")
        writePdf(root.resolve("b.pdf"), "Bravo")
        val folderId = scannedFolder()
        Files.delete(root.resolve("a.pdf"))
        val service = service()

        service.request(folderId)

        val done = assertIs<JobState.Completed<ExtractionProgress>>(service.awaitDone()).result
        assertEquals(1, done.done)
        assertEquals(1, done.skipped)
        assertEquals(listOf("a.pdf"), db.extractions.pending(folderId, setOf(FileType.PDF), method).map { it.relPath })
    }

    @Test
    fun textNoFileHasAnyMoreIsKeptAfterARun() = runTest(dispatcher) {
        writePdf(root.resolve("a.pdf"), "Alpha")
        val folderId = scannedFolder()
        db.extractions.save(ExtractedText(fakeHash("1"), method, "old", 1, false, null, 1))
        val service = service()

        service.request(folderId)
        service.awaitDone()

        // Kept: its folder may have been deleted after filing.
        advanceUntilIdle()
        assertEquals("old", db.extractions.find(fakeHash("1"), method)?.text)
    }

    @Test
    fun cancelStopsTheRunAndKeepsWhatWasSaved() = runTest(dispatcher) {
        (1..3).forEach { writePdf(root.resolve("f$it.pdf"), "File $it") }
        val folderId = scannedFolder()
        val secondStarted = CompletableDeferred<Unit>()
        val blocking = object : TextExtractor by PdfTextLayerExtractor(ioDispatcher = dispatcher) {
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                // Only the first time: the run after the cancel finishes normally.
                if (target.relPath == "f2.pdf" && !secondStarted.isCompleted) {
                    secondStarted.complete(Unit)
                    awaitCancellation()
                }
                return PdfTextLayerExtractor(ioDispatcher = dispatcher).extract(root, target)
            }
        }
        val service = service(blocking)

        service.request(folderId)
        secondStarted.await()
        service.cancel()

        val stopped = assertIs<JobState.Cancelled<ExtractionProgress>>(service.awaitDone()).progress
        assertEquals(1, stopped.done)
        assertEquals(listOf("f2.pdf", "f3.pdf"), db.extractions.pending(folderId, setOf(FileType.PDF), method).map { it.relPath })

        // The worker goes on: a new request finishes the rest.
        service.request(folderId)
        withTimeout(10_000) { service.state.first { it is JobState.Completed } }
        assertTrue(db.extractions.pending(folderId, setOf(FileType.PDF), method).isEmpty())
    }

    @Test
    fun nothingRunsUntilRequested() = runTest(dispatcher) {
        writePdf(root.resolve("a.pdf"), "Alpha")
        scannedFolder()
        val service = service()

        advanceUntilIdle()

        assertEquals(JobState.Idle, service.state.value)
        assertNull(db.extractions.find(hashOf("a.pdf"), method))
    }

    @Test
    fun aRequestForSomeContentsOnlyReadsThose() = runTest(dispatcher) {
        writePdf(root.resolve("a.pdf"), "Alpha")
        writePdf(root.resolve("b.pdf"), "Bravo")
        val folderId = scannedFolder()
        val counting = CountingExtractor(PdfTextLayerExtractor(ioDispatcher = dispatcher))
        val service = service(counting)

        service.request(folderId, fileHashes = setOf(hashOf("b.pdf")))

        assertEquals(ExtractionProgress(folderId, total = 1, done = 1), assertIs<JobState.Completed<ExtractionProgress>>(service.awaitDone()).result)
        assertEquals(listOf("b.pdf"), counting.read)
        assertEquals(listOf("a.pdf"), db.extractions.pending(folderId, setOf(FileType.PDF), method).map { it.relPath })
    }

    @Test
    fun againReadsContentThatAlreadyHasText() = runTest(dispatcher) {
        writePdf(root.resolve("a.pdf"), "Alpha")
        val folderId = scannedFolder()
        db.extractions.save(ExtractedText(hashOf("a.pdf"), method, "stale", 1, false, null, 1))
        val service = service()

        // Without again there is nothing to do.
        service.request(folderId)
        assertEquals(JobState.Idle, service.state.value)

        service.request(folderId, fileHashes = setOf(hashOf("a.pdf")), again = true)

        service.awaitDone()
        assertEquals("Alpha", db.extractions.find(hashOf("a.pdf"), method)!!.text)
    }

    @Test
    fun aRequestDuringARunJoinsItAndSkipsWhatIsAlreadyQueued() = runTest(dispatcher) {
        (1..3).forEach { writePdf(root.resolve("f$it.pdf"), "File $it") }
        val folderId = scannedFolder()
        val release = CompletableDeferred<Unit>()
        val firstStarted = CompletableDeferred<Unit>()
        val gated = object : TextExtractor by PdfTextLayerExtractor(ioDispatcher = dispatcher) {
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                if (target.relPath == "f1.pdf") {
                    firstStarted.complete(Unit)
                    release.await()
                }
                return PdfTextLayerExtractor(ioDispatcher = dispatcher).extract(root, target)
            }
        }
        val service = service(gated)

        service.request(folderId, fileHashes = setOf(hashOf("f1.pdf"), hashOf("f2.pdf")))
        firstStarted.await()
        val running = assertIs<JobState.Running<ExtractionProgress>>(service.state.value).progress
        assertEquals(hashOf("f1.pdf"), running.currentFileHash)
        assertEquals(listOf(hashOf("f2.pdf")), running.queued)

        // f1 is being read and f2 is queued: only f3 is added.
        service.request(folderId)
        assertEquals(3, assertIs<JobState.Running<ExtractionProgress>>(service.state.value).progress.total)
        release.complete(Unit)

        assertEquals(ExtractionProgress(folderId, total = 3, done = 3), assertIs<JobState.Completed<ExtractionProgress>>(service.awaitDone()).result)
    }

    @Test
    fun pdfsAreReadBeforeImagesAndWhyAFileWasSkippedIsKept() = runTest(dispatcher) {
        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", root.resolve("a.png").toFile())
        writePdf(root.resolve("z.pdf"), "Zulu")
        val folderId = scannedFolder()
        val order = mutableListOf<String>()
        val pdfs = object : TextExtractor by PdfTextLayerExtractor(ioDispatcher = dispatcher) {
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                synchronized(order) { order += target.relPath }
                return PdfTextLayerExtractor(ioDispatcher = dispatcher).extract(root, target)
            }
        }
        val images = object : TextExtractor {
            override val method = ExtractionMethod.GLM_OCR
            override val fileTypes = setOf(FileType.PNG)
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                synchronized(order) { order += target.relPath }
                throw OllamaUnavailableException("http://localhost:11434")
            }
        }
        val service = service(pdfs, images)

        service.request(folderId)

        val done = assertIs<JobState.Completed<ExtractionProgress>>(service.awaitDone()).result
        assertEquals(listOf("z.pdf", "a.png"), order)
        assertEquals(1, done.skipped)
        assertEquals("Ollama isn’t running at http://localhost:11434", done.problem)
        assertEquals(listOf("a.png"), db.extractions.pending(folderId, setOf(FileType.PNG), ExtractionMethod.GLM_OCR).map { it.relPath })
    }

    @Test
    fun aRefusedApiKeyStopsTheRunInsteadOfSkippingEveryImage() = runTest(dispatcher) {
        // Different sizes: three contents, not one.
        for ((i, name) in listOf("a.png", "b.png", "c.png").withIndex()) {
            javax.imageio.ImageIO.write(java.awt.image.BufferedImage(4 + i, 4, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", root.resolve(name).toFile())
        }
        val folderId = scannedFolder()
        val order = mutableListOf<String>()
        val images = object : TextExtractor {
            override val method = ExtractionMethod.GLM_OCR
            override val fileTypes = setOf(FileType.PNG)
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                synchronized(order) { order += target.relPath }
                throw OllamaAccessDeniedException("http://server:8080", 401)
            }
        }
        val service = service(images)

        service.request(folderId)

        val stopped = assertIs<JobState.Cancelled<ExtractionProgress>>(service.awaitDone()).progress
        // One request, then no more: the others would be refused too.
        assertEquals(1, order.size)
        assertEquals(1, stopped.skipped)
        assertEquals(emptyList(), stopped.queued)
        assertEquals("The server at http://server:8080 refused access (HTTP 401): check the API key in Settings", stopped.problem)
        // Nothing was stored: all three are read next time.
        assertEquals(3, db.extractions.pending(folderId, setOf(FileType.PNG), ExtractionMethod.GLM_OCR).size)
    }

    // --- OCR of marked PDF pages ---

    /** Text layer of every PDF first, then OCR of the marked ones, then images: [order] records "step:file". */
    private inner class Steps(private val ollamaDown: Boolean = false) {
        val order = mutableListOf<String>()

        private fun record(step: String, target: ExtractionTarget) = synchronized(order) { order += "$step:${target.relPath}" }

        val textLayer = object : TextExtractor by PdfTextLayerExtractor(ioDispatcher = dispatcher) {
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                record("text", target)
                return PdfTextLayerExtractor(ioDispatcher = dispatcher).extract(root, target)
            }
        }
        val pdfOcr = object : TextExtractor {
            override val method = ExtractionMethod.PDF_OCR
            override val fileTypes = setOf(FileType.PDF)
            override val followUpOf = ExtractionMethod.PDF_TEXT_LAYER
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                record("ocr", target)
                if (ollamaDown) throw OllamaUnavailableException("http://localhost:11434")
                return TextExtraction.Text("ocr of ${target.relPath}", pageCount = 1, truncated = false)
            }
        }
        val images = object : TextExtractor {
            override val method = ExtractionMethod.GLM_OCR
            override val fileTypes = setOf(FileType.PNG)
            override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
                record("image", target)
                if (ollamaDown) throw OllamaUnavailableException("http://localhost:11434")
                return TextExtraction.Text("image ${target.relPath}", pageCount = null, truncated = false)
            }
        }

        fun service(settings: StateFlow<ExtractionSettings> = MutableStateFlow(ExtractionSettings())) = service(textLayer, pdfOcr, images, settings = settings)
    }

    private fun scansAndTexts() {
        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", root.resolve("d.png").toFile())
        writeImagePdf(root.resolve("a.pdf"), ImagePage(1f))
        writePdf(root.resolve("b.pdf"), "An ordinary text page with plenty of readable words on it")
        writeImagePdf(root.resolve("c.pdf"), ImagePage(1f), ImagePage(1f))
    }

    @Test
    fun everyPdfTextLayerFirstThenOcrOfTheMarkedOnesThenImages() = runTest(dispatcher) {
        scansAndTexts()
        val folderId = scannedFolder()
        val steps = Steps()
        val service = steps.service()

        service.request(folderId)

        val done = assertIs<JobState.Completed<ExtractionProgress>>(service.awaitDone()).result
        assertEquals(listOf("text:a.pdf", "text:b.pdf", "text:c.pdf", "ocr:a.pdf", "ocr:c.pdf", "image:d.png"), steps.order)
        // The OCR steps join the run as the text layer marks pages.
        assertEquals(6, done.total)
        assertEquals(listOf(1, 2), db.extractions.find(hashOf("c.pdf"), method)?.ocrPages)
        assertEquals(emptyList(), db.extractions.find(hashOf("b.pdf"), method)?.ocrPages)
        assertEquals("ocr of c.pdf", db.extractions.find(hashOf("c.pdf"), ExtractionMethod.PDF_OCR)?.text)
        assertNull(db.extractions.find(hashOf("b.pdf"), ExtractionMethod.PDF_OCR))

        // All done: another request reads nothing.
        steps.order.clear()
        service.request(folderId)
        advanceUntilIdle()
        assertEquals(emptyList(), steps.order)
    }

    @Test
    fun extractorsTurnedOffDontRunAndTheirFilesWaitUntilTurnedOn() = runTest(dispatcher) {
        scansAndTexts()
        val folderId = scannedFolder()
        val steps = Steps()
        val settings = MutableStateFlow(ExtractionSettings(pdfOcr = false, imageOcr = false))
        val service = steps.service(settings)
        assertFalse(service.supports(FileType.PNG, "png"))
        assertTrue(service.couldRead(FileType.PNG, "png"))
        assertNull(service.followUpFor(ExtractionMethod.PDF_TEXT_LAYER))

        service.request(folderId)
        service.awaitDone()
        assertEquals(listOf("text:a.pdf", "text:b.pdf", "text:c.pdf"), steps.order)

        // Turned on again: the next request reads the marked pages and the image.
        steps.order.clear()
        settings.value = ExtractionSettings()
        service.request(folderId)
        service.awaitDone()
        assertEquals(listOf("ocr:a.pdf", "ocr:c.pdf", "image:d.png"), steps.order)
    }

    @Test
    fun withoutOllamaMarkedPdfsStayMarkedAndTheNextRunOnlyDoesTheirOcr() = runTest(dispatcher) {
        scansAndTexts()
        val folderId = scannedFolder()
        val down = Steps(ollamaDown = true)
        val first = down.service()

        first.request(folderId)
        val skipped = assertIs<JobState.Completed<ExtractionProgress>>(first.awaitDone()).result
        assertEquals(3, skipped.skipped)
        assertEquals("Ollama isn’t running at http://localhost:11434", skipped.problem)
        assertEquals(listOf("a.pdf", "c.pdf"), db.extractions.pendingOcr(folderId, setOf(FileType.PDF), method, ExtractionMethod.PDF_OCR).map { it.relPath })
        first.shutdown()

        val up = Steps()
        val second = up.service()
        second.request(folderId)
        second.awaitDone()

        assertEquals(listOf("ocr:a.pdf", "ocr:c.pdf", "image:d.png"), up.order)
    }

    @Test
    fun oneMarkedPdfRequestedAloneGetsBothSteps() = runTest(dispatcher) {
        scansAndTexts()
        val folderId = scannedFolder()
        val steps = Steps()
        val service = steps.service()

        service.request(folderId, setOf(hashOf("a.pdf")))
        service.awaitDone()

        assertEquals(listOf("text:a.pdf", "ocr:a.pdf"), steps.order)
    }

    @Test
    fun againReadsTheTextLayerAndTheOcrOfMarkedPagesAgain() = runTest(dispatcher) {
        scansAndTexts()
        val folderId = scannedFolder()
        val steps = Steps()
        val service = steps.service()
        service.request(folderId, setOf(hashOf("a.pdf"), hashOf("b.pdf")))
        service.awaitDone()
        steps.order.clear()

        service.request(folderId, setOf(hashOf("a.pdf"), hashOf("b.pdf")), again = true)
        service.awaitDone()

        assertEquals(listOf("text:a.pdf", "text:b.pdf", "ocr:a.pdf"), steps.order)
    }

    @Test
    fun officeDocumentsAreReadByExtensionAndOtherZipsAreLeftAlone() = runTest(dispatcher) {
        root.resolve("budget.xlsx").outputStream().use { out ->
            XSSFWorkbook().use { it.createSheet("2026").createRow(0).createCell(0).setCellValue("Budget"); it.write(out) }
        }
        ZipOutputStream(root.resolve("tool.jar").outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
            zip.write("Manifest-Version: 1.0\n".toByteArray())
            zip.closeEntry()
        }
        root.resolve("notes.txt").writeText("Call the plumber")
        val folderId = scannedFolder()
        val service = service(PlainTextExtractor(ioDispatcher = dispatcher), OfficeDocumentExtractor(ioDispatcher = dispatcher))

        service.request(folderId)

        assertEquals(ExtractionProgress(folderId, total = 2, done = 2), assertIs<JobState.Completed<ExtractionProgress>>(service.awaitDone()).result)
        assertTrue("Budget" in db.extractions.find(hashOf("budget.xlsx"), ExtractionMethod.OFFICE_DOCUMENT)!!.text)
        assertEquals("Call the plumber", db.extractions.find(hashOf("notes.txt"), ExtractionMethod.PLAIN_TEXT)!!.text)
        assertNull(db.extractions.find(hashOf("tool.jar"), ExtractionMethod.OFFICE_DOCUMENT))
        assertEquals(listOf(ExtractionMethod.OFFICE_DOCUMENT), service.methodsFor(FileType.ZIP, "xlsx"))
        assertEquals(false, service.supports(FileType.ZIP, "jar"))
    }

    private class CountingExtractor(private val inner: TextExtractor) : TextExtractor by inner {
        val read = mutableListOf<String>()

        override suspend fun extract(root: String, target: ExtractionTarget): TextExtraction {
            synchronized(read) { read += target.relPath }
            return inner.extract(root, target)
        }
    }
}
