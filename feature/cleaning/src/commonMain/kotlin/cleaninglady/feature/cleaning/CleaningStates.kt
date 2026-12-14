package cleaninglady.feature.cleaning

import cleaninglady.core.model.value.FileHash
import cleaninglady.core.designsystem.format.formatSize
import cleaninglady.core.designsystem.component.QuickLook
import cleaninglady.core.designsystem.component.QuickLookContent
import cleaninglady.core.designsystem.component.QuickLookPages
import cleaninglady.core.model.FileType
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.SortMode
import cleaninglady.core.sorting.HoldReason
import cleaninglady.core.sorting.ItemOutcome
import cleaninglady.core.sorting.Outcome
import cleaninglady.core.sorting.ReplaceBlock
import cleaninglady.core.sorting.SortAction
import cleaninglady.core.sorting.SortItem
import cleaninglady.core.sorting.SortPlan
import kotlinx.coroutines.flow.map

/**
 * The Cleaning screen's state from the plan, the dry run, the last run and what the user picked: pure,
 * no I/O. [displayPath] shows the destination as the user knows it ("~/Documents/Sorted/").
 */
internal class CleaningStates(private val displayPath: (String) -> String) {
    /** Files of the checked types something will happen to: [CleaningState.readyCount], for the tab's badge without the rows. */
    fun readyCount(plan: SortPlan?, ui: CleaningUi): Int {
        if (plan == null) return 0
        val lastRun = ui.lastRuns[plan.folderId]
        return plan.items.count { it.action !is SortAction.Held && lastRun?.of(it)?.outcome?.let(::handled) != true && visible(it, ui) && (it.other || it.type != null) }
    }

    /** Whether the type checkboxes show [item]. */
    private fun visible(item: SortItem, ui: CleaningUi) = when {
        item.other -> ui.others
        item.type == null -> ui.checked.size == DocumentType.entries.size
        else -> item.type in ui.checked
    }

