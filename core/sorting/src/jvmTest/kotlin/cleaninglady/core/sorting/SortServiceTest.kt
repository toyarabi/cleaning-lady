package cleaninglady.core.sorting

import cleaninglady.core.model.value.FileHash
import cleaninglady.core.testing.await
import cleaninglady.core.testing.DeletingTrash
import cleaninglady.core.testing.InMemorySettings
import cleaninglady.core.testing.ScannedFolder
import cleaninglady.core.testing.classify
import cleaninglady.core.testing.hashOfText
import cleaninglady.core.testing.sha256Hex
import cleaninglady.core.testing.tree
import cleaninglady.core.testing.write
import cleaninglady.core.filesystem.FolderPaths
import cleaninglady.core.filesystem.NioFileTransfer
import cleaninglady.core.filesystem.NioFolderWalker
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FilingOutcome
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractedText
import cleaninglady.core.model.JobState
import cleaninglady.core.model.SortMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SortServiceTest {
    /** Main, the database, the app scope and IO: one thread, virtual time. */
    private val dispatcher = StandardTestDispatcher()
    private val folder = ScannedFolder(dispatcher)
    private val inbox = folder.root
    private val archive: Path = Files.createTempDirectory("Archive")
    private val inboxPath = folder.path
    private val archivePath = FolderPaths.normalize(archive.toString())
    private val db = folder.db
    private val lock = folder.lock
    private val scanner = folder.scanner
    private val settings = InMemorySettings(ClassificationSettings(destination = archivePath))
    private val trash = DeletingTrash()
    private val trashed = trash.trashed

    private val service = SortService(
        db.folders, db.files, db.classifications, db.filings, settings, NioFolderWalker(), Sha256FileHasher(ioDispatcher = dispatcher), NioFileTransfer(), trash,
        scanner, lock, dispatcher, FolderPaths::normalize, clock = { 1_000L }, leftOut = db.leftOut, readable = null,
    )

    /** Lists every file: what isn't a ".pdf" (the test's documents) is an "other file". */
    private val all = SortService(
        db.folders, db.files, db.classifications, db.filings, settings, NioFolderWalker(), Sha256FileHasher(ioDispatcher = dispatcher), NioFileTransfer(), trash,
        scanner, lock, dispatcher, FolderPaths::normalize, clock = { 1_000L }, leftOut = db.leftOut,
        readable = { _, extension -> extension == "pdf" },
    )

    @AfterTest
    fun tearDown() {
        folder.close()
        archive.toFile().deleteRecursively()
    }

    private fun write(root: Path, rel: String, text: String) = root.write(rel, text)

    private fun classify(text: String, type: DocumentType, date: LocalDate?, confirmed: Boolean = true) = db.classify(text, type, date, confirmed)

    private suspend fun scan(): Long = folder.addAndScan()

    /**
     * faktura.pdf and copies/faktura kopia.pdf: one invoice (placed + extra copy); old.pdf: already
     * in the archive under another name; undated.pdf: a contract without a date; draft.pdf: not
     * confirmed; policy.pdf: Insurance, switched off.
     */
    private suspend fun setUp(): Long {
        write(inbox, "faktura.pdf", "F")
        write(inbox, "copies/faktura kopia.pdf", "F")
        // The oldest copy is the one placed, as the Duplicates tab keeps the oldest.
        Files.setLastModifiedTime(inbox.resolve("faktura.pdf"), FileTime.fromMillis(1_000_000))
        write(inbox, "old.pdf", "O")
        write(inbox, "undated.pdf", "U")
        write(inbox, "draft.pdf", "D")
        write(inbox, "policy.pdf", "W")
        write(inbox, "new.pdf", "X")
        write(archive, "Official/2025-01/renamed by hand.pdf", "O")
        val id = scan()
        classify("F", DocumentType("INVOICE"), LocalDate(2026, 3, 4))
        classify("O", DocumentType("OFFICIAL"), LocalDate(2025, 1, 2))
        classify("U", DocumentType("CONTRACT"), null)
        classify("D", DocumentType("MEDICAL"), LocalDate(2026, 1, 1), confirmed = false)
        classify("W", DocumentType("INSURANCE"), null)
        db.extractions.save(ExtractedText(hashOfText("X"), ExtractionMethod.PLAIN_TEXT, "not classified yet", pageCount = 1, truncated = false, error = null, extractedAt = 1))
        settings.classification.value = settings.classification.value.let { c ->
            c.copy(rules = c.rules + (DocumentType("INSURANCE") to c.rule(DocumentType("INSURANCE")).copy(sort = false)))
        }
        return id
    }

    private fun SortPlan.actions() = items.associate { it.file.relPath to it.action }

    @Test
    fun dryRunFindsArchivedContentUnderAnyNameAndTouchesNothing() = runTest(dispatcher) {
        val id = setUp()
        val before = tree(inbox) to tree(archive)
        val plan = service.plan(id)
        val target = "Invoice/2026-03/faktura__${sha256Hex("F").take(8)}.pdf"
        assertEquals(
            mapOf(
                "faktura.pdf" to SortAction.Place(target),
                "copies/faktura kopia.pdf" to SortAction.ExtraCopy("faktura.pdf", target),
                "old.pdf" to SortAction.AlreadyArchived(listOf("Official/2025-01/renamed by hand.pdf")),
                "undated.pdf" to SortAction.Held(HoldReason.NEEDS_DATE),
                "policy.pdf" to SortAction.Held(HoldReason.TYPE_OFF),
                "draft.pdf" to SortAction.Held(HoldReason.NOT_CONFIRMED),
                "new.pdf" to SortAction.Held(HoldReason.NOT_CLASSIFIED),
            ),
            plan.actions(),
        )
        assertEquals(listOf(1, 2, 4), listOf(plan.toPlace, plan.alreadyThere, plan.held))
        assertEquals(before, tree(inbox) to tree(archive))
    }

    @Test
    fun aContentLeftOutIsHeldWhateverItsCopiesAreCalled() = runTest(dispatcher) {
        val id = setUp()
        db.leftOut.set(id, listOf(hashOfText("F"), hashOfText("O")), leftOut = true)

        val actions = service.plan(id).actions()

        assertEquals(SortAction.Held(HoldReason.LEFT_OUT), actions["faktura.pdf"])
        assertEquals(SortAction.Held(HoldReason.LEFT_OUT), actions["copies/faktura kopia.pdf"])
        // Not looked for in the archive either: it is held, not "already there".
        assertEquals(SortAction.Held(HoldReason.LEFT_OUT), actions["old.pdf"])
        assertEquals(SortAction.Held(HoldReason.NEEDS_DATE), actions["undated.pdf"])
    }

    @Test
    fun moveSendsCopiesAlreadyInTheArchiveToTheTrash() = runTest(dispatcher) {
        val id = setUp()
        val plan = service.plan(id)
        val result = assertIs<SortResult.Done>(service.apply(plan))
        val target = "Invoice/2026-03/faktura__${sha256Hex("F").take(8)}.pdf"
        assertEquals(setOf(target, "Official/2025-01/renamed by hand.pdf"), tree(archive))
        assertEquals("F", Files.readString(archive.resolve(target)))
        assertEquals(setOf("undated.pdf", "draft.pdf", "policy.pdf", "new.pdf"), tree(inbox))
        assertEquals(setOf("copies/faktura kopia.pdf", "old.pdf"), trashed.toSet())
        val outcomes = result.outcomes.associate { it.item.file.relPath to it.outcome }
        assertEquals(Outcome.Moved(target), outcomes["faktura.pdf"])
        assertEquals(Outcome.Trashed(target), outcomes["copies/faktura kopia.pdf"])
        assertEquals(Outcome.Trashed("Official/2025-01/renamed by hand.pdf"), outcomes["old.pdf"])

        // Sorting again finds nothing new to place.
        scanner.state.await { it is JobState.Completed }
        assertEquals(0, service.plan(id).toPlace)
    }

    @Test
    fun thePreviewDoesNotReadTheDestination() = runTest(dispatcher) {
        val id = setUp()
        val plan = service.plan(id, checkDestination = false)
        assertIs<SortAction.Place>(plan.actions()["old.pdf"])
        // Where a document not confirmed yet would go.
        assertEquals("Medical/2026-01/draft__${sha256Hex("D").take(8)}.pdf", plan.items.first { it.file.relPath == "draft.pdf" }.target)
    }

    @Test
    fun undoPutsMovedFilesBack() = runTest(dispatcher) {
        val id = setUp()
        val plan = service.plan(id)
        val done = assertIs<SortResult.Done>(service.apply(plan)).outcomes
        scanner.state.await { it is JobState.Completed }
        val undone = assertIs<SortResult.Done>(service.undo(plan, done)).outcomes
        assertEquals(listOf("faktura.pdf" to Outcome.MovedBack), undone.map { it.item.file.relPath to it.outcome })
        assertEquals("F", Files.readString(inbox.resolve("faktura.pdf")))
        assertEquals(setOf("Official/2025-01/renamed by hand.pdf"), tree(archive))
    }

    @Test
    fun onlyTheCheckedTypesAreFiled() = runTest(dispatcher) {
        val id = setUp()
        val plan = service.plan(id).only(setOf(DocumentType("OFFICIAL")))
        assertEquals(listOf("old.pdf"), plan.items.map { it.file.relPath })
        service.apply(plan)
        assertEquals(listOf("old.pdf"), trashed)
        assertTrue(Files.exists(inbox.resolve("faktura.pdf")))
    }

    @Test
    fun copyLeavesTheScannedFolderAlone() = runTest(dispatcher) {
        val id = setUp()
        settings.classification.value = settings.classification.value.copy(mode = SortMode.COPY)
        val before = tree(inbox)
        val result = assertIs<SortResult.Done>(service.apply(service.plan(id)))
        val target = "Invoice/2026-03/faktura__${sha256Hex("F").take(8)}.pdf"
        assertEquals(before, tree(inbox))
        assertEquals(setOf(target, "Official/2025-01/renamed by hand.pdf"), tree(archive))
        assertTrue(trashed.isEmpty())
        assertEquals(Outcome.Copied(target), result.outcomes.first { it.item.file.relPath == "faktura.pdf" }.outcome)
    }

    @Test
    fun applyChecksTheDiskAgainAndNeverOverwrites() = runTest(dispatcher) {
        write(inbox, "a.pdf", "A")
        write(inbox, "b.pdf", "B")
        val id = scan()
        classify("A", DocumentType("INVOICE"), LocalDate(2026, 3, 4))
        classify("B", DocumentType("INVOICE"), LocalDate(2026, 3, 4))
        val plan = service.plan(id)
        // After the dry run: a.pdf is edited, and a different file takes b.pdf's target name.
        write(inbox, "a.pdf", "A edited")
        val bTarget = (plan.actions().getValue("b.pdf") as SortAction.Place).target
        write(archive, bTarget, "someone else's file")

        val outcomes = assertIs<SortResult.Done>(service.apply(plan)).outcomes.associate { it.item.file.relPath to it.outcome }
        assertEquals(Outcome.Skipped("Changed since the scan"), outcomes["a.pdf"])
        assertEquals(Outcome.Skipped("A different file is already at $bTarget"), outcomes["b.pdf"])
        assertEquals("someone else's file", Files.readString(archive.resolve(bTarget)))
        assertEquals(setOf("a.pdf", "b.pdf"), tree(inbox))
    }

    @Test
    fun aDestinationInsideTheScannedFolderIsNotSortedAgain() = runTest(dispatcher) {
        write(inbox, "new.pdf", "N")
        write(inbox, "sorted/Invoice/2026-03/earlier.pdf", "E")
        val id = scan()
        classify("N", DocumentType("INVOICE"), LocalDate(2026, 3, 4))
        classify("E", DocumentType("INVOICE"), LocalDate(2026, 3, 4))
        settings.classification.value = settings.classification.value.copy(destination = "$inboxPath/sorted")
        val plan = service.plan(id)
        assertEquals(listOf("new.pdf"), plan.items.map { it.file.relPath })
        assertEquals(1, plan.insideDestination)
    }

    @Test
    fun noDestinationIsAProblem() = runTest(dispatcher) {
        write(inbox, "a.pdf", "A")
        val id = scan()
        settings.classification.value = settings.classification.value.copy(destination = " ")
        assertEquals(SortProblem.NO_DESTINATION, service.plan(id).problem)
        settings.classification.value = settings.classification.value.copy(destination = inboxPath)
        assertEquals(SortProblem.SAME_AS_FOLDER, service.plan(id).problem)
    }

    @Test
    fun aMissingDestinationIsEmptyAndCreatedOnApply() = runTest(dispatcher) {
        write(inbox, "a.pdf", "A")
        val id = scan()
        classify("A", DocumentType("INVOICE"), LocalDate(2026, 3, 4))
        settings.classification.value = settings.classification.value.copy(destination = "$archivePath/new/archive")
        val plan = service.plan(id)
        assertEquals(1, plan.toPlace)
        assertFalse(Files.exists(archive.resolve("new")))
        service.apply(plan)
        assertEquals(1, tree(archive.resolve("new/archive")).size)
    }

    private val oldTarget = "Official/2025-01/old__${sha256Hex("O").take(8)}.pdf"

    @Test
    fun useNewLocationMovesTheFileThereAndTrashesEveryArchivedCopy() = runTest(dispatcher) {
        val id = setUp()
        write(archive, "Official/older/second copy.pdf", "O")
        val plan = service.plan(id)
        val old = plan.items.first { it.file.relPath == "old.pdf" }
        assertEquals(SortAction.AlreadyArchived(listOf("Official/2025-01/renamed by hand.pdf", "Official/older/second copy.pdf")), old.action)
        assertEquals(oldTarget, old.target)

        val result = assertIs<SortResult.Done>(service.apply(plan.only(setOf(DocumentType("OFFICIAL"))).copy(useNewLocation = setOf(FileHash(sha256Hex("O"))))))
        assertEquals(
            Outcome.Replaced(oldTarget, listOf("Official/2025-01/renamed by hand.pdf", "Official/older/second copy.pdf"), moved = true),
            result.outcomes.single().outcome,
        )
        assertEquals(setOf(oldTarget), tree(archive))
        assertEquals("O", Files.readString(archive.resolve(oldTarget)))
        assertFalse(Files.exists(inbox.resolve("old.pdf")))

        // Undo puts the moved file back; the archived copies stay in the Trash.
        scanner.state.await { it is JobState.Completed }
        val undone = assertIs<SortResult.Done>(service.undo(plan, result.outcomes)).outcomes
        assertEquals(listOf(Outcome.MovedBack), undone.map { it.outcome })
        assertEquals("O", Files.readString(inbox.resolve("old.pdf")))
        assertTrue(tree(archive).isEmpty())

        // Both are in the filing history for good: where it came from, where it went, how.
        val history = db.filings.forContent(hashOfText("O"))
        assertEquals(listOf(FilingOutcome.REPLACED, FilingOutcome.UNDONE), history.map { it.outcome })
        with(history.first()) {
            assertEquals("old.pdf", sourcePath)
            assertEquals(oldTarget, target)
            assertEquals(SortMode.MOVE, mode)
            assertEquals(listOf("Official/2025-01/renamed by hand.pdf", "Official/older/second copy.pdf"), trashedArchived)
            assertEquals(DocumentType("OFFICIAL"), type)
        }
        assertEquals(oldTarget, history.last().target)
    }

    @Test
    fun keepArchivedIsTheDefault() = runTest(dispatcher) {
        val id = setUp()
        val plan = service.plan(id).only(setOf(DocumentType("OFFICIAL")))
        assertEquals(Outcome.Trashed("Official/2025-01/renamed by hand.pdf"), assertIs<SortResult.Done>(service.apply(plan)).outcomes.single().outcome)
        assertEquals(setOf("Official/2025-01/renamed by hand.pdf"), tree(archive))
    }

    @Test
    fun useNewLocationWithCopyLeavesTheScannedFolderAlone() = runTest(dispatcher) {
        val id = setUp()
        settings.classification.value = settings.classification.value.copy(mode = SortMode.COPY)
        val plan = service.plan(id).only(setOf(DocumentType("OFFICIAL"))).copy(useNewLocation = setOf(FileHash(sha256Hex("O"))))
        val outcome = assertIs<SortResult.Done>(service.apply(plan)).outcomes.single().outcome
        assertEquals(Outcome.Replaced(oldTarget, listOf("Official/2025-01/renamed by hand.pdf"), moved = false), outcome)
        assertTrue(Files.exists(inbox.resolve("old.pdf")))
        assertEquals(setOf(oldTarget), tree(archive))
    }

    @Test
    fun aSecondCopyInTheFolderFollowsTheChoice() = runTest(dispatcher) {
        val id = setUp()
        write(inbox, "copies/old kopia.pdf", "O")
        Files.setLastModifiedTime(inbox.resolve("old.pdf"), FileTime.fromMillis(1_000_000))
        scanner.start(id)
        scanner.state.await { it is JobState.Completed }
        val plan = service.plan(id).only(setOf(DocumentType("OFFICIAL")))
        assertEquals("old.pdf", (plan.actions().getValue("copies/old kopia.pdf") as SortAction.AlreadyArchived).copyOf)
        val outcomes = assertIs<SortResult.Done>(service.apply(plan.copy(useNewLocation = setOf(FileHash(sha256Hex("O")))))).outcomes
            .associate { it.item.file.relPath to it.outcome }
        assertIs<Outcome.Replaced>(outcomes["old.pdf"])
        assertEquals(Outcome.Trashed(oldTarget), outcomes["copies/old kopia.pdf"])
        assertEquals(setOf(oldTarget), tree(archive))
    }

    @Test
    fun useNewLocationIsBlockedWhenItCantBeUsed() = runTest(dispatcher) {
        val id = setUp()
        // A different file has the planned name.
        write(archive, oldTarget, "someone else's file")
        assertEquals(ReplaceBlock.NAME_TAKEN, (service.plan(id).actions().getValue("old.pdf") as SortAction.AlreadyArchived).replaceBlocked)
        // The archived copy already is the planned path.
        write(archive, oldTarget, "O")
        val plan = service.plan(id)
        assertEquals(ReplaceBlock.AT_TARGET, (plan.actions().getValue("old.pdf") as SortAction.AlreadyArchived).replaceBlocked)
        // A blocked choice falls back to keeping the archived copies.
        val outcome = assertIs<SortResult.Done>(service.apply(plan.only(setOf(DocumentType("OFFICIAL"))).copy(useNewLocation = setOf(FileHash(sha256Hex("O")))))).outcomes.single().outcome
        assertIs<Outcome.Trashed>(outcome)
        assertEquals(setOf(oldTarget, "Official/2025-01/renamed by hand.pdf"), tree(archive))
    }

    @Test
    fun anUndatedDocumentAlreadyArchivedHasNoNewLocation() = runTest(dispatcher) {
        val id = setUp()
        write(archive, "Contract/umowa.pdf", "U")
        val action = service.plan(id).actions().getValue("undated.pdf") as SortAction.AlreadyArchived
        assertEquals(ReplaceBlock.NO_FOLDER, action.replaceBlocked)
    }

    /** Archives, shortcuts, empty files and documents without text: nothing is left out of the list. */
    private suspend fun setUpOthers(): Long {
        write(inbox, "kasprowy.zip", "Z")
        write(inbox, "desktop/skrot.lnk", "L")
        write(inbox, "desktop/again.lnk", "L")
        // The older copy is the one filed; set, so a tie (same mtime) can't decide by path instead.
        Files.setLastModifiedTime(inbox.resolve("desktop/again.lnk"), FileTime.fromMillis(1_000_000))
        Files.setLastModifiedTime(inbox.resolve("desktop/skrot.lnk"), FileTime.fromMillis(2_000_000))
        write(inbox, "empty.txt", "")
        write(inbox, "locked.pdf", "P")
        write(archive, "other/taken.ets", "something else")
        write(inbox, "taken.ets", "E")
        write(inbox, "faktura.pdf", "F")
        val id = scan()
        classify("F", DocumentType("INVOICE"), LocalDate(2026, 3, 4))
        return id
    }

    @Test
    fun filesThatArentDocumentsGoToOtherWithTheirFolders() = runTest(dispatcher) {
        val id = setUpOthers()
        val plan = all.plan(id)
        val actions = plan.actions()
        assertEquals(SortAction.Place("other/kasprowy.zip"), actions["kasprowy.zip"])
        // The oldest copy (by path when equal) is placed, the other follows it.
        assertEquals(SortAction.Place("other/desktop/again.lnk"), actions["desktop/again.lnk"])
        assertEquals(SortAction.ExtraCopy("desktop/again.lnk", "other/desktop/again.lnk"), actions["desktop/skrot.lnk"])
        // The plain name is taken by a different file: the hash code is added.
        assertEquals(SortAction.Place("other/taken__${sha256Hex("E").take(8)}.ets"), actions["taken.ets"])
        // A document extraction reads, without text: held, not "other".
        assertEquals(SortAction.Held(HoldReason.NO_TEXT), actions["locked.pdf"])
        assertEquals(SortAction.TrashEmpty, actions["empty.txt"])
        assertTrue(plan.items.single { it.file.relPath == "kasprowy.zip" }.other)
        assertFalse(plan.items.single { it.file.relPath == "locked.pdf" }.other)
        // Unchecking "Other files" keeps only the documents.
        assertEquals(setOf("faktura.pdf"), plan.only(DocumentType.entries.toSet(), others = false).items.map { it.file.relPath }.toSet())
        // Without the predicate only documents are listed, as before.
        assertEquals(setOf("faktura.pdf"), service.plan(id).items.map { it.file.relPath }.toSet())
    }

    @Test
    fun moveFilesOtherFilesAndTrashesEmptyOnes() = runTest(dispatcher) {
        val id = setUpOthers()
        settings.classification.value = settings.classification.value.copy(mode = SortMode.MOVE)
        assertIs<SortResult.Done>(all.apply(all.plan(id)))
        assertEquals("Z", Files.readString(archive.resolve("other/kasprowy.zip")))
        assertEquals("L", Files.readString(archive.resolve("other/desktop/again.lnk")))
        assertTrue(Files.exists(archive.resolve("other/taken__${sha256Hex("E").take(8)}.ets")))
        assertEquals(setOf("locked.pdf"), tree(inbox))
        assertEquals(setOf("desktop/skrot.lnk", "empty.txt"), trashed.toSet())

        // Sorting again: what is in other/ counts as already there.
        write(inbox, "kasprowy copy.zip", "Z")
        // The move's own rescan may still run: start one once it is free, and wait for it.
        withTimeout(10_000) { while (!scanner.start(id)) kotlinx.coroutines.delay(50) }
        scanner.state.await { it is JobState.Completed }
        val again = all.plan(id).actions()
        assertEquals(SortAction.AlreadyArchived(listOf("other/kasprowy.zip")), again["kasprowy copy.zip"])
    }

    @Test
    fun copyLeavesEmptyFilesAlone() = runTest(dispatcher) {
        val id = setUpOthers()
        settings.classification.value = settings.classification.value.copy(mode = SortMode.COPY)
        val plan = all.plan(id)
        assertEquals(SortAction.Held(HoldReason.EMPTY), plan.actions()["empty.txt"])
        all.apply(plan)
        assertTrue(Files.exists(inbox.resolve("empty.txt")))
        assertTrue(Files.exists(archive.resolve("other/kasprowy.zip")))
        assertTrue(Files.exists(inbox.resolve("kasprowy.zip")))
        assertEquals(emptyList(), trashed)
    }
}
