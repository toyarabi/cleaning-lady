package cleaninglady.core.designsystem.component

import androidx.compose.ui.graphics.Color
import cleaninglady.core.model.FileType

/** Label and strip colour of a [FileTypeIcon]. */
data class FileTypeBadge(val label: String, val color: Color)

/** The colours of file kinds: a [FileTypeIcon]'s strip, and the file category filters' dots. */
object FileKindColors {
    val Document = Color(0xFFC4302B)
    val Word = Color(0xFF2B5797)
    val Text = Color(0xFF5F5C54)
    val Image = Color(0xFF6B3FA0)
    val Archive = Color(0xFF8A5A00)
    val Media = Color(0xFF1F5FA8)
    val Unknown = Color(0xFF8C887E)
    val Book = Color(0xFF4B5BB8)

    /** The text files filter's dot: darker than [Text] on light, lighter on dark. */
    val TextFilterLight = Color(0xFF3F4550)
    val TextFilterDark = Color(0xFF8A93A3)
}

private val wordExtensions = setOf("docx", "docm", "doc", "odt", "rtf", "pages")

/**
 * The real [type] decides the colour. The label is the file's own extension when it is a valid
 * one for that type ("DOCX" for a ZIP named .docx, "M4A" for an MP4 named .m4a), otherwise the
 * type's short name ("PDF" for receipt.png that is really a PDF).
 */
fun fileTypeBadge(type: FileType, extension: String, mismatch: Boolean): FileTypeBadge {
    val ownExtension = extension.takeIf { !mismatch && it.length in 1..4 }
    val label = when {
        type == FileType.TEXT -> ownExtension?.uppercase() ?: "TXT"
        type == FileType.JPEG -> "JPG"
        ownExtension != null && ownExtension in type.extensions -> ownExtension.uppercase()
        else -> type.shortLabel()
    }
    val color = when (type) {
        FileType.PDF -> FileKindColors.Document
        FileType.OLE2, FileType.RTF -> FileKindColors.Word
        FileType.ZIP -> if (!mismatch && extension in wordExtensions) FileKindColors.Word else FileKindColors.Archive
        FileType.GZIP, FileType.SEVEN_ZIP, FileType.RAR -> FileKindColors.Archive
        FileType.PNG, FileType.JPEG, FileType.GIF, FileType.WEBP, FileType.TIFF, FileType.BMP, FileType.HEIC -> FileKindColors.Image
        FileType.MP4, FileType.MP3, FileType.WAV, FileType.AVI -> FileKindColors.Media
        FileType.EPUB, FileType.MOBI -> FileKindColors.Book
        FileType.TEXT -> FileKindColors.Text
        FileType.EMPTY, FileType.UNKNOWN -> FileKindColors.Unknown
    }
    return FileTypeBadge(label, color)
}

private fun FileType.shortLabel(): String = when (this) {
    FileType.SEVEN_ZIP -> "7Z"
    FileType.GZIP -> "GZ"
    FileType.OLE2 -> "DOC"
    FileType.EMPTY -> "0 B"
    FileType.UNKNOWN -> "BIN"
    else -> name
}
