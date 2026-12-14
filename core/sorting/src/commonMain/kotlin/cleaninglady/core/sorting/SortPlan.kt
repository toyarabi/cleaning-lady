package cleaninglady.core.sorting

import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ScannedFile
import cleaninglady.core.model.SortMode
import kotlinx.datetime.LocalDate
import cleaninglady.core.model.value.FileHash

/**
 * The dry run: what sorting a folder would do, file by file, with nothing touched. [SortService.apply]
 * carries out exactly this plan (checking every step again), so the list the user reviewed is what
 * happens.
 *
 * Every document the Classification screen lists has an item per copy in the folder, so the
 * Cleaning screen can show why one isn't filed; only confirmed ones are ever moved or copied.
 * [only] narrows it to the document types the user checked.
 */
data class SortPlan(
    val folderId: Long,
    /** The scanned folder's absolute path. */
    val folderPath: String,
    /** The destination as an absolute path, "~" resolved; empty when not set. */
    val destination: String,
    val mode: SortMode,
    val items: List<SortItem>,
    /** Files already inside the destination (it lies inside the scanned folder): left out. */
    val insideDestination: Int,
    /** Why nothing can be sorted (no destination, it can't be read, …); [items] is empty then. */
    val problem: SortProblem? = null,
    /**
     * Contents whose "Already there" the user resolved with "Use new location": the file
     * goes to its planned path and every archived copy to the Trash. Every other one keeps the
     * archived copy (the default). Chosen file by file, never for all.
     */
    val useNewLocation: Set<FileHash> = emptySet(),
) {
    fun count(kind: (SortAction) -> Boolean): Int = items.count { kind(it.action) }

    /** Files that would go into the destination. */
    val toPlace: Int get() = count { it is SortAction.Place }

    /** Files whose content is already in the destination or placed by another copy: Move sends them to the Trash, Copy leaves them. */
    val alreadyThere: Int get() = count { it is SortAction.AlreadyArchived || it is SortAction.ExtraCopy }

    val held: Int get() = count { it is SortAction.Held }

    /**
     * The plan for the checked [types] only, plus the files that aren't documents when [others];
     * documents not classified yet have no type and are left out.
     */
    fun only(types: Set<DocumentType>, others: Boolean = true): SortPlan = copy(items = items.filter { if (it.other) others else it.type in types })

    /** True when [item] is already archived and goes to its planned path instead (see [useNewLocation]). */
    fun replaces(item: SortItem): Boolean {
        val action = item.action as? SortAction.AlreadyArchived ?: return false
        return item.fileHash in useNewLocation && action.replaceBlocked == null && item.target != null
    }
}

data class SortItem(
    val fileHash: FileHash,
    /** The file in the scanned folder. */
    val file: ScannedFile,
    /** The confirmed or model's type; null when not classified yet. */
    val type: DocumentType?,
    val date: LocalDate?,
    /**
     * Where it goes (or would go once confirmed), relative to the destination; null when that can't
     * be worked out: not classified, type not sorted, no date, bad folder template.
     */
    val target: String?,
    val action: SortAction,
    /** Not a document: an archive, a shortcut, an empty file, … It goes to [OTHER_FOLDER] and has no [type]. */
    val other: Boolean = false,
)

sealed interface SortAction {
    /** Moved or copied to [target], a path relative to the destination, e.g. `Invoice/2026-03/faktura__0ff184ab.pdf`. */
    data class Place(val target: String) : SortAction

    /**
     * The same content is already in the destination at [existing] (every copy, relative to it), under
     * any name or folder, put there earlier by this app or not. By default the archived copies stay:
     * Move sends this file to the Trash, Copy does nothing. With "Use new location"
     * ([SortPlan.useNewLocation]) this file goes to [SortItem.target] and the archived copies to the
     * Trash, unless [replaceBlocked] says why it can't.
     *
     * [copyOf]: another copy of the same content in the scanned folder carries the choice; this one
     * follows it (to the Trash with Move, once the content is safely archived).
     */
    data class AlreadyArchived(
        val existing: List<String>,
        val copyOf: String? = null,
        val replaceBlocked: ReplaceBlock? = null,
    ) : SortAction

    /**
     * Another copy of the same content in the scanned folder, [placedFrom], is the one placed at
     * [target]. Handled like [AlreadyArchived] once that copy is there.
     */
    data class ExtraCopy(val placedFrom: String, val target: String) : SortAction

    /** An empty file, with Move: it goes to the Trash (with Copy it is held: [HoldReason.EMPTY]). */
    data object TrashEmpty : SortAction

    /** Not filed now, for [reason]; the file stays where it is. */
    data class Held(val reason: HoldReason) : SortAction
}

enum class HoldReason(val label: String) {
    /** The user left it out of every step (Content Extraction or Classification): Include again there. */
    LEFT_OUT("Left out"),

    /** A file Content Extraction reads, without text: not extracted yet, or it can't be (a password). */
    NO_TEXT("No text"),

    /** An empty file: Copy leaves it, Move sends it to the Trash. */
    EMPTY("Empty file"),

    /** Has text but the model hasn't classified it yet. */
    NOT_CLASSIFIED("Not classified"),

    /** Unsure or cut, not confirmed yet. */
    NEEDS_REVIEW("Needs review"),

    /** Classified with confidence but not confirmed: only confirmed documents are filed. */
    NOT_CONFIRMED("Not confirmed"),

    /** The type's folder uses a date and the document has none: pick one on the Classification screen. */
    NEEDS_DATE("No date"),

    /** "Sort files of this type" is off in Settings. */
    TYPE_OFF("Type not sorted"),

    /** The type's folder template has an error. */
    BAD_FOLDER("Folder template has an error"),

    /** A different file already has the target's name (the 8-character hash code clashed). */
    NAME_TAKEN("A different file has this name"),
}

/** Why "Use new location" can't be chosen for a file already archived. */
enum class ReplaceBlock {
    /** No planned path: the type's folder needs a date the document hasn't got, or has an error. */
    NO_FOLDER,

    /** A different file already has the planned path's name. */
    NAME_TAKEN,

    /** An archived copy already is at the planned path: nothing to choose. */
    AT_TARGET,
}

enum class SortProblem(val label: String) {
    NO_DESTINATION("Choose a destination folder in Settings → Classification"),
    SAME_AS_FOLDER("The destination is the scanned folder itself"),
    DESTINATION_UNREADABLE("The destination folder can't be read"),
    FOLDER_MISSING("The scanned folder is no longer known"),
}
