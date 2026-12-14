package cleaninglady.core.rotation

import cleaninglady.core.testing.ScannedFolder
import cleaninglady.core.testing.await
import cleaninglady.core.testing.pngBytes
import cleaninglady.core.testing.write
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.model.FileType
import cleaninglady.core.model.JobState
import cleaninglady.core.model.PageRotation
import cleaninglady.core.model.RotationTarget
import cleaninglady.core.model.ScanOptions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class RotationServiceTest {
    /** Main, the database, the app scope and IO: one thread, virtual time. */
    private val dispatcher = StandardTestDispatcher()
    private val folder = ScannedFolder(dispatcher)
    private val root = folder.root
    private val path = folder.path
    private val db = folder.db
    private val scope = folder.scope
    private val lock = folder.lock
    private val scanner = folder.scanner

    /** "sideways" in a file's text: turned 90° (sure); "unsure": a guess of 180°; else upright. Files it looked at, in order. */
    private val checked = mutableListOf<String>()
    private var detectorInstalled = true
    private val check = object : OrientationCheck {
        override suspend fun available() = detectorInstalled
        override suspend fun check(root: String, target: RotationTarget): List<PageRotation> {
            synchronized(checked) { checked += target.relPath }
            val text = String(Files.readAllBytes(Path.of(root).resolve(target.relPath)), Charsets.ISO_8859_1)
            return when {
                "sideways" in text -> listOf(PageRotation(target.fileHash, PageRotation.IMAGE, null, 90, 90, 12.0))
                "unsure" in text -> listOf(PageRotation(target.fileHash, PageRotation.IMAGE, null, null, 180, 2.0))
                else -> emptyList()
            }
        }
    }

    /** Rewrites the file as [rotatedText] ("upright" unless a test says otherwise), like turning it would. */
    private val rotated = mutableListOf<Pair<String, Map<Int, Int>>>()
    private var rotatedText = "upright now"
    private val rotator = object : FileRotator {
        override fun rotate(root: String, relPath: String, type: FileType, turns: Map<Int, Int>): Boolean {
            rotated += relPath to turns
            Files.writeString(Path.of(root).resolve(relPath), rotatedText)
            return true
        }
    }

    private val service = RotationService(
        db.folders, db.files, db.rotations, check, rotator, Sha256FileHasher(ioDispatcher = dispatcher), scanner, lock, scope, dispatcher, System::currentTimeMillis,
    )

    @AfterTest
    fun tearDown() {
        folder.close()
    }

    /** Files are PNGs by their magic bytes, followed by [text]. */
    private fun png(name: String, text: String) = root.write(name, pngBytes(text))

    private suspend fun scan(id: Long) = folder.scan(id)

    private suspend fun flagged(id: Long, count: Int) = db.rotations.observe(id).await { it.size == count }

    @Test
    fun checksNewContentAfterEveryScanOnlyOnce() = runTest(dispatcher) {
        png("a_sideways.png", "sideways 1")
        png("b_unsure.png", "unsure")
        png("c_upright.png", "fine")
        Files.writeString(root.resolve("notes.txt"), "sideways text file")
        val id = db.folders.add(path, ScanOptions(), 1).id
        service.start()

        scan(id)
        val pages = flagged(id, 2)

        assertEquals(listOf(90, null), pages.sortedBy { it.guess }.map { it.suggested })
        withTimeout(10_000) { service.state.first { it is JobState.Completed } }
        assertEquals(listOf("a_sideways.png", "b_unsure.png", "c_upright.png"), checked.sorted())

        png("d_sideways.png", "sideways 2")
        scan(id)
        flagged(id, 3)
        withTimeout(10_000) { service.state.first { it is JobState.Completed && it.result.total == 1 } }
        assertEquals(4, checked.size)
    }

    @Test
    fun checksNothingWhenTurnedOffOrWithoutTheDetector() = runTest(dispatcher) {
        png("a.png", "sideways")
        val off = db.folders.add(path, ScanOptions(checkRotation = false), 1).id
        service.start()
        scan(off)
        service.checkFolder(off)

        detectorInstalled = false
        db.folders.updateOptions(off, ScanOptions(checkRotation = true))
        service.refreshDetector()
        service.checkFolder(off)

        assertEquals(false, service.detector.value)
        assertEquals(emptyList(), checked)
    }

    @Test
    fun rotatesFilesThenRescansAndSkipsChangedOnes() = runTest(dispatcher) {
        png("a.png", "sideways a")
        png("b.png", "sideways b")
        val id = db.folders.add(path, ScanOptions(), 1).id
        service.start()
        scan(id)
        flagged(id, 2)
        withTimeout(10_000) { service.state.first { it is JobState.Completed } }
        val files = db.files.files(id).associateBy { it.relPath }
        png("b.png", "edited after the scan")

        val result = service.rotate(id, listOf(RotationRequest(files.getValue("a.png").id, mapOf(0 to 90)), RotationRequest(files.getValue("b.png").id, mapOf(0 to -90))))

        val done = assertIs<RotationResult.Done>(result)
        assertEquals(listOf("a.png"), done.rotated.map { it.relPath })
        assertEquals(listOf("b.png" to "Changed since the scan"), done.skipped.map { it.file.relPath to it.reason })
        assertEquals(listOf("a.png" to mapOf(0 to 90)), rotated)
        // The rotated content counts as checked; the edited one was checked anew and isn't sideways.
        flagged(id, 0)
    }

    @Test
    fun aRotatedFileIsNotCheckedAgain() = runTest(dispatcher) {
        png("a.png", "sideways a")
        val id = db.folders.add(path, ScanOptions(), 1).id
        service.start()
        scan(id)
        flagged(id, 1)
        withTimeout(10_000) { service.state.first { it is JobState.Completed } }
        // The detector would still call it sideways (a tilted page fools Tesseract), but the user chose the turn.
        rotatedText = "sideways still, says the detector"

        val firstScan = (scanner.state.value as JobState.Completed).result.scanId

        service.rotate(id, listOf(RotationRequest(db.files.files(id).single().id, mapOf(0 to 90))))

        // The rescan finds the new content, and it counts as checked already.
        withTimeout(10_000) { scanner.state.first { it is JobState.Completed && it.result.scanId > firstScan } }
        assertEquals(emptyList(), db.rotations.unchecked(id))
        flagged(id, 0)
        assertEquals(listOf("a.png"), checked, "the rotated content was not checked")
    }

    @Test
    fun dismissedPagesAreNotListedAgain() = runTest(dispatcher) {
        png("a.png", "sideways")
        val id = db.folders.add(path, ScanOptions(), 1).id
        service.start()
        scan(id)
        val page = flagged(id, 1).single()

        service.dismiss(listOf(page.key))

        flagged(id, 0)
    }
}
