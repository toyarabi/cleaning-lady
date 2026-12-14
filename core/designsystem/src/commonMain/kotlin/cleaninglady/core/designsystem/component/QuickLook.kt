package cleaninglady.core.designsystem.component

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.datetime.LocalDate

/**
 * The large preview over a file list ([QuickLookOverlay]): the file itself (a PDF's pages, an
 * image), or its extracted text; on the Classification screen with the found dates marked.
 */
data class QuickLook(
    val name: String,
    /** 1-based place of the document in the list, of [count]. */
    val position: Int,
    val count: Int,
    val content: QuickLookContent,
    /** The document can be shown both as itself and as its text: T switches ([showingText]). */
    val switchable: Boolean = false,
    val showingText: Boolean = true,
)

sealed interface QuickLookContent {
    data object Loading : QuickLookContent

    /** An image: it is shown itself, with [marks] on it: the found dates written on it. */
    class Image(val bitmap: ImageBitmap, val marks: List<DateMark> = emptyList()) : QuickLookContent

    /** A PDF's pages, first page first. */
    data class Pdf(val pages: List<QuickLookPage>) : QuickLookContent

    /** The extracted text as a page, line by line. [truncated]: only its start is shown. */
    data class Page(val lines: List<QuickLookLine>, val truncated: Boolean) : QuickLookContent

    /** No text to show ("No preview available"). */
    data object None : QuickLookContent
}

/**
 * A PDF page: [aspect] is width / height; [bitmap] is null until rendered (the UI asks with
 * the overlay's `onShowPage`). [marks]: the found dates written on it.
 */
data class QuickLookPage(val aspect: Float, val bitmap: ImageBitmap?, val marks: List<DateMark>)

/**
 * A found date where it is written on a page, as fractions of the page's width and height from its
 * top-left corner. [chosen]: it is the document's date.
 */
data class DateMark(val date: LocalDate, val chosen: Boolean, val left: Float, val top: Float, val right: Float, val bottom: Float)

data class QuickLookLine(
    val text: String,
    /** A date found on this line, the document's date when it is one of them; null for a plain line. */
    val date: LocalDate? = null,
    /** [date] is the document's date. */
    val chosen: Boolean = false,
)
