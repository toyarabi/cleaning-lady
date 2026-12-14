package cleaninglady.feature.extraction

import cleaninglady.core.model.value.FileHash
import cleaninglady.core.designsystem.component.Thumbnail
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.FileType

/** Sample data from the design spec (`~/Documents/Inbox`), for previews. */
internal object SampleExtractionData {
    private fun hash(start: String, end: String) = FileHash(start + "0".repeat(54) + end)

    private var nextId = 1L

    private fun row(name: String, type: FileType, kb: Long, hash: FileHash, status: ContentStatus, mismatch: Boolean = false): ContentRow {
        val extension = name.substringAfterLast('.').lowercase()
        return ContentRow(
            id = nextId++,
            name = name,
            relPath = name,
            type = type,
            extension = extension,
            extensionMismatch = mismatch,
            fileHash = hash,
            size = kb * 1000,
            modifiedAt = 0,
            modifiedLabel = "09-20 11:42",
            kind = kind(type, extension, mismatch),
            status = status,
            method = when (type) {
                FileType.PDF -> ExtractionMethod.PDF_TEXT_LAYER
                FileType.JPEG, FileType.PNG -> ExtractionMethod.GLM_OCR
                else -> null
            },
        )
    }

    private val rows = listOf(
        row("invoice_2026_03.pdf", FileType.PDF, 248, hash("8b41e3", "07d2"), ContentStatus.Extracted(412, 1)),
        row("statement_08.pdf", FileType.PDF, 190, hash("5d20af", "e613"), ContentStatus.NotExtracted),
        row("receipt.png", FileType.PDF, 412, hash("cb6d7e", "7156"), ContentStatus.Extracted(0, 1), mismatch = true),
        row("contract_scan.pdf", FileType.PDF, 500, hash("1d7b92", "a6e0"), ContentStatus.Unreadable("Password-protected")),
        row("umowa_najmu.docx", FileType.ZIP, 86, hash("e7c052", "5a18"), ContentStatus.NotSupported),
        row("scan_0012.jpg", FileType.JPEG, 3100, hash("3f9a0c", "c21e"), ContentStatus.Extracted(1840, null)),
        row("notes.txt", FileType.TEXT, 4, hash("41339e", "999c"), ContentStatus.NotSupported),
        row("backup_2025.zip", FileType.ZIP, 7800, hash("90ce14", "3b7a"), ContentStatus.NotSupported),
    )

    private val categories = listOf(CategoryCount(FileFilter.All, "All files", rows.size)) +
        FileCategory.entries.map { c -> CategoryCount(FileFilter.Category(c), c.label, rows.count { category(it.type, it.extension, it.extensionMismatch) == c }) }

    private const val INVOICE_TEXT = """NORTHWIND OFFICE SUPPLY Sp. z o.o.
ul. Prosta 51, 00-838 Warszawa

FAKTURA VAT nr FV/2026/03/118
Data wystawienia: 04.03.2026

Razem netto:   1 008,13 PLN
VAT 23%:         231,87 PLN
Do zapłaty:    1 240,00 PLN"""

    val idle = ExtractionState(
        folderPath = "~/Documents/Inbox",
        fileCount = rows.size,
        categories = categories,
        mismatchCount = 1,
        rows = rows,
        detail = ContentDetail(
            row = rows[0],
            path = "~/Documents/Inbox/invoice_2026_03.pdf",
            mimeType = "application/pdf",
            detectedBy = detectedBy(FileType.PDF),
            modifiedLabel = "2026-03-04 09:12",
            preview = Thumbnail.Text(INVOICE_TEXT),
            text = DetailText.Loaded(INVOICE_TEXT, INVOICE_TEXT, ExtractionMethod.PDF_TEXT_LAYER, truncated = false, cutForDisplay = false),
        ),
        panel = ExtractionPanel(totalFiles = rows.size, supportedFiles = 5, extractedFiles = 4, supportedTypes = "PDF, PNG, JPEG, GIF, BMP, TIFF"),
    )

    /** statement_08.pdf being read, contract_scan.pdf queued after it (read again). */
    val running = idle.copy(
        rows = rows.mapIndexed { i, r ->
            when (i) {
                1 -> r.copy(status = ContentStatus.Extracting)
                3 -> r.copy(status = ContentStatus.Queued(1))
                else -> r
            }
        },
        detail = idle.detail!!.copy(row = rows[1].copy(status = ContentStatus.Extracting), preview = Thumbnail.None, text = null),
        panel = idle.panel.copy(
            pendingFiles = 1,
            run = RunProgress(position = 1, total = 2, fraction = 0f, currentFile = "Inbox/statement_08.pdf", nextFile = "contract_scan.pdf", currentId = rows[1].id),
        ),
    )

    /** Two files checked: the card's button and the selection bar follow. */
    val checked = idle.copy(
        checkedIds = setOf(rows[0].id, rows[1].id),
        panel = idle.panel.copy(checkedFiles = 2, checkedSupported = 2, checkedRemaining = 1),
        selectMenu = selectMenu(rows),
    )

    /** A run that skipped the images because Ollama wasn't running. */
    val ollamaDown = idle.copy(panel = idle.panel.copy(problem = "Ollama isn’t running at http://localhost:11434"))
}
