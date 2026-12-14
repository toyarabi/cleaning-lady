package cleaninglady.feature.cleaning

import cleaninglady.core.model.value.FileHash
import cleaninglady.core.designsystem.component.QuickLook
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.SortMode

/**
 * Cleaning (design "Cleaning Conflict Options" 3a, "Inline resolve"): files the selected folder's
 * confirmed documents into the destination from Settings → Classification. The sidebar sums up and
 * acts; the filter row (All / Conflicts / New / Skipped) and the sidebar's type
 * checkboxes narrow the list, one line per file. The checked types are what the dry run and Move / Copy cover.
 * A file already archived opens a choice under its row: keep the archived copy
 * (default) or use the new location, decided file by file.
 */
data class CleaningState(
    val hasFolder: Boolean = false,
    val mode: SortMode = SortMode.MOVE,
    /** The destination as shown, with a trailing slash; null when not set. */
    val destination: String? = null,
    /** What the button does to the scanned folder, from Settings (saved): "Move · files leave Inbox". */
    val modeText: String = "",
    /** "4 files ready to move. 3 files skipped." Shown until there is a dry run. */
    val summary: String = "",
    /** Files the button would file now, of the checked types. */
    val readyCount: Int = 0,
    val types: List<TypeCheck> = emptyList(),
    /** "Other files": archives, shortcuts, empty files… filed under other/. */
    val others: OthersCheck = OthersCheck(true, 0),
    val filter: CleaningFilter = CleaningFilter.ALL,
    /** Rows per filter, for the filter row. */
    val counts: Map<CleaningFilter, Int> = emptyMap(),
    val rows: List<CleaningRow> = emptyList(),
    /** The destination is being read for a dry run. */
    val checking: Boolean = false,
    val dryRun: DryRunSummary? = null,
    /**
     * Above the buttons: files of the checked types that won't be filed and need something done
     * first (not classified, no text, not confirmed…), so nothing is left behind unnoticed.
     * Left out and "Type not sorted" are the user's own choice and not counted.
     */
    val heldWarning: HeldWarning? = null,
    /** Under the button, when some files replace an archived copy: "136 new · 3 replace an archived copy". */
    val splitLine: String? = null,
    /** Under the button: "3 Inbox files go to the Trash". */
    val trashLine: String? = null,
    /** Documents changed since the dry run: its counts no longer fit. */
    val stale: Boolean = false,
    val run: RunProgress? = null,
    val done: DoneSummary? = null,
    /** Why nothing can be filed, or why the last request didn't start. */
    val problem: String? = null,
    /** The focused file shown over the list (Space); null when closed. */
    val quickLook: QuickLook? = null,
    /** Under "No preview available": where the file is, its size, what to do. */
    val quickLookDetails: String = "",
) {
    val allChecked: Boolean get() = types.all { it.checked } && others.checked
    val allCount: Int get() = types.sumOf { it.readyCount } + others.readyCount

    /**
     * "Copy 3 files" after a dry run; before one, no number: the destination isn't read yet, so files
     * already archived can't be told apart ("Copy 429 files" when 1 was new).
     */
    val runLabel: String get() = "${if (mode == SortMode.COPY) "Copy" else "Move"} ${dryRun?.takeIf { readyCount > 0 }?.let { files(it.toFile) } ?: "files"}"
    val canRun: Boolean get() = readyCount > 0 && run == null && !checking && destination != null

    /** Some row can be resolved: "Click any amber status to choose." */
    val hasChoices: Boolean get() = rows.any { it.resolve != null }
    val emptyText: String
        get() = when {
            types.none { it.checked } -> "Check a document type to file it."
            filter == CleaningFilter.SKIPPED -> "Nothing is skipped."
            filter == CleaningFilter.CONFLICTS -> if (dryRun == null) "Run a dry run to find conflicts." else "No conflicts."
            filter == CleaningFilter.NEW -> "Nothing new to file."
            else -> "No documents of the checked types."
        }
}

data class TypeCheck(val type: DocumentType, val checked: Boolean, val readyCount: Int)

/** "5 files won't be filed" with one line per reason: "2 Not classified". */
data class HeldWarning(val total: Int, val reasons: List<Pair<String, Int>>) {
    val title: String get() = "${files(total)} won't be filed"
}

/** The "Other files" checkbox: files that aren't documents, [readyCount] of them get filed. */
data class OthersCheck(val checked: Boolean, val readyCount: Int)

enum class CleaningFilter(val label: String) { ALL("All"), CONFLICTS("Conflicts"), NEW("New"), SKIPPED("Skipped") }

data class DryRunSummary(
    /** "14:02". */
    val at: String,
    val new: Int,
    val alreadyThere: Int,
    val twice: Int,
    /** Archived copies "Use new location" sends to the Trash. */
    val archivedToTrash: Int = 0,
    /** Files using their new location: each replaces its archived copies. */
    val replacing: Int = 0,
    /** Files that go into the destination: new ones and the ones using their new location. */
    val toFile: Int = new,
)


data class RunProgress(val done: Int, val total: Int, val current: String?, val mode: SortMode) {
    val title: String get() = "${if (mode == SortMode.COPY) "Copying" else "Moving"} ${minOf(done + 1, total)} of $total"
    val fraction: Float get() = if (total == 0) 0f else done.toFloat() / total
}

data class DoneSummary(
    /** "8 files moved · 1 replaced in archive · 2 to Trash · 1 already there". */
    val text: String,
    val skipped: Int,
    /** Moved or copied files Undo can put back. */
    val canUndo: Boolean,
    /** "2 files in the Trash: put them back from there." */
    val trashNote: String?,
)

