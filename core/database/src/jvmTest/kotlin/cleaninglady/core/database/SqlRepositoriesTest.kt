package cleaninglady.core.database

import cleaninglady.core.model.DocumentClassification
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractedText
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FileWrite
import cleaninglady.core.model.FilingOutcome
import cleaninglady.core.model.FilingRecord
import cleaninglady.core.model.FoundDate
import cleaninglady.core.model.PageRotation
import cleaninglady.core.model.ScanCounts
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.model.ScanStatus
import cleaninglady.core.model.SortMode
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The SQLite repositories against an in-memory database, one group of tests per repository. */
class SqlRepositoriesTest {
    private val db = DatabaseFactory.inMemory()
    private val folderId = db.folders.add("/inbox", ScanOptions(), now = 1).id

    @AfterTest
    fun tearDown() = db.close()

    private fun hash(c: Char) = FileHash(c.toString().repeat(64))

    private fun upsert(rel: String, hash: FileHash?, size: Long = 10, modifiedAt: Long = 7, type: FileType? = FileType.PDF, mismatch: Boolean = false, error: String? = null) =
        FileWrite.Upsert(rel, size, modifiedAt, hash, type, extensionMismatch = mismatch, error = error)

    private fun scan(vararg writes: FileWrite): Long = db.scans.start(folderId, now = 2).also { db.files.saveBatch(folderId, it, writes.toList()) }

    private fun classification(hash: FileHash, type: DocumentType = DocumentType("INVOICE"), date: LocalDate? = LocalDate(2026, 3, 4)) = DocumentClassification(
        fileHash = hash, type = type, confidence = 0.9, reason = "because", date = date,
        dates = listOfNotNull(date).map { FoundDate(it, "Data: $it\twith a tab") },
        model = "m", sourceMethod = ExtractionMethod.PDF_TEXT_LAYER, trimmed = false, overflow = true, classifiedAt = 3,
    )

    // Folders

    @Test
    fun aFolderIsAddedOnceByPathAndKeepsItsOptions() {
        val again = db.folders.add("/inbox", ScanOptions(includeSubfolders = false), now = 9)
        assertEquals(folderId, again.id)
        assertEquals(ScanOptions(), again.options)

        db.folders.updateOptions(folderId, ScanOptions(includeSubfolders = false, includeHidden = true, checkRotation = false))
        assertEquals(ScanOptions(includeSubfolders = false, includeHidden = true, checkRotation = false), db.folders.folder(folderId)!!.options)
        assertEquals(listOf("/inbox"), db.folders.folders().map { it.path })
    }

    @Test
    fun removingAFolderRemovesItsScansAndFiles() {
        scan(upsert("a.pdf", hash('a')))
        db.folders.remove(folderId)
        assertNull(db.folders.folder(folderId))
        assertNull(db.scans.latest(folderId))
        assertTrue(db.files.files(folderId).isEmpty())
    }

    // Scans

    @Test
    fun aScanRunsFinishesAndARunLeftOverIsMarkedInterrupted() {
        val first = db.scans.start(folderId, now = 10)
        db.scans.updateCounts(first, ScanCounts(filesFound = 3, bytesFound = 30))
        db.scans.finish(first, ScanStatus.COMPLETED, now = 20)
        val done = db.scans.scan(first)!!
        assertEquals(ScanStatus.COMPLETED, done.status)
        assertEquals(20L, done.finishedAt)
        assertEquals(3, done.counts.filesFound)

        val second = db.scans.start(folderId, now = 30)
        assertEquals(second, db.scans.latest(folderId)!!.id)
        assertEquals(1, db.scans.markRunningAsInterrupted(now = 40))
        assertEquals(ScanStatus.INTERRUPTED, db.scans.scan(second)!!.status)
        assertEquals(ScanStatus.COMPLETED, db.scans.scan(first)!!.status)
    }

    // Files

    @Test
    fun aChangedFileKeepsItsRowAndAFileNotSeenIsRemoved() {
        scan(upsert("a.pdf", hash('a')), upsert("b.pdf", hash('b')))
        val a = db.files.find(folderId, "a.pdf")!!
        val b = db.files.find(folderId, "b.pdf")!!

        val next = scan(FileWrite.Unchanged(b.id), upsert("a.pdf", hash('c'), size = 20))
        assertEquals(0, db.files.removeMissing(folderId, next))
        val changed = db.files.find(folderId, "a.pdf")!!
        assertEquals(a.id, changed.id)
        assertEquals(hash('c'), changed.fileHash)
        assertEquals(20, changed.size)

        val last = scan(FileWrite.Unchanged(b.id))
        assertEquals(1, db.files.removeMissing(folderId, last))
        assertEquals(listOf("b.pdf"), db.files.files(folderId).map { it.relPath })
    }

