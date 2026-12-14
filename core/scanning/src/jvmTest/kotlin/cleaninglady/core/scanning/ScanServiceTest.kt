package cleaninglady.core.scanning

import cleaninglady.core.filesystem.FileHasher
import cleaninglady.core.filesystem.Fingerprint
import cleaninglady.core.filesystem.FolderWalker
import cleaninglady.core.filesystem.NioFolderWalker
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FileWrite
import cleaninglady.core.model.JobState
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.model.ScanProgress
import cleaninglady.core.model.ScanStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScanServiceTest {

    private val root: Path = Files.createTempDirectory("scan")
    private val store = InMemoryStore()
    private val folderId = store.add(root.toString(), ScanOptions(), now = 0).id

    @AfterTest
    fun cleanUp() {
        root.toFile().setReadable(true)
        root.toFile().walkTopDown().forEach { it.setReadable(true) }
        root.toFile().deleteRecursively()
    }

    private fun write(rel: String, text: String) = root.resolve(rel).also { it.parent.createDirectories(); it.writeText(text) }
    private fun write(rel: String, bytes: ByteArray) = root.resolve(rel).also { it.parent.createDirectories(); it.writeBytes(bytes) }

    private fun TestScope.service(
        hasher: FileHasher = Sha256FileHasher(),
        batchSize: Int = 2,
        walker: FolderWalker = NioFolderWalker(),
    ): ScanService {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return ScanService(
            folders = store, scans = store, files = store,
            walker = walker, hasher = hasher,
            scope = CoroutineScope(backgroundScope.coroutineContext + dispatcher),
            ioDispatcher = dispatcher, clock = { testScheduler.currentTime }, workLock = WorkLock(), batchSize = batchSize,
        )
    }

    private suspend fun ScanService.scanToEnd(): JobState<ScanProgress> {
        assertTrue(start(folderId))
        return state.first { it !is JobState.Running }
    }

    private val pdf = "%PDF-1.7\n...".encodeToByteArray()
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)

    @Test
    fun firstScanStoresEveryFileWithHashTypeAndMismatch() = runTest {
        write("invoice.pdf", pdf)
        write("photos/beach.jpg", jpeg)
        write("photos/fake.pdf", jpeg) // a JPEG named .pdf
        write("notes.txt", "hello")
        write(".git/HEAD", "ref: refs/heads/main")

        val result = service().scanToEnd()

        val completed = assertIs<JobState.Completed<ScanProgress>>(result)
        with(completed.result.counts) {
            assertEquals(4, filesFound)
            assertEquals(4, filesNew)
            assertEquals(4, filesHashed)
            assertEquals(0, filesUnchanged)
            assertEquals(0, errors)
        }
        val files = store.files(folderId).associateBy { it.relPath }
        assertEquals(setOf("invoice.pdf", "notes.txt", "photos/beach.jpg", "photos/fake.pdf"), files.keys)
        assertEquals(FileType.PDF, files.getValue("invoice.pdf").detectedType)
        assertEquals(FileType.TEXT, files.getValue("notes.txt").detectedType)
        assertEquals(FileType.JPEG, files.getValue("photos/fake.pdf").detectedType)
        assertTrue(files.getValue("photos/fake.pdf").extensionMismatch)
        assertFalse(files.getValue("photos/beach.jpg").extensionMismatch)
        assertNotNull(files.getValue("notes.txt").fileHash)
        assertEquals(ScanStatus.COMPLETED, store.latest(folderId)!!.status)
    }

    @Test
    fun duplicatesAreFoundByContent() = runTest {
        write("a/report.pdf", pdf)
        write("b/report copy.pdf", pdf)
        write("c/other.pdf", "%PDF-1.4 different".encodeToByteArray())
        write("empty1.txt", ""); write("empty2.txt", "")

        service().scanToEnd()

        val summary = store.summary(folderId)
        assertEquals(1, summary.duplicateGroups)
        assertEquals(2, summary.duplicateFiles)
        assertEquals(pdf.size.toLong(), summary.reclaimableBytes)
        assertEquals(listOf("a/report.pdf", "b/report copy.pdf"), store.duplicateGroups(folderId).single().files.map { it.relPath })
    }

    @Test
    fun rescanOnlyRehashesNewAndChangedFilesAndRemovesDeletedOnes() = runTest {
        write("same.txt", "same")
        val changed = write("changed.txt", "v1")
        val deleted = write("deleted.txt", "bye")
        val scanner = service()
        scanner.scanToEnd()

        changed.writeText("version 2")
        Files.setLastModifiedTime(changed, FileTime.fromMillis(Files.getLastModifiedTime(changed).toMillis() + 5_000))
        deleted.deleteExisting()
        write("new.txt", "new")

        val result = assertIs<JobState.Completed<ScanProgress>>(scanner.scanToEnd())

        with(result.result.counts) {
            assertEquals(3, filesFound)
            assertEquals(1, filesUnchanged)
            assertEquals(1, filesChanged)
            assertEquals(1, filesNew)
            assertEquals(2, filesHashed)
            assertEquals(1, filesRemoved)
        }
        assertEquals(mapOf("same.txt" to 1, "changed.txt" to 2, "deleted.txt" to 1, "new.txt" to 1), store.upserts)
        assertEquals(listOf("changed.txt", "new.txt", "same.txt"), store.files(folderId).map { it.relPath })
        val firstScanId = store.find(folderId, "same.txt")!!.firstSeenScanId
        assertEquals(firstScanId, store.find(folderId, "changed.txt")!!.firstSeenScanId)
        assertTrue(store.find(folderId, "new.txt")!!.firstSeenScanId > firstScanId)
    }

    @Test
    fun anEbookScannedBeforeEbooksWereRecognisedIsReadAgainOnce() = runTest {
        val epub = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(26) + "mimetypeapplication/epub+zip".encodeToByteArray()
        write("Dune.epub", epub)
        write("archive.zip", byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0))
        val scanner = service()
        scanner.scanToEnd()
        assertEquals(FileType.EPUB, store.find(folderId, "Dune.epub")!!.detectedType)
        // As an older version stored it.
        val old = store.find(folderId, "Dune.epub")!!
        store.saveBatch(folderId, old.lastSeenScanId, listOf(FileWrite.Upsert(old.relPath, old.size, old.modifiedAt, old.fileHash, FileType.ZIP, false, null)))

        scanner.scanToEnd()
        scanner.scanToEnd()

        assertEquals(FileType.EPUB, store.find(folderId, "Dune.epub")!!.detectedType)
        // Read in the first scan, after being set back to ZIP, and nothing more; the plain ZIP never again.
        assertEquals(mapOf("Dune.epub" to 3, "archive.zip" to 1), store.upserts)
    }

    @Test
    fun unreadableFileIsRecordedAndScanCompletes() = runTest {
        write("ok.txt", "fine")
        write("locked.txt", "secret").toFile().setReadable(false)

        val result = assertIs<JobState.Completed<ScanProgress>>(service().scanToEnd())

        assertEquals(1, result.result.counts.errors)
        val locked = store.find(folderId, "locked.txt")!!
        assertEquals("Permission denied", locked.error)
        assertNull(locked.fileHash)
        assertEquals(1, store.summary(folderId).unreadable)
    }

    @Test
    fun unreadableFileIsRetriedOnRescan() = runTest {
        val locked = write("locked.txt", "secret").also { it.toFile().setReadable(false) }
        val scanner = service()
        scanner.scanToEnd()

        locked.toFile().setReadable(true)
        scanner.scanToEnd()

        val file = store.find(folderId, "locked.txt")!!
        assertNull(file.error)
        assertNotNull(file.fileHash)
    }

    @Test
    fun cancelKeepsFinishedWorkAndRemovesNothing() = runTest {
        write("old.txt", "from an earlier scan")
        val scanner = service()
        scanner.scanToEnd()
        root.resolve("old.txt").deleteExisting()
        write("a.txt", "a"); write("b.txt", "b"); write("c.txt", "c"); write("d.txt", "d")

        val gate = CompletableDeferred<Unit>()
        val reachedC = CompletableDeferred<Unit>()
        val blocking = object : FileHasher {
            val real = Sha256FileHasher()
            override suspend fun fingerprint(root: String, relPath: String): Fingerprint {
                if (relPath == "c.txt") { reachedC.complete(Unit); gate.await() }
                return real.fingerprint(root, relPath)
            }
        }
        val slowScanner = service(blocking, batchSize = 1)
        assertTrue(slowScanner.start(folderId))
        reachedC.await()
        slowScanner.cancel()
        val result = slowScanner.state.first { it !is JobState.Running }

        assertIs<JobState.Cancelled<ScanProgress>>(result)
        assertEquals(ScanStatus.CANCELLED, store.latest(folderId)!!.status)
        // a and b were saved; old.txt was not removed because the scan never finished.
        assertEquals(listOf("a.txt", "b.txt", "old.txt"), store.files(folderId).map { it.relPath })
    }

    @Test
    fun cancelStopsEvenWhenNothingSuspends() = runTest {
        (1..6).forEach { write("f$it.txt", "$it") }
        service().scanToEnd() // second scan finds only unchanged files: no hashing, no suspension

        lateinit var scanner: ScanService
        val cancellingWalker = object : FolderWalker {
            override fun walk(root: String, options: ScanOptions) =
                NioFolderWalker().walk(root, options).onEachIndexed { i, _ -> if (i == 2) scanner.cancel() }
        }
        scanner = service(walker = cancellingWalker)
        val result = scanner.scanToEnd()

        val cancelled = assertIs<JobState.Cancelled<ScanProgress>>(result)
        assertEquals(2, cancelled.progress.counts.filesFound) // stopped as the third entry arrived
        assertEquals(6, store.files(folderId).size, "nothing removed by a cancelled scan")
    }

    @Test
    fun shutdownMarksScanInterrupted() = runTest {
        write("a.txt", "a"); write("b.txt", "b")
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val blocking = object : FileHasher {
            override suspend fun fingerprint(root: String, relPath: String): Fingerprint {
                started.complete(Unit); gate.await(); error("unreachable")
            }
        }
        val scanner = service(blocking)
        assertTrue(scanner.start(folderId))
        started.await()

        scanner.shutdown()

        assertEquals(ScanStatus.INTERRUPTED, store.latest(folderId)!!.status)
        assertFalse(scanner.start(folderId), "no new scans after shutdown")
    }

    @Test
    fun onlyOneScanAtATime() = runTest {
        write("a.txt", "a")
        val gate = CompletableDeferred<Unit>()
        val blocking = object : FileHasher {
            val real = Sha256FileHasher()
            override suspend fun fingerprint(root: String, relPath: String): Fingerprint {
                gate.await(); return real.fingerprint(root, relPath)
            }
        }
        val scanner = service(blocking)
        assertTrue(scanner.start(folderId))
        assertFalse(scanner.start(folderId))

        gate.complete(Unit)
        assertIs<JobState.Completed<ScanProgress>>(scanner.state.first { it !is JobState.Running })
        assertTrue(scanner.start(folderId), "can scan again once finished")
    }

    @Test
    fun missingFolderFailsWithoutTouchingStoredFiles() = runTest {
        write("keep.txt", "keep")
        val scanner = service()
        scanner.scanToEnd()
        val moved = Files.createTempDirectory("moved")
        Files.move(root.resolve("keep.txt"), moved.resolve("keep.txt"))
        Files.delete(root)

        val result = scanner.scanToEnd()

        assertIs<JobState.Failed<ScanProgress>>(result)
        assertEquals(ScanStatus.FAILED, store.latest(folderId)!!.status)
        assertEquals(listOf("keep.txt"), store.files(folderId).map { it.relPath })
        moved.toFile().deleteRecursively()
        Files.createDirectories(root)
    }

    @Test
    fun recoverMarksLeftoverRunningScansInterrupted() = runTest {
        val staleScan = store.start(folderId, now = 1)

        assertEquals(1, service().recoverInterrupted())

        assertEquals(ScanStatus.INTERRUPTED, store.scan(staleScan)!!.status)
    }

    @Test
    fun unknownFolderIsNotStarted() = runTest {
        assertFalse(service().start(folderId = 999))
        assertIs<JobState.Idle>(service().state.value)
    }
}
