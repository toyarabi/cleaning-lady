package cleaninglady.feature.scanner

import androidx.compose.ui.graphics.ImageBitmap
import cleaninglady.core.model.FileType
import cleaninglady.core.model.value.FileHash

/**
 * Folder Scanner screen state: the selected folder's running scan (screen 2) or its latest
 * finished scan (screen 2b, with the All files / Duplicates tabs).
 */
data class ScannerState(
    /** For display. Null when no folder is selected; the app keeps the tab unavailable then. */
    val folderPath: String? = null,
    val scan: ScannerScan = ScannerScan.NotScanned,
    val tab: ScannerTab = ScannerTab.ALL_FILES,
    val showUnreadableFiles: Boolean = false,
    /** The platform has a Trash the app can move files to. */
    val trashAvailable: Boolean = false,
    /** "Move to Trash" was clicked; waiting for the user to confirm. */
    val confirmTrash: TrashConfirmation? = null,
    /** Files are being moved to the Trash. */
    val trashing: Boolean = false,
    /** What the last "Move to Trash" did, shown until dismissed or another folder/scan is chosen. */
    val trashReport: TrashReport? = null,
    /** The file shown in the preview window, null while it's closed. */
    val preview: FilePreviewState? = null,
    /** Duplicates tab: the group shown side by side in "Compare identical files", null while closed. */
    val compare: DuplicateCompareState? = null,
)

/**
 * Every copy of a duplicate group side by side (design "Compare identical files"). The copies are
 * byte for byte the same, so one [content] serves them all.
 */
data class DuplicateCompareState(
    val group: DuplicateGroupRow,
    /** The copy outlined in accent: the kept one, or the one ← / → moved to, which Enter keeps. */
    val focusId: Long,
    val content: PreviewContent,
    /** How many groups the Duplicates tab lists: the header says "Group 3/41". */
    val groupCount: Int,
)

/** A quick look at one file of the list; the arrow keys move through the list. */
data class FilePreviewState(
    val file: FileRow,
    /** Folder name plus relative path: "Inbox/bank/invoice.pdf". */
    val path: String,
    /** 1-based place of [file] in the list, shown as "3 of 120". */
    val position: Int,
    val total: Int,
    val content: PreviewContent,
)

sealed interface PreviewContent {
    data object Loading : PreviewContent
    class Image(val bitmap: ImageBitmap) : PreviewContent

    /** A document's first page. */
    class Page(val bitmap: ImageBitmap, val pageCount: Int) : PreviewContent

    /** The start of a text file; [truncated] when there is more. */
    data class Text(val text: String, val truncated: Boolean) : PreviewContent

    /** Nothing to show: an unsupported type or a file that can't be read. */
    data class Unavailable(val message: String) : PreviewContent
}

data class TrashConfirmation(val files: Int, val bytes: Long)

data class TrashReport(
    val moved: Int,
    val bytes: Long,
    /** Copies that were left in place, with why. */
    val skipped: List<SkippedCopy>,
    /** Set when nothing was attempted, e.g. a scan was running. */
    val note: String? = null,
)

data class SkippedCopy(
    /** Folder name plus relative path: "Inbox/bank/invoice.pdf". */
    val path: String,
    val reason: String,
)

enum class ScannerTab { ALL_FILES, DUPLICATES, ROTATION }

sealed interface ScannerScan {
    data object NotScanned : ScannerScan

    data class Running(
        /** Relative path of the file being read, null between files. */
        val currentFile: String?,
        val counters: Counters,
        /** Files this scan has seen so far, updated per saved batch. */
        val files: List<FileRow>,
    ) : ScannerScan

    data class Finished(
        val outcome: ScanOutcome,
        /** "at 14:12", "yesterday at 14:12". */
        val finishedLabel: String,
        val counters: Counters,
        /** Every readable file the database holds for the folder. */
        val files: List<FileRow>,
        val duplicates: Duplicates,
        /** Null when every file could be read. */
        val unreadable: Unreadable?,
        /** Files the user already has elsewhere: the "Already have" tile. */
        val alreadyHave: AlreadyHave = AlreadyHave(),
        /** [files] shows only those the user already has (the tile was clicked). */
        val onlyAlreadyHave: Boolean = false,
    ) : ScannerScan
}

