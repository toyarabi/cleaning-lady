package cleaninglady.feature.extraction

import cleaninglady.core.designsystem.component.LARGE_FILE_BYTES
import cleaninglady.core.designsystem.component.SelectMenuGroup
import cleaninglady.core.designsystem.component.SelectRule
import cleaninglady.core.designsystem.component.menu
import cleaninglady.core.designsystem.component.pick

/** The "Select…" menu's entries: the files of the shown rows each one picks. */
private val selectRules: List<SelectRule<ContentRow>> =
    listOf(
        SelectRule<ContentRow>("status:notExtracted", "By status", "Not extracted yet") { it.status == ContentStatus.NotExtracted },
        SelectRule("status:extracted", "By status", "Extracted") { it.status is ContentStatus.Extracted },
        SelectRule("status:unreadable", "By status", "Unreadable") { it.status is ContentStatus.Unreadable },
        SelectRule("status:needsOcr", "By status", "Needs OCR") { it.status is ContentStatus.NeedsOcr },
    ) + FileCategory.entries.map { c ->
        SelectRule<ContentRow>("kind:${c.name}", "By kind", c.label) { category(it.type, it.extension, it.extensionMismatch) == c }
    } + SelectRule("size:large", "By size", "Larger than 20 MB") { it.size > LARGE_FILE_BYTES }

/** The menu for [rows]; a kind with no files is left out, a status or size entry shows 0 and is disabled. */
internal fun selectMenu(rows: List<ContentRow>): List<SelectMenuGroup> = selectRules.menu(rows, hideEmpty = setOf("By kind"))

/** Ids of the [rows] that [ruleId] picks; empty for an unknown rule. */
internal fun idsFor(ruleId: String, rows: List<ContentRow>): Set<Long> = selectRules.pick(ruleId, rows).mapTo(HashSet()) { it.id }
