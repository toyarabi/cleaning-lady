package cleaninglady.feature.cleaning

import cleaninglady.core.model.value.FileHash
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.SortMode
import cleaninglady.core.testing.renderInAllThemes
import cleaninglady.core.designsystem.component.AppTab
import cleaninglady.core.testing.readmeScreenshot
import kotlin.test.Test

/** Renders the screen headless in both themes to build/cleaning-*.png, to compare with the design by eye. */
class CleaningRenderTest {
    private fun render(name: String, state: CleaningState) =
        renderInAllThemes("cleaning", name) { Box(Modifier.background(ClColors.Background)) { CleaningScreen(state, {}) } }

    private fun row(
        name: String,
        src: String,
        type: DocumentType?,
        target: String?,
        status: RowStatus,
        style: PathStyle = PathStyle.NORMAL,
        resolve: Resolve? = null,
        review: Boolean = false,
    ) = CleaningRow(
        key = name, name = name, source = src, type = type, destination = target, destinationStyle = style,
        noPath = "Stays in Inbox", status = status, resolve = resolve, reviewHash = if (review) FileHash("0".repeat(64)) else null,
    )

    private fun keep(vararg archived: String, src: String) = archived.map { PathLine(it, LineKind.KEPT) } + PathLine("$src → Trash", LineKind.TRASHED)

    private val types = DocumentType.entries.map { TypeCheck(it, true, if (it == DocumentType("INVOICE")) 2 else if (it == DocumentType("CONTRACT")) 2 else 0) }

    @Test
    fun dryRunAndDone() {
        val umowa = Resolve(
            open = true, useNew = false,
            question = "Same content is already archived in 2 places. Which location stays?",
            keep = keep("contract/2025-09/Umowa najmu mieszkanie.docx", "contract/2025-09/umowa_najmu_final.docx", src = "Inbox/umowa_najmu.docx"),
            replace = listOf(PathLine("contract/2026-09/umowa_najmu__e7c0525a.docx", LineKind.KEPT), PathLine("2 archived copies → Trash", LineKind.TRASHED)),
            blocked = null,
        )
        val scan = Resolve(
            open = false, useNew = false, question = "Same content is already archived. Which location stays?",
            keep = keep("official/2026-09/pismo_wrzesien.jpg", src = "Inbox/2026/scan_0012.jpg"),
            replace = listOf(PathLine("official/2026-09/scan_0012__3f9a0cc2.jpg", LineKind.KEPT)),
            blocked = "scan_0012__3f9a0cc2.jpg is taken by another file",
        )
        val rows = listOf(
            row("invoice_2026_03.pdf", "Inbox/", DocumentType("INVOICE"), "invoices/2026-03/invoice_2026_03__8b41e307.pdf", RowStatus.Conflict("Replace archived", true),
                resolve = umowa.copy(open = false, useNew = true)),
            row("statement_08.pdf", "Inbox/bank/", DocumentType("BANK_STATEMENT"), "invoices/2026-08/statement_08__5d20afe6.pdf", RowStatus.WillFile("New")),
            row("umowa_najmu.docx", "Inbox/", DocumentType("CONTRACT"), "contract/2026-09/umowa_najmu__e7c0525a.docx", RowStatus.Conflict("Already there", true), PathStyle.STRUCK, umowa),
            row("scan_0012.jpg", "Inbox/2026/", DocumentType("OFFICIAL"), "official/2026-09/scan_0012__3f9a0cc2.jpg", RowStatus.Conflict("Already there", true), PathStyle.STRUCK, scan),
            row("Faktura_marzec.pdf", "Inbox/2026/", DocumentType("INVOICE"), "invoices/2026-03/Faktura_marzec__8b41e307.pdf", RowStatus.Twice("Same file twice"), PathStyle.STRUCK),
            row("contract_scan.pdf", "Inbox/2026/", DocumentType("CONTRACT"), "contract/2026-09/contract_scan__0ff184ab.pdf", RowStatus.WillFile("New")),
            row("notes.txt", "Inbox/", null, null, RowStatus.Held("Not confirmed"), PathStyle.MUTED, review = true),
        )
        val dry = CleaningState(
            hasFolder = true, mode = SortMode.MOVE, destination = "~/Documents/Sorted/", summary = "6 files ready to move. 1 file skipped.",
            readyCount = 6, types = types, rows = rows,
            counts = mapOf(CleaningFilter.ALL to 7, CleaningFilter.CONFLICTS to 4, CleaningFilter.NEW to 2, CleaningFilter.SKIPPED to 1),
            dryRun = DryRunSummary("11:50", new = 2, alreadyThere = 3, twice = 1, archivedToTrash = 2, toFile = 3),
            trashLine = "3 Inbox files go to the Trash",
        )
        render("dry-run", dry)
        readmeScreenshot("cleaning", AppTab.CLEANING, readyCount = 3) { CleaningScreen(dry, {}) }
        render("preview", dry.copy(dryRun = null, trashLine = null, rows = rows.map { it.copy(resolve = null, status = if (it.status is RowStatus.Held) it.status else RowStatus.WillFile("Will move"), destinationStyle = if (it.status is RowStatus.Held) PathStyle.MUTED else PathStyle.NORMAL) }))
        render(
            "done",
            dry.copy(
                dryRun = null, trashLine = null, readyCount = 0, summary = "Everything ready has been filed.",
                done = DoneSummary(
                    "3 files moved · 1 replaced in archive · 5 to Trash", skipped = 1, canUndo = true,
                    trashNote = "Undo puts moved files back. Archived copies sent to the Trash must be restored from the Trash by hand.",
                ),
                rows = listOf(
                    rows[0].copy(resolve = null, status = RowStatus.Filed("Replaced")),
                    rows[1].copy(status = RowStatus.Filed("Moved")),
                    rows[2].copy(resolve = null, status = RowStatus.Settled("Moved to Trash")),
                    rows[3].copy(resolve = null, status = RowStatus.RunSkipped("Skipped · Changed since the scan"), destinationStyle = PathStyle.MUTED),
                ) + rows.drop(4),
            ),
        )
    }
}