    @Test
    fun theSummaryCountsDuplicatesMismatchesAndUnreadableFiles() = runBlocking {
        scan(
            upsert("a.pdf", hash('a'), size = 100, modifiedAt = 2),
            upsert("copy/a.pdf", hash('a'), size = 100, modifiedAt = 1),
            upsert("again/a.pdf", hash('a'), size = 100, modifiedAt = 3),
            upsert("photo.pdf", hash('b'), type = FileType.JPEG, mismatch = true),
            upsert("locked.pdf", null, error = "Permission denied"),
            upsert("empty1.txt", hash('e'), size = 0),
            upsert("empty2.txt", hash('e'), size = 0),
        )

        val summary = db.files.observeSummary(folderId).first()
        assertEquals(7, summary.files)
        assertEquals(1, summary.mismatches)
        assertEquals(1, summary.unreadable)
        // Empty files aren't duplicates of each other.
        assertEquals(1, summary.duplicateGroups)
        assertEquals(3, summary.duplicateFiles)
        assertEquals(200, summary.reclaimableBytes)
        val group = db.files.duplicateGroups(folderId).single()
        assertEquals("copy/a.pdf", group.oldest.relPath)
        assertEquals(listOf("photo.pdf"), db.files.mismatches(folderId).map { it.relPath })
        assertEquals(listOf("locked.pdf"), db.files.unreadable(folderId).map { it.relPath })
    }

    @Test
    fun duplicateGroupsComeWithTheMostSpaceToWinFirst() {
        scan(
            upsert("small.pdf", hash('a'), size = 10),
            upsert("small copy.pdf", hash('a'), size = 10),
            upsert("small copy 2.pdf", hash('a'), size = 10),
            upsert("big.pdf", hash('b'), size = 100),
            upsert("big copy.pdf", hash('b'), size = 100),
            upsert("alone.pdf", hash('c'), size = 1000),
        )
        val groups = db.files.duplicateGroups(folderId)
        assertEquals(listOf(hash('b'), hash('a')), groups.map { it.fileHash })
        assertEquals(listOf(100L, 10L), groups.map { it.size })
        assertEquals(listOf("small copy 2.pdf", "small copy.pdf", "small.pdf"), groups[1].files.map { it.relPath })
    }

    // Extracted text

    @Test
    fun theStoredLengthCountsCharactersAsSqliteDoes() = runBlocking {
        scan(upsert("a.pdf", hash('a')))
        // 8 characters; the emoji is 2 UTF-16 units.
        db.extractions.save(ExtractedText(hash('a'), ExtractionMethod.PDF_TEXT_LAYER, "zażółć 😀", 1, false, null, 5))
        assertEquals(listOf(8L), db.extractions.observeStatuses(folderId).first().map { it.chars })
    }

    @Test
    fun extractedTextIsStoredPerContentAndMethodAndReplaced() {
        scan(upsert("a.pdf", hash('a')), upsert("copy.pdf", hash('a')), upsert("b.pdf", hash('b')))
        val pdf = setOf(FileType.PDF)
        assertEquals(listOf("a.pdf", "b.pdf"), db.extractions.pending(folderId, pdf, ExtractionMethod.PDF_TEXT_LAYER).map { it.relPath })

        db.extractions.save(ExtractedText(hash('a'), ExtractionMethod.PDF_TEXT_LAYER, "first", 1, false, null, extractedAt = 5))
        db.extractions.save(ExtractedText(hash('a'), ExtractionMethod.PDF_TEXT_LAYER, "second", 2, true, null, extractedAt = 6))

        val text = db.extractions.find(hash('a'), ExtractionMethod.PDF_TEXT_LAYER)!!
        assertEquals("second", text.text)
        assertEquals(2, text.pageCount)
        assertTrue(text.truncated)
        assertNull(db.extractions.find(hash('a'), ExtractionMethod.PDF_OCR))
        assertEquals(listOf("b.pdf"), db.extractions.pending(folderId, pdf, ExtractionMethod.PDF_TEXT_LAYER).map { it.relPath })
    }

    // Classifications