enum class ScanOutcome {
    COMPLETED,

    /** Cancelled, or the app quit mid-scan. */
    STOPPED,
    FAILED,
}

/**
 * The counter tiles. A first scan shows "Discovered files"; a rescan shows "Known files" plus
 * "New files discovered" when there are any.
 */
data class Counters(val firstScan: Boolean, val files: Int, val newFiles: Int, val bytes: Long) {
    val knownFiles: Int get() = files - newFiles
}

data class FileRow(
    val id: Long,
    val name: String,
    /** Relative to the folder, `/`-separated. */
    val relPath: String,
    val type: FileType,
    /** Lowercase, without the dot. */
    val extension: String,
    val fileHash: FileHash,
    val size: Long,
    /** First seen by this scan, on a rescan. */
    val isNew: Boolean,
    val extensionMismatch: Boolean,
    /** Another file has the same content. */
    val duplicate: Boolean,
    /** The user already has this content elsewhere; null when not, or not looked up (while scanning). */
    val known: KnownTag? = null,
)

/** Why a file is one the user already has: the strongest reason, archive first. */
sealed interface KnownTag {
    /** The full path shown on hover. */
    val path: String

    /** The same content is in the destination folder. */
    data class InArchive(override val path: String) : KnownTag

    /** A Move / Copy filed it before; [dateLabel] "2026-11-23", [path] where it went. */
    data class Filed(val dateLabel: String, override val path: String) : KnownTag

    /** A copy is in another scanned folder; [folderName] e.g. "Inbox". */
    data class InOtherFolder(val folderName: String, override val path: String) : KnownTag
}

/**
 * The "Already have" tile: files (every copy) by their strongest reason, and how far the archive check got.
 * The counts come from the app's records at once; the archive is read after the scan.
 */
data class AlreadyHave(
    val inArchive: Int = 0,
    val filed: Int = 0,
    val inOtherFolders: Int = 0,
    val archive: ArchiveStatus = ArchiveStatus.CHECKING,
) {
    val files: Int get() = inArchive + filed + inOtherFolders
}

/** The tile's second line: "12 in archive · 3 filed before · checking the archive…". */
val AlreadyHave.summary: String
    get() {
        val counts = listOfNotNull(
            inArchive.takeIf { it > 0 }?.let { "$it in archive" },
            filed.takeIf { it > 0 }?.let { "$it filed before" },
            inOtherFolders.takeIf { it > 0 }?.let { "$it in other folders" },
        )
        val archiveNote = when (archive) {
            ArchiveStatus.CHECKING -> "checking the archive…"
            ArchiveStatus.DONE -> null
            ArchiveStatus.NO_DESTINATION -> "archive not checked: no destination set"
            ArchiveStatus.FAILED -> "the archive couldn’t be read"
        }
        if (counts.isEmpty() && archiveNote == null) return "None in the archive, filed or in other folders"
        return (counts + listOfNotNull(archiveNote)).joinToString(" · ")
    }

/** The row's tag: "In archive", "Filed 2026-11-23", "Also in Inbox". */
val KnownTag.label: String
    get() = when (this) {
        is KnownTag.InArchive -> "In archive"
        is KnownTag.Filed -> "Filed $dateLabel"
        is KnownTag.InOtherFolder -> "Also in $folderName"
    }

enum class ArchiveStatus {
    CHECKING,
    DONE,

    /** No destination in Settings → Classification: only the app's records were looked at. */
    NO_DESTINATION,

    /** The destination couldn't be read. */
    FAILED,
}

data class Duplicates(
    /** Largest reclaimable space first. */
    val groups: List<DuplicateGroupRow> = emptyList(),
) {
    val fileCount: Int get() = groups.sumOf { it.copies.size }
    val reclaimableBytes: Long get() = groups.sumOf { it.size * (it.copies.size - 1) }
    val markedCount: Int get() = groups.sumOf { g -> g.copies.count { !it.keep } }
    val markedBytes: Long get() = groups.sumOf { g -> g.size * g.copies.count { !it.keep } }
}

