package cleaninglady.core.classification

import cleaninglady.core.model.ClassificationOrigin
import cleaninglady.core.testing.fakeHash
import cleaninglady.core.database.DatabaseFactory
import cleaninglady.core.model.ClassificationProgress
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractedText
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FileWrite
import cleaninglady.core.model.FoundDate
import cleaninglady.core.model.JobState
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.ollama.OllamaConnectionLostException
import cleaninglady.core.ollama.OllamaException
import cleaninglady.core.ollama.OllamaUnavailableException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The service on a fake model, an in-memory database and virtual time: the service's scope and
 * dispatcher are the test's, so every step runs when the test lets it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ClassificationServiceTest {
    private val db = DatabaseFactory.inMemory()
    private val folderId = db.folders.add("/inbox", ScanOptions(), 1).id

    @AfterTest
    fun tearDown() = db.close()

    private fun hash(c: Char) = fakeHash(c)

    /** Files by name: a .jpg is a JPEG, an .epub an EPUB, anything else a PDF; each with its own content. */
    private fun files(vararg files: Pair<String, FileHash>) = db.files.saveBatch(
        folderId,
        db.scans.start(folderId, now = 1),
        files.map { (rel, fileHash) ->
            val type = when (rel.substringAfterLast('.').lowercase()) {
                "jpg" -> FileType.JPEG
                "epub" -> FileType.EPUB
                else -> FileType.PDF
            }
            FileWrite.Upsert(rel, 10, 7, fileHash, type, extensionMismatch = false, error = null)
        },
    )

    private fun text(fileHash: FileHash, text: String, method: ExtractionMethod = ExtractionMethod.PDF_TEXT_LAYER) =
        db.extractions.save(ExtractedText(fileHash, method, text, pageCount = 1, truncated = false, error = null, extractedAt = 5))

    /** Answers by the text: "tax office" → OFFICIAL, "photo" → PHOTO, anything else an invoice dated 2026-03-04. */
    private class FakeModel : Classifier {
        val asked = mutableListOf<String>()
        var unavailable = false

        /** Thrown instead of an answer for a text containing its key. */
        val failures = mutableMapOf<String, Exception>()

        /** When set, an answer waits for it. */
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun ensureAvailable() {
            if (unavailable) throw OllamaUnavailableException("http://localhost:11434")
        }

        override suspend fun classify(text: String, label: String, image: Boolean): Classifier.Result {
            asked += label
            gate?.await()
            failures.entries.firstOrNull { it.key in text }?.let { throw it.value }
            val type = when {
                "tax office" in text -> DocumentType("OFFICIAL")
                "photo" in text && image -> DocumentType.PHOTO
                else -> DocumentType("INVOICE")
            }
            val date = LocalDate(2026, 3, 4)
            return Classifier.Result(type, 0.9, "because", listOf(FoundDate(date, "line")), date, trimmed = false, overflow = false, model = "fake")
        }
    }

    private val model = FakeModel()
    private val taken = LocalDate(2019, 7, 14)

    private fun TestScope.service() = ClassificationService(
        db.extractions, db.classifications, model, backgroundScope, StandardTestDispatcher(testScheduler), clock = { 42 },
        photoDates = { _, _ -> PhotoDates(listOf(FoundDate(taken, "taken")), taken) },
        leftOut = db.leftOut,
    )

    private suspend fun ClassificationService.awaitEnd(): JobState<ClassificationProgress> =
        state.first { it is JobState.Completed || it is JobState.Cancelled || it is JobState.Failed }

    @Test
    fun classifiesTheDocumentsWithTextFromTheirBestText() = runTest {
        files("scan.pdf" to hash('a'), "tax.pdf" to hash('b'), "no text.pdf" to hash('c'))
        text(hash('a'), "half a text layer")
        text(hash('a'), "the whole page", ExtractionMethod.PDF_OCR)
        text(hash('b'), "tax office decision")
        val service = service()

        service.request(folderId)
        val end = assertIs<JobState.Completed<ClassificationProgress>>(service.awaitEnd())

        assertEquals(2, end.result.done)
        assertEquals(listOf("scan.pdf", "tax.pdf"), model.asked)
        val scan = db.classifications.find(hash('a'))!!
        assertEquals(DocumentType("INVOICE"), scan.type)
        assertEquals(ExtractionMethod.PDF_OCR, scan.sourceMethod)
        assertEquals(42, scan.classifiedAt)
        assertEquals(DocumentType("OFFICIAL"), db.classifications.find(hash('b'))!!.type)
        assertNull(db.classifications.find(hash('c')))
    }

    @Test
    fun anEbookAndAPhotoNeedNoModel() = runTest {
        files("book.epub" to hash('a'), "beach.jpg" to hash('b'))
        text(hash('b'), "  ", ExtractionMethod.GLM_OCR)
        val service = service()

        service.request(folderId)
        service.awaitEnd()

        assertTrue(model.asked.isEmpty())
        val book = db.classifications.find(hash('a'))!!
        assertEquals(DocumentType.EBOOK, book.type)
        assertEquals(ClassificationOrigin.FILE_FORMAT, book.origin)
        val photo = db.classifications.find(hash('b'))!!
        assertEquals(DocumentType.PHOTO, photo.type)
        assertNull(photo.confidence)
        assertEquals(taken, photo.date)
    }

    @Test
    fun aPhotoByTheModelIsDatedWhenItWasTaken() = runTest {
        files("receipt.jpg" to hash('a'))
        text(hash('a'), "a photo of a beach", ExtractionMethod.GLM_OCR)
        val service = service()

        service.request(folderId)
        service.awaitEnd()

        val photo = db.classifications.find(hash('a'))!!
        assertEquals(DocumentType.PHOTO, photo.type)
        assertEquals(taken, photo.date)
        assertEquals(listOf(taken, LocalDate(2026, 3, 4)), photo.dates.map { it.date })
    }

    @Test
    fun classifiedDocumentsAreAskedAgainOnlyOnARerunWhichKeepsCorrectionsUnlessStartingOver() = runTest {
        files("a.pdf" to hash('a'))
        text(hash('a'), "invoice")
        val service = service()
        service.request(folderId)
        service.awaitEnd()
        db.classifications.setUserType(hash('a'), DocumentType("MEDICAL"))
        db.classifications.confirm(hash('a'))

        service.request(folderId)
        runCurrent()
        assertEquals(1, model.asked.size, "already classified: not asked again")

        service.request(folderId, again = true)
        service.awaitEnd()
        assertEquals(2, model.asked.size)
        assertEquals(DocumentType("MEDICAL"), db.classifications.find(hash('a'))!!.userType)
        assertTrue(db.classifications.find(hash('a'))!!.reviewed)

        service.request(folderId, again = true, startOver = true)
        service.awaitEnd()
        val over = db.classifications.find(hash('a'))!!
        assertNull(over.userType)
        assertEquals(false, over.reviewed)
    }

    @Test
    fun startingOverWhileOllamaIsDownKeepsTheReview() = runTest {
        files("a.pdf" to hash('a'))
        text(hash('a'), "invoice")
        val service = service()
        service.request(folderId)
        service.awaitEnd()
        db.classifications.setUserType(hash('a'), DocumentType("MEDICAL"))
        model.unavailable = true

        service.request(folderId, again = true, startOver = true)
        val failed = assertIs<JobState.Failed<ClassificationProgress>>(service.awaitEnd())

        assertEquals("Ollama isn’t running at http://localhost:11434", failed.message)
        assertEquals(DocumentType("MEDICAL"), db.classifications.find(hash('a'))!!.userType)
    }

    @Test
    fun ollamaGoneMidRunEndsTheRunAndDropsTheQueue() = runTest {
        files("a.pdf" to hash('a'), "b.pdf" to hash('b'), "c.pdf" to hash('c'))
        text(hash('a'), "invoice")
        text(hash('b'), "breaks the connection")
        text(hash('c'), "invoice")
        model.failures["breaks"] = OllamaConnectionLostException("http://localhost:11434", IOException("Connection reset"))
        val service = service()

        service.request(folderId)
        val failed = assertIs<JobState.Failed<ClassificationProgress>>(service.awaitEnd())

        assertEquals(1, failed.progress.done)
        assertEquals(listOf("a.pdf", "b.pdf"), model.asked)
        assertNull(db.classifications.find(hash('c')))
    }

    @Test
    fun anAnswerThatCantBeUsedSkipsThatDocumentOnly() = runTest {
        files("a.pdf" to hash('a'), "b.pdf" to hash('b'))
        text(hash('a'), "gibberish")
        text(hash('b'), "invoice")
        model.failures["gibberish"] = OllamaException("fake answered something that isn’t JSON")
        val service = service()

        service.request(folderId)
        val end = assertIs<JobState.Completed<ClassificationProgress>>(service.awaitEnd())

        assertEquals(1, end.result.done)
        assertEquals(1, end.result.skipped)
        assertEquals("fake answered something that isn’t JSON", end.result.problem)
        assertNull(db.classifications.find(hash('a')))
    }

    @Test
    fun stopEndsTheRunAndKeepsWhatWasSaved() = runTest {
        files("a.pdf" to hash('a'), "b.pdf" to hash('b'))
        text(hash('a'), "invoice")
        text(hash('b'), "invoice")
        val service = service()
        service.request(folderId)
        service.state.first { it is JobState.Running && it.progress.done == 1 }
        model.gate = CompletableDeferred()
        service.state.first { (it as? JobState.Running)?.progress?.currentFile == "b.pdf" }

        service.cancel()
        val stopped = assertIs<JobState.Cancelled<ClassificationProgress>>(service.awaitEnd())

        assertEquals(1, stopped.progress.done)
        assertEquals(DocumentType("INVOICE"), db.classifications.find(hash('a'))!!.type)
        assertNull(db.classifications.find(hash('b')))
    }

    @Test
    fun leftOutDocumentsAreNeverQueuedAndARequestDuringARunJoinsIt() = runTest {
        files("a.pdf" to hash('a'), "b.pdf" to hash('b'), "out.pdf" to hash('c'))
        listOf('a', 'b', 'c').forEach { text(hash(it), "invoice") }
        db.leftOut.set(folderId, listOf(hash('c')), leftOut = true)
        model.gate = CompletableDeferred()
        val service = service()

        service.request(folderId, setOf(hash('a')))
        service.state.first { (it as? JobState.Running)?.progress?.currentFile == "a.pdf" }
        // Asked again for a (being classified) and for b: only b is added, to the same run.
        service.request(folderId)
        val running = service.state.first { it is JobState.Running && it.progress.total == 2 }
        assertEquals(listOf(hash('b')), (running as JobState.Running).progress.queued)
        model.gate!!.complete(Unit)

        val end = assertIs<JobState.Completed<ClassificationProgress>>(service.awaitEnd())
        assertEquals(2, end.result.done)
        assertEquals(listOf("a.pdf", "b.pdf"), model.asked)
        assertNull(db.classifications.find(hash('c')))
    }
}
