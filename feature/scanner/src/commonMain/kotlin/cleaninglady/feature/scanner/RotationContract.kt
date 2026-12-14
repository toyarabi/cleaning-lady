package cleaninglady.feature.scanner

import cleaninglady.core.model.value.FileHash
import androidx.compose.ui.graphics.ImageBitmap
import cleaninglady.core.model.FileType

/**
 * The Folder Scanner's Rotation tab: pages the rotation check flagged in the selected folder, the
 * turn each one gets, and rotating the files on disk. Turns chosen here, "Keep original" and
 * "Checked" live in the view model until the files are rotated.
 */
data class RotationState(
    val status: RotationStatus = RotationStatus.Ready,
    /** "Rotated" (the check was sure) first, then "Not sure". Empty ones are left out. */
    val sections: List<RotationSection> = emptyList(),
    /** The selected page's key ([RotationPage.key]); the first page when none was picked. */
    val selectedKey: String? = null,
    /** "Larger preview": the side panel's wider preview. */
    val largePreview: Boolean = false,
    /** Space or "Full size": the selected page over the whole screen. */
    val fullSize: Boolean = false,
    /** Small pictures of the listed pages as they are now, by [RotationPage.key]; missing until loaded. */
    val thumbnails: Map<String, ImageBitmap> = emptyMap(),
    /** The side panel's picture of the selected page, when loaded. */
    val preview: PagePicture? = null,
    /** "Rotate N files" was clicked; waiting for the user to confirm. */
    val confirm: RotationConfirmation? = null,
    /** Files are being rotated: how many. */
    val applying: Int? = null,
    /** What the last "Rotate" did, shown until dismissed or another folder is chosen. */
    val report: RotationReport? = null,
    /** Shown instead of "No rotated pages found" text, e.g. after "Dismiss all". */
    val message: String? = null,
) {
    val pages: List<RotationPage> get() = sections.flatMap { s -> s.files.flatMap { it.pages } }
    val selected: RotationPage? get() = pages.let { all -> all.find { it.key == selectedKey } ?: all.firstOrNull() }
    val selectedFile: RotationFile? get() = selected?.let { p -> sections.flatMap { it.files }.find { it.fileHash == p.fileHash } }

    /** Pages that will be turned: a turn other than none, not marked "Keep original". */
    val toTurn: List<RotationPage> get() = pages.filter { it.turn != 0 && !it.looksRight }

    /** Files that will be rotated, copies included. */
    val filesToRotate: Int get() = toTurn.map { it.fileHash }.distinct().sumOf { sha -> sections.flatMap { it.files }.first { it.fileHash == sha }.copies.size }

    /** The tab's count: listed pages not marked "Keep original". */
    val openCount: Int get() = pages.count { !it.looksRight }
}

sealed interface RotationStatus {
    /** Tesseract isn't installed (or has no orientation data): nothing is checked. */
    data object NoDetector : RotationStatus

    /** The folder's "Check page rotation" option is off. */
    data object CheckOff : RotationStatus

    /** The pages are being checked: [done] of [total] files; the list fills in as it goes. */
    data class Checking(val done: Int, val total: Int) : RotationStatus

    data object Ready : RotationStatus
}

data class RotationSection(
    /** The check was sure about these pages' turn. */
    val sure: Boolean,
    val files: List<RotationFile>,
) {
    val pageCount: Int get() = files.sumOf { it.pages.size }
}

/** One content of the folder with flagged pages; [copies] are the files that hold it, first by path. */
data class RotationFile(
    val fileHash: FileHash,
    val type: FileType,
    val copies: List<RotationCopy>,
    /** A PDF's page count; null for an image. */
    val pageCount: Int?,
    val pages: List<RotationPage>,
) {
    val name: String get() = copies.first().name
    val extension: String get() = copies.first().extension
    val isImage: Boolean get() = pageCount == null
}

data class RotationCopy(
    val fileId: Long,
    val name: String,
    /** Relative to the folder, `/`-separated. */
    val relPath: String,
    /** Folder name plus the file's subfolder: "Inbox/bank/". */
    val folder: String,
    val extension: String,
)

data class RotationPage(
    val fileHash: FileHash,
    /** 1-based page of a PDF; 0 for an image. */
    val page: Int,
    val pageCount: Int?,
    /** The check's turn (clockwise degrees); null when it wasn't sure. */
    val suggested: Int?,
    /** Tesseract's orientation confidence. */
    val confidence: Double,
    /** The turn it gets: 0, 90, 180 or 270, the suggestion unless the user turned it. 0 while [looksRight]. */
    val turn: Int,
    /** The user turned it to something other than the suggestion. */
    val changed: Boolean,
    /** "Keep original": left as it is in the file, whatever turn was chosen. */
    val looksRight: Boolean,
    /** "Correct" or Enter: the user agreed with its turn. */
    val checked: Boolean,
) {
    val key: String get() = "${fileHash.value}#$page"
    val sure: Boolean get() = suggested != null
}

class PagePicture(val key: String, val bitmap: ImageBitmap)

data class RotationConfirmation(val lines: List<RotationConfirmLine>)

/** A file in the confirmation: its name and what happens to it. */
data class RotationConfirmLine(val name: String, val what: String)

data class RotationReport(
    val rotated: Int,
    /** Originals (of images and PDFs) now in the Trash. */
    val trashed: Int,
    /** "Inbox/scan.jpg — Changed since the scan". */
    val problems: List<String>,
    /** Set when nothing was attempted, e.g. a scan was running. */
    val note: String? = null,
)

sealed interface RotationAction {
    data class Select(val key: String) : RotationAction

    /** ↑ / ↓. */
    data object SelectPrevious : RotationAction
    data object SelectNext : RotationAction

    /** ← / → / 180°: turns the page by [degrees] more (clockwise), from what it gets now. */
    data class Turn(val key: String, val degrees: Int) : RotationAction

    /** ← / → on the selected page. */
    data class TurnSelected(val degrees: Int) : RotationAction

    /** "Keep original" (true): the page isn't rotated, its turn is dropped; and its Undo (false). */
    data class LooksRight(val key: String, val value: Boolean) : RotationAction

    /** Enter: marks the selected page "Checked" (its turn is right) and moves to the next one. */
    data object Accept : RotationAction

    /** The row's "Correct" button: as [Accept], for page [key]. */
    data class AcceptPage(val key: String) : RotationAction

    /** "Larger preview" / "Smaller preview". */
    data object ToggleLargePreview : RotationAction

    /** Space or "Full size" opens the full-size view, Space closes it again. */
    data object ToggleFullSize : RotationAction

    /** Esc, the close button or a click beside the page. */
    data object CloseFullSize : RotationAction

    /** "Dismiss all": every listed page stays as it is and isn't listed again. Nothing changes on disk. */
    data object DismissAll : RotationAction

    /** Opens the confirmation; nothing changes until [ConfirmRotate]. */
    data object Rotate : RotationAction
    data object ConfirmRotate : RotationAction
    data object CancelRotate : RotationAction
    data object DismissReport : RotationAction

    /** "Turn on and rescan" when the folder's check is off. */
    data object TurnOnCheck : RotationAction
}