    @Test
    fun aClassificationRoundTripsAndARerunKeepsTheUsersPartsUnlessStartingOver() {
        val a = hash('a')
        db.classifications.saveResult(classification(a))
        // A tab in a date's line becomes a space: the column holds "date<TAB>line" per line.
        val stored = classification(a).let { c -> c.copy(dates = c.dates.map { it.copy(context = it.context.replace('\t', ' ')) }) }
        assertEquals(stored, db.classifications.find(a))

        db.classifications.setUserType(a, DocumentType("MEDICAL"))
        db.classifications.setUserDate(a, LocalDate(2025, 1, 1))
        db.classifications.confirm(a)
        db.classifications.saveResult(classification(a, DocumentType("OFFICIAL")))
        val kept = db.classifications.find(a)!!
        assertEquals(DocumentType("OFFICIAL"), kept.type)
        assertEquals(DocumentType("MEDICAL"), kept.userType)
        assertEquals(LocalDate(2025, 1, 1), kept.userDate)
        assertTrue(kept.reviewed)

        db.classifications.saveResult(classification(a, DocumentType("OFFICIAL")), startOver = true)
        val over = db.classifications.find(a)!!
        assertNull(over.userType)
        assertNull(over.userDate)
        assertFalse(over.reviewed)
    }

    @Test
    fun onlyContentsWithReadableTextAreClassificationTargets() = runBlocking {
        scan(upsert("a.pdf", hash('a')), upsert("blank.pdf", hash('b')), upsert("none.pdf", hash('c')), upsert("book.epub", hash('d'), type = FileType.EPUB))
        db.extractions.save(ExtractedText(hash('a'), ExtractionMethod.PDF_TEXT_LAYER, "Faktura", 1, false, null, 5))
        db.extractions.save(ExtractedText(hash('b'), ExtractionMethod.PDF_TEXT_LAYER, " \n\t ", 1, false, null, 5))

        assertEquals(listOf("a.pdf", "book.epub"), db.classifications.targets(folderId).map { it.relPath })
        db.classifications.saveResult(classification(hash('a')))
        assertEquals(listOf("book.epub"), db.classifications.pending(folderId).map { it.relPath })
        assertEquals(listOf(hash('a')), db.classifications.observe(folderId).first().map { it.fileHash })
    }

    // Rotation checks

    @Test
    fun aCheckedContentIsNoLongerUncheckedAndADismissedPageIsNotListed() = runBlocking {
        scan(upsert("scan.pdf", hash('a')), upsert("photo.jpg", hash('b'), type = FileType.JPEG), upsert("notes.txt", hash('c'), type = FileType.TEXT))
        assertEquals(listOf("photo.jpg", "scan.pdf"), db.rotations.unchecked(folderId).map { it.relPath })

        val sideways = PageRotation(hash('a'), page = 2, pageCount = 3, suggested = 90, guess = 90, confidence = 9.0)
        val unsure = PageRotation(hash('a'), page = 3, pageCount = 3, suggested = null, guess = 180, confidence = 1.5)
        db.rotations.saveCheck(hash('a'), listOf(sideways, unsure), now = 5)
        db.rotations.saveCheck(hash('b'), emptyList(), now = 5)

        assertTrue(db.rotations.unchecked(folderId).isEmpty())
        assertEquals(listOf(sideways, unsure), db.rotations.observe(folderId).first())
        db.rotations.dismiss(listOf(unsure.key))
        assertEquals(listOf(sideways), db.rotations.observe(folderId).first())
    }

    // "Use new location" choices

    @Test
    fun useNewChoicesAreKeptPerFolderUntilForgotten() = runBlocking {
        val other = db.folders.add("/other", ScanOptions(), now = 1).id
        db.sortChoices.setUseNew(folderId, hash('a'), useNew = true)
        db.sortChoices.setUseNew(folderId, hash('b'), useNew = true)
        db.sortChoices.setUseNew(folderId, hash('b'), useNew = false)
        db.sortChoices.setUseNew(other, hash('c'), useNew = true)

        assertEquals(setOf(hash('a')), db.sortChoices.observeUseNew(folderId).first())
        db.sortChoices.forget(folderId, listOf(hash('a')))
        assertEquals(emptySet(), db.sortChoices.observeUseNew(folderId).first())
        assertEquals(setOf(hash('c')), db.sortChoices.observeUseNew(other).first())
    }

    // Filing history