    fun toState(plan: SortPlan?, ui: CleaningUi, useNew: Set<FileHash>, mode: SortMode, ql: QuickLookData): CleaningState {
        if (plan == null) return CleaningState()
        val move = mode == SortMode.MOVE
        val allTypes = ui.checked.size == DocumentType.entries.size
        fun visible(item: SortItem) = visible(item, ui)
        val lastRun = ui.lastRuns[plan.folderId]
        val done = lastRun?.byPath.orEmpty()
        val dry = ui.dry?.takeIf { it.basis == key(plan) }
        val stale = ui.dry != null && dry == null && ui.filing == null
        val dryPlan = dry?.plan?.copy(useNewLocation = useNew)
        val dryByPath = dryPlan?.items?.associateBy { it.file.relPath }.orEmpty()
        val finished = { item: SortItem -> lastRun?.of(item)?.outcome?.let(::handled) == true }
        // Every file something will happen to, as the design counts: placed, or already there (Trash with Move).
        val ready = plan.items.filter { it.action !is SortAction.Held && !finished(it) }
        val root = plan.destination.takeIf { it.isNotEmpty() }?.let { displayPath(it).trimEnd('/') + "/" }
        val folder = plan.folderPath.trimEnd('/').substringAfterLast('/')
        // Other copies in the folder of an archived content, by the copy that carries the choice.
        val followers = dryPlan?.items.orEmpty().mapNotNull { item -> (item.action as? SortAction.AlreadyArchived)?.copyOf?.let { it to item.file.relPath } }
            .groupBy({ it.first }, { it.second })

        val items = plan.items.filter { visible(it) } +
            // Files moved away by the last run, no longer in the folder.
            done.values.filter { d -> visible(d.item) && plan.items.none { it.file.relPath == d.item.file.relPath } }.map { it.item }
        val all = items.map { item ->
            val reviewed = dryByPath[item.file.relPath] ?: item
            // "Left in place" only while the file is still what that run saw (held then, confirmed since: ready now).
            val last = done[item.file.relPath]?.takeIf { it.outcome != Outcome.Unchanged || it.item.action::class == reviewed.action::class }
            row(reviewed, last?.outcome, dryPlan, folder, move, ui, followers[item.file.relPath].orEmpty())
        }
        fun matches(row: CleaningRow, filter: CleaningFilter) = when (filter) {
            CleaningFilter.ALL -> true
            CleaningFilter.CONFLICTS -> row.status is RowStatus.Conflict || row.status is RowStatus.Twice
            CleaningFilter.NEW -> row.status is RowStatus.WillFile
            CleaningFilter.SKIPPED -> row.status is RowStatus.Held || row.status is RowStatus.RunSkipped
        }

        val readyChecked = readyCount(plan, ui)
        val dryChecked = dryPlan?.only(ui.checked, ui.others)?.let { p -> p.items.filterNot(finished).map { p to it } }
        val outcomes = lastRun?.outcomes.orEmpty()
        val dryRun = dryChecked?.let { d ->
            val replacing = d.filter { (p, it) -> p.replaces(it) && (it.action as SortAction.AlreadyArchived).copyOf == null }.map { it.second }
            DryRunSummary(
                at = dry!!.at,
                new = d.count { it.second.action is SortAction.Place },
                alreadyThere = d.count { (_, it) -> (it.action as? SortAction.AlreadyArchived)?.copyOf == null && it.action is SortAction.AlreadyArchived },
                twice = d.count { (_, it) -> it.action is SortAction.ExtraCopy || (it.action as? SortAction.AlreadyArchived)?.copyOf != null },
                archivedToTrash = replacing.sumOf { (it.action as SortAction.AlreadyArchived).existing.size },
                replacing = replacing.size,
                toFile = d.count { it.second.action is SortAction.Place } + replacing.size,
            )
        }
        val warned = plan.items.filter { item ->
            val reason = (item.action as? SortAction.Held)?.reason
            visible(item) && reason != null && reason !in CHOSEN && !finished(item)
        }
        val heldWarning = warned.takeIf { it.isNotEmpty() }?.let { list ->
            HeldWarning(list.size, list.groupingBy { (it.action as SortAction.Held).reason }.eachCount().entries
                .sortedBy { it.key.ordinal }.map { it.key.label to it.value })
        }
        // The button counts both ("Copy 139 files" hid that 3 of them replace archived copies).
        val splitLine = dryRun?.takeIf { it.replacing > 0 }?.let { "${it.new} new · ${it.replacing} ${if (it.replacing == 1) "replaces an archived copy" else "replace an archived copy"}" }
        val trashLine = dryChecked?.let { d ->
            if (move) {
                // Already there (kept) and every extra copy; a file using its new location moves instead.
                val n = d.count { (p, it) -> it.action is SortAction.ExtraCopy || it.action == SortAction.TrashEmpty || (it.action is SortAction.AlreadyArchived && !(p.replaces(it) && (it.action as SortAction.AlreadyArchived).copyOf == null)) }
                n.takeIf { it > 0 }?.let { "$it $folder ${if (it == 1) "file goes" else "files go"} to the Trash" }
            } else {
                dryRun?.archivedToTrash?.takeIf { it > 0 }?.let { "$it archived ${if (it == 1) "copy goes" else "copies go"} to the Trash" }
            }
        }
        val shown = all.filter { matches(it, ui.filter) }
        val quickLook = ui.focus.takeIf { ui.quickLook }?.let { key ->
            val at = shown.indexOfFirst { it.key == key }
            val item = plan.items.firstOrNull { it.file.relPath == key }
            if (at < 0 || item == null) return@let null
            val loaded = ql.loaded?.takeIf { it.first.relPath == key }?.second ?: QuickLookContent.Loading
            val content = if (loaded is QuickLookContent.Pdf) {
                val images = ql.images.of(key)
                QuickLookContent.Pdf(loaded.pages.mapIndexed { i, page -> page.copy(bitmap = images[i]) })
            } else {
                loaded
            }
            QuickLook(name = shown[at].name, position = at + 1, count = shown.size, content = content, switchable = false, showingText = false)
        }
        val filing = ui.filing
        return CleaningState(
            hasFolder = true,
            mode = mode,
            destination = root,
            // Read-only: Move / Copy is set in Settings only (shown so it's never a surprise).
            modeText = if (move) "Move · files leave $folder" else "Copy · $folder stays as it is",
            summary = when {
                filing != null -> filing.title + "…"
                readyChecked > 0 -> "${files(readyChecked)} to check against the archive" +
                    (if (allTypes) "" else " in ${ui.checked.size} of ${DocumentType.entries.size} types") + ". Dry run shows which are new."
                outcomes.any { it.outcome is Outcome.Moved || it.outcome is Outcome.Copied || it.outcome is Outcome.Replaced } -> "Everything ready has been filed."
                else -> "Nothing is ready to file yet."
            },
            readyCount = readyChecked,
            types = DocumentType.entries.map { t -> TypeCheck(t, t in ui.checked, ready.count { !it.other && it.type == t }) },
            others = OthersCheck(ui.others, ready.count { it.other }),
            filter = ui.filter,
            counts = CleaningFilter.entries.associateWith { f -> all.count { matches(it, f) } },
            rows = shown,
            checking = ui.busy == CleaningBusy.Checking,
            dryRun = dryRun,
            heldWarning = heldWarning,
            splitLine = splitLine,
            trashLine = trashLine,
            stale = stale,
            run = ui.filing,
            done = if (ui.filing != null || outcomes.none { it.outcome !is Outcome.Unchanged }) null else doneSummary(outcomes, move),
            problem = ui.problem ?: plan.problem?.label,
            quickLook = quickLook,
            quickLookDetails = quickLook?.let { _ ->
                val item = plan.items.firstOrNull { it.file.relPath == ui.focus }
                val row = shown.firstOrNull { it.key == ui.focus }
                when {
                    item == null || row == null -> ""
                    item.file.size == 0L -> "${row.source} · empty file, 0 bytes: there is nothing inside."
                    else -> "${row.source} · ${formatSize(item.file.size)}. Open shows it in its own app."
                }
            }.orEmpty(),
        )
    }


