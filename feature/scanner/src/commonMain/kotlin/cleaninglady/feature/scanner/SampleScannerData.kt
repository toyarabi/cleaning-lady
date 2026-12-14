package cleaninglady.feature.scanner

import cleaninglady.core.model.FileType
import cleaninglady.core.model.value.FileHash

/** Sample data from the design spec (`~/Documents/Inbox`, rescan with new files), for previews. */
internal object SampleScannerData {
    private fun hash(start: String, end: String) = FileHash(start + "0".repeat(54) + end)

    private var nextId = 1L

    private fun file(
        name: String,
        type: FileType,
        kb: Long,
        hash: FileHash,
        isNew: Boolean = false,
        mismatch: Boolean = false,
        duplicate: Boolean = false,
    ) = FileRow(nextId++, name, name, type, name.substringAfterLast('.').lowercase(), hash, kb * 1000, isNew, mismatch, duplicate)

    private val invoice = hash("8b41e3", "07d2")
    private val scan = hash("3f9a0c", "c21e")
    private val umowa = hash("e7c052", "5a18")

    val files = listOf(
        file("invoice_2026_03.pdf", FileType.PDF, 248, invoice, duplicate = true),
        file("scan_0012.jpg", FileType.JPEG, 3100, scan, duplicate = true),
        file("IMG_4471.HEIC", FileType.HEIC, 2400, hash("b2a610", "b120"))
            .copy(known = KnownTag.InArchive("~/Documents/Sorted/photos/2026-08/IMG_4471.HEIC")),
        file("notes.txt", FileType.TEXT, 4, hash("41339e", "999c"))
            .copy(known = KnownTag.Filed("2026-11-23", "~/Documents/Sorted/notes.txt")),
        file("umowa_najmu.docx", FileType.ZIP, 86, umowa, duplicate = true),
        file("receipt.png", FileType.PDF, 412, hash("cb6d7e", "7156"), mismatch = true),
        file("statement_08.pdf", FileType.PDF, 190, hash("5d20af", "e613"))
            .copy(known = KnownTag.InArchive("~/Documents/Sorted/Bank statement/2026-08/statement_08.pdf")),
        file("contract_scan.pdf", FileType.PDF, 500, hash("1d7b92", "a6e0"), isNew = true),
        file("invoice_2026_03 copy.pdf", FileType.PDF, 248, invoice, duplicate = true),
        file("backup_2025.zip", FileType.ZIP, 7800, hash("90ce14", "3b7a")),
        file("Faktura_marzec.pdf", FileType.PDF, 248, invoice, duplicate = true),
        file("meeting_0915.m4a", FileType.MP4, 1900, hash("a07f5b", "d42c")),
        file("scan_0012 copy.jpg", FileType.JPEG, 3100, scan, duplicate = true),
        file("IMG_4502.HEIC", FileType.HEIC, 2200, hash("6fa31c", "8e27"), isNew = true),
        file("umowa_najmu (1).docx", FileType.ZIP, 86, umowa, duplicate = true),
        file("data.bin", FileType.UNKNOWN, 1, hash("c4e8d1", "0f39")),
    )

    private fun copy(id: Long, name: String, folder: String, modified: String, oldest: Boolean = false) =
        DuplicateCopy(id, name, folder, modified, isOldest = oldest, keep = oldest)

    private val duplicates = Duplicates(
        listOf(
            DuplicateGroupRow(
                1, hash("8b41e3", "07d2"), FileType.PDF, "pdf", 248_000,
                listOf(
                    copy(1, "invoice_2026_03.pdf", "Inbox/", "2026-03-04", oldest = true),
                    copy(9, "invoice_2026_03 copy.pdf", "Inbox/bank/", "2026-04-11"),
                    copy(11, "Faktura_marzec.pdf", "Inbox/2026/", "2026-09-02"),
                ),
            ),
            DuplicateGroupRow(
                2, hash("3f9a0c", "c21e"), FileType.JPEG, "jpg", 3_100_000,
                listOf(
                    copy(2, "scan_0012.jpg", "Inbox/2026/", "2026-09-19", oldest = true),
                    copy(13, "scan_0012 copy.jpg", "Inbox/", "2026-09-22"),
                ),
            ),
            DuplicateGroupRow(
                3, hash("e7c052", "5a18"), FileType.ZIP, "docx", 86_000,
                listOf(
                    copy(5, "umowa_najmu.docx", "Inbox/", "2026-09-12", oldest = true),
                    copy(15, "umowa_najmu (1).docx", "Inbox/2026/", "2026-09-16"),
                ),
            ),
        ),
    )

    val scanning = ScannerState(
        folderPath = "~/Documents/Inbox",
        scan = ScannerScan.Running(
            currentFile = "bank/statement_08.pdf",
            counters = Counters(firstScan = false, files = 7, newFiles = 0, bytes = 6_440_000),
            files = files.take(6),
        ),
    )

    val complete = ScannerState(
        folderPath = "~/Documents/Inbox",
        scan = ScannerScan.Finished(
            outcome = ScanOutcome.COMPLETED,
            finishedLabel = "at 14:12",
            counters = Counters(firstScan = false, files = 16, newFiles = 2, bytes = files.sumOf { it.size }),
            files = files,
            duplicates = duplicates,
            alreadyHave = AlreadyHave(inArchive = 2, filed = 1, archive = ArchiveStatus.DONE),
            unreadable = Unreadable(
                2,
                "Permission denied in Inbox/private/",
                listOf("Inbox/private/tax_return_2025.pdf", "Inbox/private/id_scan.jpg"),
            ),
        ),
    )

    /** The design's `ROT` rows: a contract scan with two turned pages, a tax letter, a receipt and a page it wasn't sure about. */
    val rotation: RotationState = run {
        fun page(sha: FileHash, page: Int, count: Int?, suggested: Int?, confidence: Double, turn: Int = suggested ?: 0) =
            RotationPage(sha, page, count, suggested, confidence, turn, changed = false, looksRight = false, checked = false)
        fun copy(id: Long, rel: String) = RotationCopy(id, rel.substringAfterLast('/'), rel, "Inbox/" + rel.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }, rel.substringAfterLast('.'))
        val contract = hash("1d7b92", "a6e0")
        val letter = hash("5c0de1", "77aa")
        val receipt = hash("6fa31c", "8e27")
        val statement = hash("a90b33", "1f02")
        val sure = RotationSection(
            sure = true,
            files = listOf(
                RotationFile(contract, FileType.PDF, listOf(copy(15, "2026/contract_scan.pdf")), 5, listOf(page(contract, 2, 5, 180, 14.0), page(contract, 4, 5, 270, 6.2).copy(checked = true))),
                RotationFile(letter, FileType.JPEG, listOf(copy(6, "vat_eu.jpeg")), null, listOf(page(letter, 0, null, 90, 9.1, turn = 180).copy(changed = true))),
                RotationFile(receipt, FileType.JPEG, listOf(copy(16, "2026/paragon.jpg"), copy(17, "2026/paragon copy.jpg")), null, listOf(page(receipt, 0, null, 90, 7.4).copy(looksRight = true, turn = 0))),
            ),
        )
        val unsure = RotationSection(
            sure = false,
            files = listOf(RotationFile(statement, FileType.PDF, listOf(copy(2, "bank/statement.pdf")), 3, listOf(page(statement, 3, 3, null, 2.1)))),
        )
        RotationState(sections = listOf(sure, unsure))
    }
}