    @Test
    fun theFilingHistoryKeepsEveryRecordOfAContentInOrder() {
        val copied = FilingRecord(
            runAt = 100, filedAt = 101, fileHash = hash('a'), size = 10, sourceFolder = "/inbox", sourcePath = "a.pdf",
            destination = "/archive", mode = SortMode.COPY, outcome = FilingOutcome.REPLACED, target = "Invoice/a.pdf",
            trashedArchived = listOf("Invoice/old a.pdf", "Invoice/older a.pdf"), type = DocumentType("INVOICE"), date = "2026-03-04",
        )
        val skipped = copied.copy(runAt = 200, filedAt = 201, outcome = FilingOutcome.SKIPPED, target = null, trashedArchived = emptyList(), type = null, date = null, detail = "Changed since the scan")
        db.filings.record(skipped)
        db.filings.record(copied)
        db.filings.record(copied.copy(fileHash = hash('b')))

        assertEquals(listOf(copied, skipped), db.filings.forContent(hash('a')))
        assertNotNull(db.filings.forContent(hash('b')).singleOrNull())
    }

    // Values this version of the app doesn't know (a newer one wrote them): one rule, see StoredNames.kt

    private fun sql(statement: String) = db.driver.execute(null, statement, 0)

    @Test
    fun aScanWithAnUnknownStatusIsLeftOutInsteadOfThrowing() = runBlocking {
        val id = db.scans.start(folderId, now = 10)
        sql("UPDATE scan SET status = 'PAUSED' WHERE id = $id")

        assertNull(db.scans.scan(id))
        assertNull(db.scans.latest(folderId))
        assertNull(db.scans.observeLatest(folderId).first())
    }

    @Test
    fun aFilingWithAnUnknownOutcomeIsLeftOutAndATypeNotInTheTypesFileReadsAsFiled() {
        val record = FilingRecord(
            runAt = 100, filedAt = 101, fileHash = hash('a'), size = 10, sourceFolder = "/inbox", sourcePath = "a.pdf",
            destination = "/archive", mode = SortMode.MOVE, outcome = FilingOutcome.MOVED, target = "Invoice/a.pdf",
            trashedArchived = emptyList(), type = DocumentType("INVOICE"), date = "2026-03-04",
        )
        db.filings.record(record)
        db.filings.record(record.copy(runAt = 200, filedAt = 201))
        sql("UPDATE filing SET outcome = 'SHREDDED' WHERE run_at = 100")
        sql("UPDATE filing SET doc_type = 'RECIPE' WHERE run_at = 200")

        // Not read as a failed copy, as it used to be. The type stays as filed, also one no longer in the types file.
        assertEquals(listOf(record.copy(runAt = 200, filedAt = 201, type = DocumentType("RECIPE"))), db.filings.forContent(hash('a')))
    }

    @Test
    fun anUnknownOriginIsLeftOutAndATypeNotInTheTypesFileReadsAsUnclassified() = runBlocking {
        scan(upsert("a.pdf", hash('a')), upsert("b.pdf", hash('b')), upsert("c.pdf", hash('c')))
        listOf('a', 'b', 'c').forEach { db.classifications.saveResult(classification(hash(it))) }
        db.classifications.setUserType(hash('c'), DocumentType("MEDICAL"))
        sql("UPDATE classification SET type = 'RECIPE' WHERE sha256 = '${hash('a').value}'")
        sql("UPDATE classification SET origin = 'TELEPATHY' WHERE sha256 = '${hash('b').value}'")
        sql("UPDATE classification SET user_type = 'RECIPE' WHERE sha256 = '${hash('c').value}'")

        // Still listed, counted and sorted; the stored name stays, so the type comes back with the type.
        assertEquals(DocumentType.UNCLASSIFIED, db.classifications.find(hash('a'))!!.type)
        assertNull(db.classifications.find(hash('b')))
        val c = db.classifications.find(hash('c'))!!
        assertEquals(DocumentType.UNCLASSIFIED, c.userType)
        assertEquals(DocumentType("INVOICE"), c.type)
        assertEquals(listOf(hash('a'), hash('c')), db.classifications.observe(folderId).first().map { it.fileHash })
    }

    @Test
    fun anUnknownDetectedTypeReadsAsUnknown() {
        scan(upsert("a.pdf", hash('a')))
        sql("UPDATE file SET detected_type = 'HOLOGRAM'")

        assertEquals(FileType.UNKNOWN, db.files.files(folderId).single().detectedType)
    }
}
