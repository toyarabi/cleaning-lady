package cleaninglady.core.sorting

import cleaninglady.core.filesystem.FolderPaths
import cleaninglady.core.filesystem.NioFileTransfer
import cleaninglady.core.filesystem.NioFolderWalker
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.model.ArchiveCheck
import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.FilingOutcome
import cleaninglady.core.model.FilingRecord
import cleaninglady.core.model.SortMode
import cleaninglady.core.testing.InMemorySettings
import cleaninglady.core.testing.ScannedFolder
import cleaninglady.core.testing.hashOfText
import cleaninglady.core.testing.write
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class KnownContentServiceTest {
    private val dispatcher = StandardTestDispatcher()
    private val folder = ScannedFolder(dispatcher)
    private val db = folder.db
    private val other: Path = Files.createTempDirectory("Downloads")
    private val archive: Path = Files.createTempDirectory("Archive")
    private val archivePath = FolderPaths.normalize(archive.toString())
    private val settings = InMemorySettings(ClassificationSettings(destination = archivePath))

    private val service = KnownContentService(
        db.folders, db.files, db.filings, settings, NioFolderWalker(), Sha256FileHasher(ioDispatcher = dispatcher), NioFileTransfer(),
        dispatcher, FolderPaths::normalize,
    )

    @AfterTest
    fun tearDown() {
        folder.close()
        other.toFile().deleteRecursively()
        archive.toFile().deleteRecursively()
    }

    private fun record(text: String, outcome: FilingOutcome, filedAt: Long, target: String? = "Medical/$text") = db.filings.record(
        FilingRecord(
            runAt = filedAt, filedAt = filedAt, fileHash = hashOfText(text), size = text.length.toLong(), sourceFolder = "/old", sourcePath = text,
            destination = archivePath, mode = SortMode.COPY, outcome = outcome, target = target, type = null, date = null,
        ),
    )

    @Test
    fun copiesInOtherScannedFoldersAndTheFilingHistory() = runTest(dispatcher) {
        folder.write("a.txt", "seen in Downloads")
        folder.write("b.txt", "filed")
        folder.write("c.txt", "filed, then undone")
        folder.write("d.txt", "never seen")
        folder.write("empty.txt", "")
        other.write("x/a copy.txt", "seen in Downloads")
        other.write("empty too.txt", "")
        val id = folder.addAndScan()
        folder.scan(folder.addFolder(path = FolderPaths.normalize(other.toString())))
        record("filed", FilingOutcome.COPIED, filedAt = 10)
        record("filed", FilingOutcome.FAILED, filedAt = 20)
        record("filed, then undone", FilingOutcome.MOVED, filedAt = 10)
        record("filed, then undone", FilingOutcome.UNDONE, filedAt = 20)

        val known = service.fromRecords(id)

        assertEquals(setOf(hashOfText("seen in Downloads"), hashOfText("filed")), known.keys)
        assertEquals(listOf(FolderPaths.normalize(other.toString()) + "/x/a copy.txt"), known.getValue(hashOfText("seen in Downloads")).inOtherFolders)
        // A failed step after it changes nothing: still filed by the copy.
        assertEquals(FilingOutcome.COPIED, known.getValue(hashOfText("filed")).filed?.outcome)
    }

    @Test
    fun aFolderInsideAnotherScannedFolderIsNotACopyOfItself() = runTest(dispatcher) {
        folder.write("sub/a.txt", "one file")
        val id = folder.addAndScan()
        folder.scan(folder.addFolder(path = folder.path + "/sub"))

        assertEquals(emptyMap(), service.fromRecords(id))
    }

    @Test
    fun theArchiveIsComparedByContentNotByName() = runTest(dispatcher) {
        folder.write("scan.pdf", "same content")
        folder.write("new.pdf", "not archived")
        archive.write("Medical/2026-03/renamed by hand.pdf", "same content")
        archive.write("Medical/2026-03/new.pdf", "other content, same name")
        val id = folder.addAndScan()

        val check = assertIs<ArchiveCheck.Done>(service.inArchive(id))

        assertEquals(mapOf(hashOfText("same content") to listOf("Medical/2026-03/renamed by hand.pdf")), check.found)
    }

    @Test
    fun withoutADestinationTheArchiveIsntChecked() = runTest(dispatcher) {
        val id = folder.addAndScan()
        settings.classification.value = ClassificationSettings(destination = " ")

        assertEquals(ArchiveCheck.NoDestination, service.inArchive(id))
    }
}
