package cleaninglady.feature.classification

import cleaninglady.core.model.FileKind
import cleaninglady.core.designsystem.component.LARGE_FILE_BYTES
import cleaninglady.core.designsystem.component.SelectMenuGroup
import cleaninglady.core.designsystem.component.SelectRule
import cleaninglady.core.designsystem.component.menu
import cleaninglady.core.designsystem.component.pick
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.value.FileHash

private fun classified(row: DocumentRow) = row.status as? DocumentStatus.Classified

/** The "Select…" menu's entries: the documents of the shown rows each one picks. */
private val selectRules: List<SelectRule<DocumentRow>> =
    DocumentType.entries.map { t -> SelectRule<DocumentRow>("type:${t.name}", "By type", t.label) { classified(it)?.type == t } } +
        listOf(
            SelectRule<DocumentRow>("status:notClassified", "By status", "Not classified yet") { it.status == DocumentStatus.NotClassified },
            SelectRule("status:needsReview", "By status", "Needs review") { classified(it)?.needsReview == true },
            SelectRule("status:toConfirm", "By status", "To confirm") { classified(it)?.reviewed == false && !it.leftOut },
            SelectRule("status:corrected", "By status", "Corrected") { classified(it)?.corrected == true },
        ) +
        listOf(FileKind.DOCUMENT, FileKind.IMAGE, FileKind.TEXT).map { k -> SelectRule<DocumentRow>("kind:${k.label}", "By kind", k.label) { it.kind == k } } +
        SelectRule("size:large", "By size", "Larger than 20 MB") { it.size > LARGE_FILE_BYTES }

/** The menu for [rows]; a type or kind with no documents is left out, a status or size entry shows 0 and is disabled. */
internal fun selectMenu(rows: List<DocumentRow>): List<SelectMenuGroup> = selectRules.menu(rows, hideEmpty = setOf("By type", "By kind"))

/** Hashes of the [rows] that [ruleId] picks; empty for an unknown rule. */
internal fun shasFor(ruleId: String, rows: List<DocumentRow>): Set<FileHash> = selectRules.pick(ruleId, rows).mapTo(HashSet()) { it.fileHash }