    private fun row(item: SortItem, outcome: Outcome?, dryPlan: SortPlan?, folder: String, move: Boolean, ui: CleaningUi, followers: List<String>): CleaningRow {
        val action = item.action
        val archived = action as? SortAction.AlreadyArchived
        val chooses = archived != null && archived.copyOf == null
        val replace = dryPlan != null && dryPlan.replaces(item)
        val target = when (outcome) {
            is Outcome.Moved -> outcome.target
            is Outcome.Copied -> outcome.target
            is Outcome.Replaced -> outcome.target
            else -> (action as? SortAction.Place)?.target ?: item.target
        }
        val style = when (outcome) {
            is Outcome.Moved, is Outcome.Copied, is Outcome.Replaced -> PathStyle.NORMAL
            is Outcome.Trashed, is Outcome.AlreadyThere -> PathStyle.STRUCK
            is Outcome.Skipped, is Outcome.Failed, Outcome.MovedBack, Outcome.EmptyTrashed -> PathStyle.MUTED
            Outcome.Unchanged, null -> when {
                action is SortAction.Place -> PathStyle.NORMAL
                action is SortAction.Held || action == SortAction.TrashEmpty -> PathStyle.MUTED
                chooses && replace && outcome == null -> PathStyle.NORMAL
                else -> PathStyle.STRUCK
            }
        }
        val status = when (outcome) {
            is Outcome.Moved -> RowStatus.Filed("Moved")
            is Outcome.Copied -> RowStatus.Filed("Copied")
            is Outcome.Replaced -> RowStatus.Filed("Replaced")
            is Outcome.Trashed, Outcome.EmptyTrashed -> RowStatus.Settled("Moved to Trash")
            is Outcome.AlreadyThere -> RowStatus.Settled("Left in place")
            Outcome.MovedBack -> RowStatus.Settled("Put back")
            is Outcome.Skipped -> RowStatus.RunSkipped("Skipped · ${outcome.reason}")
            is Outcome.Failed -> RowStatus.RunSkipped("Failed · ${outcome.message}")
            Outcome.Unchanged, null -> when {
                action is SortAction.Held -> RowStatus.Held(action.reason.label)
                action == SortAction.TrashEmpty -> RowStatus.ToTrash("Empty · to Trash")
                outcome == Outcome.Unchanged -> RowStatus.Settled("Left in place")
                action is SortAction.Place -> RowStatus.WillFile(if (dryPlan != null) "New" else "Will ${if (move) "move" else "copy"}")
                // Nothing to decide: the archived copy already is at the new path.
                chooses && archived.replaceBlocked == ReplaceBlock.AT_TARGET -> RowStatus.Settled("Already there · same path")
                chooses -> RowStatus.Conflict(
                    when {
                        replace -> "Replace archived"
                        archived.replaceBlocked != null -> "Already there · can't replace"
                        else -> "Already there · you choose"
                    },
                    resolvable = true,
                )
                else -> RowStatus.Twice("Same file twice")
            }
        }
        val resolve = if (chooses && outcome == null) resolve(item, archived!!, replace, folder, move, ui.open == item.file.relPath, followers, ui.pending.takeIf { ui.focus == item.file.relPath }) else null
        val reason = (action as? SortAction.Held)?.reason
        val subfolder = item.file.relPath.substringBeforeLast('/', "")
        return CleaningRow(
            key = item.file.relPath,
            name = item.file.name,
            source = "$folder/" + if (subfolder.isEmpty()) "" else "$subfolder/",
            type = item.type,
            other = item.other,
            destination = target,
            destinationStyle = style,
            noPath = when {
                reason == HoldReason.TYPE_OFF || reason == HoldReason.EMPTY -> "Stays in $folder"
                action == SortAction.TrashEmpty || outcome == Outcome.EmptyTrashed -> "Trash"
                else -> "—"
            },
            status = status,
            resolve = resolve,
            reviewHash = item.fileHash.takeIf { outcome == null && reason in REVIEWABLE },
            openable = outcome == null && reason != null && reason !in REVIEWABLE,
            // Nothing to decide on a new file or on one already at its new path: ↑ / ↓ pass them by.
            focusable = status !is RowStatus.WillFile && !(chooses && archived.replaceBlocked == ReplaceBlock.AT_TARGET && outcome == null),
            focused = ui.focus == item.file.relPath,
        )
    }