data class CleaningRow(
    /** Unique per file: its path in the scanned folder. */
    val key: String,
    val name: String,
    /** Where it is, shown after the name: "Inbox/2026/". */
    val source: String,
    /** Null: not classified yet, or [other]. */
    val type: DocumentType?,
    /** Not a document: goes to other/. */
    val other: Boolean = false,
    /** Path relative to the destination; null: [noPath] is shown. */
    val destination: String?,
    val destinationStyle: PathStyle,
    /** Shown instead of [destination] when it is null: "Stays in Inbox", "—". */
    val noPath: String,
    val status: RowStatus,
    /** "Already there": the choice opened under the row; null for every other row. */
    val resolve: Resolve?,
    /** In its own app ("Open"): held files the Classification screen can't help with — no text, empty, other. */
    val openable: Boolean = false,
    /** Hash to open on the Classification screen ("Review"), null when there is nothing to fix there. */
    val reviewHash: FileHash?,
    /** ↑ / ↓ stop here: every row except the ones with nothing to decide: "New" and "Already there · same path". */
    val focusable: Boolean = true,
    /** The row ↑ / ↓ stopped on. */
    val focused: Boolean = false,
)

enum class PathStyle {
    /** Where the file goes (or went). */
    NORMAL,

    /** A path that isn't used: the archived copy stays, another copy goes there. */
    STRUCK,

    /** Not filed now. */
    MUTED,
}

/** The two-card choice under an "Already there" row. */
data class Resolve(
    val open: Boolean,
    val useNew: Boolean,
    /** "Same content is already archived in 2 places. Which location stays?" */
    val question: String,
    val keep: List<PathLine>,
    val replace: List<PathLine>,
    /** The card is picked with ← / → and waits for Enter; false once confirmed or when picked by click. */
    val arrowPick: Boolean = false,
    /** Why "Use new location" is off: "scan_0012.jpg is taken by another file". */
    val blocked: String?,
)

data class PathLine(val text: String, val kind: LineKind)

enum class LineKind {
    /** ✓ stays or goes there. */
    KEPT,

    /** ✕ goes to the Trash. */
    TRASHED,

    /** Unchanged, e.g. Copy leaves the scanned folder alone. */
    UNCHANGED,
}

sealed interface RowStatus {
    /** "Will move" before a dry run, "New" after. */
    data class WillFile(val label: String) : RowStatus

    /** "Already there" / "Replace archived": amber, opens the choice when [resolvable]. */
    data class Conflict(val label: String, val resolvable: Boolean) : RowStatus

    /** "Same file twice": another copy of the content decides. */
    data class Twice(val label: String) : RowStatus

    /** "Moved" / "Copied" / "Replaced". */
    data class Filed(val label: String) : RowStatus

    /** "Moved to Trash" / "Left in place" / "Put back". */
    data class Settled(val label: String) : RowStatus

    /** Skipped while filing: changed since the dry run, a different file at the target, an error. */
    data class RunSkipped(val text: String) : RowStatus

    /** An empty file that goes to the Trash with Move. */
    data class ToTrash(val label: String) : RowStatus

    /** Not filed: "Not confirmed". */
    data class Held(val reason: String) : RowStatus
}

sealed interface CleaningAction {
    data class ToggleType(val type: DocumentType) : CleaningAction
    data object ToggleAll : CleaningAction
    data object ToggleOthers : CleaningAction
    data class SetFilter(val filter: CleaningFilter) : CleaningAction

    /** Opens or closes the choice under an "Already there" row. */
    data class ToggleResolve(val key: String) : CleaningAction

    /** ↑ / ↓: the next row ([by] 1) or the previous one (-1) that can be focused; a row with a choice opens. */
    data class MoveFocus(val by: Int) : CleaningAction

    /** ← / → on an open choice: picks a card, not saved until [ConfirmFocus]. */
    data class PickWithArrow(val useNew: Boolean) : CleaningAction

    /** Enter: saves the card picked with the arrows, then moves to the next row. */
    data object ConfirmFocus : CleaningAction

    /** A click on a row: it gets the focus (Space then previews it). */
    data class Focus(val key: String) : CleaningAction

    /** A click on the file name: the large preview of that file. */
    data class Preview(val key: String) : CleaningAction

    /** "Open": the file in its own app (a password PDF asks for its password there). */
    data class Open(val key: String) : CleaningAction

    /** Space: opens or closes the large preview of the focused file. */
    data object ToggleQuickLook : CleaningAction

    /** Esc, the close button or a click beside the preview. */
    data object CloseQuickLook : CleaningAction

    /** A PDF page of the preview came into view: render it. */
    data class ShowQuickLookPage(val index: Int) : CleaningAction

    /** Keep the archived copy ([useNew] false) or use the new location, for this row's content. */
    data class Choose(val key: String, val useNew: Boolean) : CleaningAction
    data object DryRun : CleaningAction
    data object Run : CleaningAction
    data object Stop : CleaningAction
    data object Undo : CleaningAction
    data class Review(val fileHash: FileHash) : CleaningAction
    data object OpenSettings : CleaningAction
}

sealed interface CleaningEffect {
    /** Open the document on the Classification screen. */
    data class Review(val fileHash: FileHash) : CleaningEffect

    /** Open Settings → Classification (folder rules). */
    data object OpenSettings : CleaningEffect
}

internal fun files(n: Int) = if (n == 1) "1 file" else "$n files"