data class DuplicateGroupRow(
    /** 1-based, shown as "Group 1". */
    val number: Int,
    val fileHash: FileHash,
    val type: FileType,
    val extension: String,
    /** Size of each copy. */
    val size: Long,
    /** Oldest first. Exactly one has [DuplicateCopy.keep]. */
    val copies: List<DuplicateCopy>,
    /** The user chose the kept copy (Keep, or Enter in the compare window); false while it is the default. */
    val decided: Boolean = false,
) {
    init {
        // A group that would lose every copy (or keep two) can't even be shown.
        require(copies.count { it.keep } == 1) { "Group $number must keep exactly one copy, keeps ${copies.count { it.keep }}" }
    }
}data class DuplicateCopy(
    val fileId: Long,
    val name: String,
    /** Folder name plus the file's subfolder: "Inbox/bank/". */
    val folder: String,
    /** "2026-09-02". */
    val modifiedLabel: String,
    val isOldest: Boolean,
    /** The one copy of its group that stays; the others are marked for deletion. The oldest by default. */
    val keep: Boolean,
    /** "2026-09-02 14:12": the compare window's Modified line. */
    val modifiedFull: String = modifiedLabel,
)

data class Unreadable(
    val count: Int,
    /** "Permission denied in Inbox/private/". */
    val reason: String,
    /** Folder name plus relative path: "Inbox/private/tax_return_2025.pdf". */
    val paths: List<String>,
)

sealed interface ScannerAction {
    /** Navigation into the screen, e.g. from the dashboard's "Review →". */
    data class Open(val tab: ScannerTab = ScannerTab.ALL_FILES, val showUnreadableFiles: Boolean = false) : ScannerAction
    data class SelectTab(val tab: ScannerTab) : ScannerAction
    data object ToggleUnreadableFiles : ScannerAction

    /** The "Already have" tile: the list shows only those files, or all again. */
    data object ToggleAlreadyHave : ScannerAction
    data object ScanNow : ScannerAction
    data object Cancel : ScannerAction
    /** While scanning: leaves the scan running and shows what it has found so far on Content Extraction. */
    data object ShowResults : ScannerAction
    /** Keeps this copy and marks every other copy in its group for deletion. The group is decided. */
    data class KeepCopy(val fileHash: FileHash, val fileId: Long) : ScannerAction

    /** Back to the default: keep the oldest copy in each group, delete the rest. No group is decided. */
    data object KeepOldest : ScannerAction
    /** Opens the confirmation; nothing moves until [ConfirmTrash]. */
    data object MoveToTrash : ScannerAction
    data object ConfirmTrash : ScannerAction
    data object CancelTrash : ScannerAction
    data object DismissTrashReport : ScannerAction

    /** Clicking a file in the list opens its preview. */
    data class OpenPreview(val fileId: Long) : ScannerAction

    /** ↑ / ↓: the file above / below in the list. */
    data object PreviewPrevious : ScannerAction
    data object PreviewNext : ScannerAction

    /** ← / →: the first / last file of the list. */
    data object PreviewFirst : ScannerAction
    data object PreviewLast : ScannerAction

    /** Esc, the close button or a click outside the preview. */
    data object ClosePreview : ScannerAction

    /** Duplicates tab: a copy's Preview button or name opens its group side by side, the kept copy outlined. */
    data class OpenCompare(val fileHash: FileHash) : ScannerAction

    /** Compare window, ← / →: outlines the copy before / after. Nothing is kept until [CompareKeepFocused]. */
    data object CompareFocusPrevious : ScannerAction
    data object CompareFocusNext : ScannerAction

    /** Compare window, Enter: keeps the outlined copy, which decides the group, and shows the next group. */
    data object CompareKeepFocused : ScannerAction

    /** Compare window, ↑ / ↓: the group above / below in the list. An outline Enter didn't keep is dropped. */
    data object ComparePreviousGroup : ScannerAction
    data object CompareNextGroup : ScannerAction

    /** Esc, the close button or a click outside the compare window. */
    data object CloseCompare : ScannerAction
}

/** One-off things the scanner asks the app to do. */
sealed interface ScannerEffect {
    /** After cancelling a scan. */
    data object ShowDashboard : ScannerEffect
    /** "Show results so far": Content Extraction, with every file. */
    data object ShowResults : ScannerEffect
}
