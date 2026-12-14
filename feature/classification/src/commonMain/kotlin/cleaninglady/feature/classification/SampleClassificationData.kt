package cleaninglady.feature.classification

import cleaninglady.core.model.FileKind
import cleaninglady.core.designsystem.component.QuickLook
import cleaninglady.core.designsystem.component.Thumbnail
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FileType
import kotlinx.datetime.LocalDate
import cleaninglady.core.model.value.FileHash

/** Sample data after the design's screen 4 (`~/Documents/Inbox`), for previews. */
internal object SampleClassificationData {
    private fun d(iso: String) = LocalDate.parse(iso)

    private fun classified(
        type: DocumentType,
        confidence: Double,
        date: String?,
        modelType: DocumentType = type,
        modelDate: String? = date,
        reviewed: Boolean = false,
    ) = DocumentStatus.Classified(
        type = type,
        modelType = modelType,
        confidence = confidence,
        date = date?.let(::d),
        modelDate = modelDate?.let(::d),
        typeCorrected = type != modelType,
        dateCorrected = date != modelDate,
        needsReview = !reviewed && confidence < LOW_CONFIDENCE,
        reviewed = reviewed || type != modelType || date != modelDate,
        overflow = false,
    )

    private var nextId = 1L

    private fun row(name: String, type: FileType, kb: Long, status: DocumentStatus) = DocumentRow(
        // A made-up hash: a file name isn't one, and FileHash refuses it.
        fileHash = FileHash(name.hashCode().toUInt().toString(16).padStart(64, '0')),
        fileId = nextId++,
        name = name,
        relPath = name,
        fileType = type,
        extension = name.substringAfterLast('.').lowercase(),
        extensionMismatch = false,
        size = kb * 1000,
        kind = if (type == FileType.JPEG || type == FileType.PNG) FileKind.IMAGE else FileKind.DOCUMENT,
        status = status,
    )

    private val classifiedRows = listOf(
        row("invoice_2026_03.pdf", FileType.PDF, 248, classified(DocumentType("INVOICE"), 0.97, "2026-03-04")),
        row("statement_08.pdf", FileType.PDF, 190, classified(DocumentType.UNCLASSIFIED, 0.88, "2026-08-31")),
        row("umowa_najmu.pdf", FileType.PDF, 86, classified(DocumentType("CONTRACT"), 0.58, "2026-09-12")),
        row("parking_ticket.jpg", FileType.JPEG, 412, classified(DocumentType.UNCLASSIFIED, 0.95, "2026-09-20", reviewed = true)),
        row("pismo_urzad.pdf", FileType.PDF, 132, classified(DocumentType("OFFICIAL"), 0.61, "2026-09-18", modelType = DocumentType("INSURANCE"))),
        row("wyniki_krwi.pdf", FileType.PDF, 96, classified(DocumentType("MEDICAL"), 0.94, "2026-09-14", modelDate = "2026-09-15")),
        row("dentysta_notatka.jpg", FileType.JPEG, 310, classified(DocumentType("MEDICAL"), 0.52, "2026-09-30")),
        row("faktura_przychodnia.pdf", FileType.PDF, 74, classified(DocumentType("INVOICE"), 0.91, "2026-09-02")),
        row("polisa_2026.pdf", FileType.PDF, 210, classified(DocumentType("INSURANCE"), 0.93, "2026-09-23")),
        row("instrukcja_pralki.pdf", FileType.PDF, 520, classified(DocumentType.UNCLASSIFIED, 0.96, "2026-01-15")),
        row("rachunek_prad.pdf", FileType.PDF, 140, classified(DocumentType("INVOICE"), 0.89, "2026-06-01")),
        row("wyciag_2026_08.pdf", FileType.PDF, 96, classified(DocumentType("BANK_STATEMENT"), 0.92, "2026-08-31")),
    )

    private fun state(rows: List<DocumentRow>, run: RunProgress? = null, problem: Problem? = null): ClassificationState {
        val done = rows.mapNotNull { it.status as? DocumentStatus.Classified }
        val selected = rows[2]
        val status = selected.status as? DocumentStatus.Classified
        return ClassificationState(
            folderPath = "~/Documents/Inbox",
            documentCount = rows.size,
            classifiedCount = done.size,
            reviewCount = done.count { it.needsReview },
            correctedCount = done.count { it.corrected },
            toConfirmCount = done.count { !it.reviewed },
            typeCounts = DocumentType.entries.associateWith { t -> done.count { it.type == t } },
            rows = rows,
            overall = OverallProgress(
                done = done.size,
                pending = rows.count { it.status is DocumentStatus.Queued || it.status == DocumentStatus.Classifying },
                total = rows.size,
            ),
            detail = DocumentDetail(
                row = selected,
                thumbnail = Thumbnail.Text(LEASE_TEXT),
                reason = status?.let { "A rental agreement between two people, signed in Warsaw." },
                foundDates = if (status == null) emptyList() else listOf(
                    FoundDateOption(d("2026-09-12"), "zawarta w dniu 12 września 2026 r.", modelPick = true, chosen = true),
                    FoundDateOption(d("2026-10-01"), "od dnia 1 października 2026 r.", modelPick = false, chosen = false),
                    FoundDateOption(d("2027-09-30"), "do dnia 30 września 2027 r.", modelPick = false, chosen = false),
                ),
                dateText = status?.date?.toString().orEmpty(),
            ),
            run = run,
            problem = problem,
        )
    }

    private const val LEASE_TEXT = "UMOWA NAJMU LOKALU MIESZKALNEGO\n\nzawarta w dniu 12 września 2026 r. w Warszawie\npomiędzy Janem Kowalskim (Wynajmujący)\na Anną Nowak (Najemca).\n\n§ 1\nWynajmujący oddaje Najemcy do używania lokal\nprzy ul. Wołoskiej 82/37, 02-507 Warszawa.\n\n§ 2\nUmowa obowiązuje od dnia 1 października 2026 r.\ndo dnia 30 września 2027 r.\n\n§ 3\nCzynsz wynosi 3 200,00 zł miesięcznie."

    val notRun: ClassificationState = state(classifiedRows.map { it.copy(status = DocumentStatus.NotClassified) })

    val classified: ClassificationState = state(classifiedRows)

    val running: ClassificationState = state(
        classifiedRows.mapIndexed { i, r ->
            when {
                i < 3 -> r
                i == 3 -> r.copy(status = DocumentStatus.Classifying)
                else -> r.copy(status = DocumentStatus.Queued(i - 3))
            }
        },
        run = RunProgress(
            position = 4,
            total = 9,
            fraction = 3 / 9f,
            currentFile = "Inbox/parking_ticket.jpg",
            nextFile = classifiedRows.getOrNull(4)?.name,
            current = classifiedRows[3].fileHash,
        ),
    )

    val ollamaDown: ClassificationState = state(
        classifiedRows.map { it.copy(status = DocumentStatus.NotClassified) },
        problem = Problem("Ollama isn’t running at http://localhost:11434", runFailed = true),
    )

    /** Space on the lease: its text with the three found dates, the chosen one green. */
    val quickLook: ClassificationState = classified.let { s ->
        s.copy(
            quickLook = QuickLook(
                name = s.detail!!.row.name,
                position = 3,
                count = s.rows.size,
                content = quickLookPage(LEASE_TEXT, s.detail.foundDates),
            ),
        )
    }
}