    /** The two cards under an "Already there" row: what stays and what goes to the Trash either way. */
    private fun resolve(item: SortItem, action: SortAction.AlreadyArchived, useNew: Boolean, folder: String, move: Boolean, open: Boolean, followers: List<String>, pending: Boolean?): Resolve {
        val source = "$folder/${item.file.relPath}"
        val existing = action.existing
        val others = if (move) followers.map { PathLine("$folder/$it → Trash", LineKind.TRASHED) } else emptyList()
        val keep = existing.map { PathLine(it, LineKind.KEPT) } +
            (if (move) PathLine("$source → Trash", LineKind.TRASHED) else PathLine("$source stays, not copied", LineKind.UNCHANGED)) +
            others
        val replace = listOfNotNull(
            item.target?.let { PathLine(it, LineKind.KEPT) },
            PathLine(if (existing.size == 1) "${existing.single()} → Trash" else "${existing.size} archived copies → Trash", LineKind.TRASHED),
            if (move) null else PathLine("$source stays", LineKind.UNCHANGED),
        ) + others
        // "Not needed" means nothing to decide; "Unavailable" means something the user can fix first.
        val blocked = when (action.replaceBlocked) {
            null -> null
            ReplaceBlock.NO_FOLDER -> "Unavailable: " + if (item.date == null) "no date for its folder, set one on Classification" else "its folder rule has an error"
            ReplaceBlock.NAME_TAKEN -> "Unavailable: ${item.target?.substringAfterLast('/')} is taken by another file"
            ReplaceBlock.AT_TARGET -> "Not needed: the archived copy already is at the new path"
        }
        val question = when {
            action.replaceBlocked == ReplaceBlock.AT_TARGET -> "Same content is already archived at this exact path. Nothing to decide: the archived copy stays."
            existing.size == 1 -> "Same content is already archived. Which location stays?"
            else -> "Same content is already archived in ${existing.size} places. Which location stays?"
        }
        return Resolve(
            open = open,
            useNew = pending ?: useNew,
            arrowPick = pending != null,
            question = question,
            keep = keep,
            replace = replace,
            blocked = blocked,
        )
    }

