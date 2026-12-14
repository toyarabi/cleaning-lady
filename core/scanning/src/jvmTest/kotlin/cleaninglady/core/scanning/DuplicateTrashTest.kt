package cleaninglady.core.scanning

import cleaninglady.core.filesystem.FileTrash
import cleaninglady.core.filesystem.NioFolderWalker
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.model.JobState
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DuplicateTrashTest {

    private val root: Path = Files.createTempDirectory("trash")
    private val store = InMemoryStore()
    private val folderId = store.add(root.toString(), ScanOptions(), now = 0).id
    private val fakeTrash = FakeTrash()
    private val lock = WorkLock()

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    /** Stands in for the system Trash: the file really leaves the folder, so a rescan sees it gone. */
    private class FakeTrash(var available: Boolean = true, val failFor: Set<String> = emptySet()) : FileTrash {
        val moved = mutableListOf<String>()
        override val isAvailable get() = available
        override fun moveToTrash(root: String, relPath: String) {
            if (relPath in failFor) throw IOException("Permission denied")
            Files.delete(Path.of(root).resolve(relPath))
            moved += relPath
        }
    }

    /** [day] sets the modified time, so the oldest copy is known. */
    private fun write(rel: String, text: String, day: Int = 1) = root.resolve(rel).also {
        it.parent.createDirectories()
        it.writeText(text)
        Files.setLastModifiedTime(it, FileTime.fromMillis(day * 86_400_000L))
    }

    private class Services(val scanner: ScanService, val trash: DuplicateTrash)

    private fun TestScope.services(trash: FileTrash = fakeTrash): Services {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scanner = ScanService(
            folders = store, scans = store, files = store,
            walker = NioFolderWalker(), hasher = Sha256FileHasher(),
            scope = CoroutineScope(backgroundScope.coroutineContext + dispatcher),
            ioDispatcher = dispatcher, clock = { testScheduler.currentTime }, workLock = lock,
        )
        return Services(scanner, DuplicateTrash(store, store, Sha256FileHasher(), trash, scanner, lock, dispatcher))
    }

    private suspend fun ScanService.scanToEnd() {
        assertTrue(start(folderId))
        state.first { it !is JobState.Running }
    }

    /** Moves to the Trash and waits for the rescan that follows. */
    private suspend fun Services.moveAndRecheck(keep: Map<FileHash, Long> = emptyMap()): TrashResult.Done {
        val result = assertIs<TrashResult.Done>(trash.moveToTrash(folderId, keep))
        scanner.state.first { it !is JobState.Running }
        return result
    }

    private fun onDisk() = root.toFile().walkTopDown().filter { it.isFile }.map { it.relativeTo(root.toFile()).path }.sorted().toList()
    private fun ids() = store.files(folderId).associate { it.relPath to it.id }
    private fun hashOf(rel: String) = store.files(folderId).single { it.relPath == rel }.fileHash!!

    @Test
    fun keepsTheOldestByDefaultMovesTheRestAndRechecks() = runTest {
        write("a.txt", "same", day = 1)
        write("sub/b.txt", "same", day = 2)
        write("c.txt", "same", day = 3)
        write("unique.txt", "only one")
        val s = services()
        s.scanner.scanToEnd()
        assertEquals(1, store.duplicateGroups(folderId).size)

        val result = s.moveAndRecheck()

        assertEquals(listOf("c.txt", "sub/b.txt"), result.moved.map { it.relPath }.sorted())
        assertEquals(8L, result.movedBytes)
        assertEquals(listOf("a.txt", "unique.txt"), onDisk())
        // Rechecked: no duplicates left anywhere the app reads them from.
        assertTrue(store.duplicateGroups(folderId).isEmpty())
        assertEquals(0L, store.summary(folderId).duplicateGroups)
        assertEquals(listOf("a.txt", "unique.txt"), store.files(folderId).map { it.relPath })
    }

    @Test
    fun keepsTheCopyTheUserChose() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        write("c.txt", "same", day = 3)
        val s = services()
        s.scanner.scanToEnd()

        s.moveAndRecheck(mapOf(hashOf("a.txt") to ids().getValue("b.txt")))

        assertEquals(listOf("b.txt"), onDisk())
    }

    @Test
    fun aKeepIdFromAnotherGroupFallsBackToTheOldest() = runTest {
        write("a1.txt", "alpha", day = 1)
        write("a2.txt", "alpha", day = 2)
        write("b1.txt", "bravo", day = 1)
        write("b2.txt", "bravo", day = 2)
        val s = services()
        s.scanner.scanToEnd()

        s.moveAndRecheck(mapOf(hashOf("a1.txt") to ids().getValue("b2.txt"), hashOf("b1.txt") to 9_999))

        assertEquals(listOf("a1.txt", "b1.txt"), onDisk())
    }

    @Test
    fun aCopyChangedAfterTheScanIsLeftInPlace() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        write("c.txt", "same", day = 3)
        val s = services()
        s.scanner.scanToEnd()
        write("b.txt", "edited since the scan", day = 2)

        val result = s.moveAndRecheck()

        assertEquals(listOf("c.txt"), result.moved.map { it.relPath })
        assertEquals(listOf("b.txt" to "Changed since the scan"), result.skipped.map { it.file.relPath to it.reason })
        assertEquals(listOf("a.txt", "b.txt"), onDisk())
    }

    @Test
    fun whenTheKeptCopyIsGoneNothingInItsGroupMoves() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        write("c.txt", "same", day = 3)
        val s = services()
        s.scanner.scanToEnd()
        Files.delete(root.resolve("a.txt")) // the oldest, kept by default

        val result = s.moveAndRecheck()

        assertTrue(result.moved.isEmpty())
        assertEquals(2, result.skipped.size)
        assertEquals(listOf("b.txt", "c.txt"), onDisk())
    }

    @Test
    fun aFailedMoveIsReportedAndTheOthersStillMove() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        write("c.txt", "same", day = 3)
        val s = services(FakeTrash(failFor = setOf("b.txt")))
        s.scanner.scanToEnd()

        val result = s.moveAndRecheck()

        assertEquals(listOf("c.txt"), result.moved.map { it.relPath })
        assertEquals(listOf("b.txt" to "Permission denied"), result.skipped.map { it.file.relPath to it.reason })
        assertEquals(listOf("a.txt", "b.txt"), onDisk())
        assertEquals(1, store.duplicateGroups(folderId).size)
    }

    @Test
    fun withoutATrashNothingIsTouched() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        val s = services(FakeTrash(available = false))
        s.scanner.scanToEnd()

        assertEquals(TrashResult.Unavailable, s.trash.moveToTrash(folderId, emptyMap()))
        assertEquals(listOf("a.txt", "b.txt"), onDisk())
    }

    @Test
    fun aScanAndMovingToTheTrashNeverRunTogether() = runTest {
        write("a.txt", "same", day = 1)
        write("b.txt", "same", day = 2)
        val s = services()
        s.scanner.scanToEnd()

        assertTrue(lock.tryAcquire()) // as if the other job were running
        assertEquals(TrashResult.Busy, s.trash.moveToTrash(folderId, emptyMap()))
        assertFalse(s.scanner.start(folderId))
        assertEquals(listOf("a.txt", "b.txt"), onDisk())
        lock.release()

        s.moveAndRecheck()
        assertEquals(listOf("a.txt"), onDisk())
    }

    /** Whatever the user picks, including ids from other groups or none, exactly one copy of each group stays. */
    @Test
    fun anyChoicesLeaveExactlyOneCopyOfEachFileOnDisk() = runTest {
        val random = Random(3)
        repeat(15) { round ->
            root.toFile().listFiles()?.forEach { it.deleteRecursively() }
            val contents = (1..random.nextInt(1, 5)).map { "content $round-$it" }
            contents.forEachIndexed { g, text ->
                // Days unique to the round: a same-size file with the previous round's time would count as unchanged.
                repeat(random.nextInt(2, 5)) { copy -> write("g$g/copy$copy.txt", text, day = round * 10 + random.nextInt(1, 4)) }
            }
            val s = services()
            s.scanner.scanToEnd()
            val allIds = ids().values.toList()
            val keep = store.duplicateGroups(folderId).associate { g ->
                g.fileHash to when (random.nextInt(3)) {
                    0 -> g.files.random(random).id
                    1 -> allIds.random(random)
                    else -> -1L
                }
            }

            s.moveAndRecheck(keep)

            val remaining = onDisk().groupBy { root.resolve(it).toFile().readText() }
            assertEquals(contents.toSet(), remaining.keys, "round $round")
            remaining.forEach { (text, files) -> assertEquals(1, files.size, "round $round: $text kept $files") }
            assertTrue(store.duplicateGroups(folderId).isEmpty(), "round $round")
        }
    }
}