    private fun doneSummary(outcomes: List<ItemOutcome>, move: Boolean): DoneSummary {
        fun count(p: (Outcome) -> Boolean) = outcomes.count { p(it.outcome) }
        val filed = count { it is Outcome.Moved || it is Outcome.Copied }
        val replaced = count { it is Outcome.Replaced }
        val trashed = count { it is Outcome.Trashed || it == Outcome.EmptyTrashed } + outcomes.sumOf { (it.outcome as? Outcome.Replaced)?.trashedArchived?.size ?: 0 }
        val there = count { it is Outcome.AlreadyThere } + outcomes.count { it.outcome == Outcome.Unchanged && it.item.action !is SortAction.Held }
        val back = count { it == Outcome.MovedBack }
        val text = buildList {
            add("${files(filed)} ${if (move) "moved" else "copied"}")
            if (replaced > 0) add("$replaced replaced in archive")
            if (trashed > 0) add("$trashed to Trash")
            if (there > 0) add("$there already there")
            if (back > 0) add("$back put back")
        }.joinToString(" · ")
        return DoneSummary(
            text = text,
            skipped = count { it is Outcome.Skipped || it is Outcome.Failed },
            canUndo = filed + replaced > 0,
            trashNote = when {
                replaced > 0 -> "Undo puts moved files back. Archived copies sent to the Trash must be restored from the Trash by hand."
                trashed > 0 -> "${files(trashed)} in the Trash: put ${if (trashed == 1) "it" else "them"} back from there."
                else -> null
            },
        )
    }
}

/** The run did something to the file: it is filed, in the Trash or left as already archived. */
internal fun handled(outcome: Outcome) = outcome is Outcome.Moved || outcome is Outcome.Copied || outcome is Outcome.Replaced ||
    outcome is Outcome.Trashed || outcome is Outcome.AlreadyThere || outcome == Outcome.EmptyTrashed

internal fun reason(outcome: Outcome) = when (outcome) {
    is Outcome.Skipped -> outcome.reason.lowercase()
    is Outcome.Failed -> outcome.message
    else -> ""
}

/** What the list depends on: when it changes, a dry run no longer fits. */
internal fun key(plan: SortPlan): List<String> =
    listOf("${plan.folderId}") +
        plan.items.map { "${it.file.relPath}|${it.fileHash}|${it.type}|${it.other}|${it.target}|${(it.action as? SortAction.Held)?.reason}" } + plan.destination

internal data class CleaningUi(
    val checked: Set<DocumentType> = DocumentType.entries.toSet(),
    /** "Other files" checked. */
    val others: Boolean = true,
    val filter: CleaningFilter = CleaningFilter.ALL,
    /** The "Already there" row whose choice is open. */
    val open: String? = null,
    /** The row ↑ / ↓ stopped on. */
    val focus: String? = null,
    /** The preview of [focus] is open. */
    val quickLook: Boolean = false,
    /** The card picked with ← / → for [focus], before Enter saves it. */
    val pending: Boolean? = null,
    /** Working out the dry run, or filing: never both. */
    val busy: CleaningBusy? = null,
    val dry: Dry? = null,
    /** The last run of each folder (by id), what Undo puts back there. */
    val lastRuns: Map<Long, LastRun> = emptyMap(),
    val problem: String? = null,
) {
    val filing: RunProgress? get() = (busy as? CleaningBusy.Filing)?.progress
}

internal sealed interface CleaningBusy {
    data object Checking : CleaningBusy
    data class Filing(val progress: RunProgress) : CleaningBusy
}

internal data class QuickLookTarget(val root: String, val relPath: String, val type: FileType)

internal class QuickLookData(val loaded: Pair<QuickLookTarget, QuickLookContent>?, val images: QuickLookPages.Rendered)

/** A dry run and the preview it was made from, to tell when it no longer fits. */
internal class Dry(val plan: SortPlan, val basis: List<String>, val at: String)

internal class LastRun(val plan: SortPlan, val outcomes: List<ItemOutcome>) {
    val byPath: Map<String, ItemOutcome> = outcomes.associateBy { it.item.file.relPath }

    /** What this run did to [item]'s file, if it is still the content the run saw. */
    fun of(item: SortItem): ItemOutcome? = byPath[item.file.relPath]?.takeIf { it.item.fileHash == item.fileHash }
}

/** Held by the user's own choice: no warning for them. */
internal val CHOSEN = setOf(HoldReason.LEFT_OUT, HoldReason.TYPE_OFF)

/** Reasons fixed on the Classification screen. */
internal val REVIEWABLE = setOf(HoldReason.NOT_CLASSIFIED, HoldReason.NEEDS_REVIEW, HoldReason.NOT_CONFIRMED, HoldReason.NEEDS_DATE)
