package cleaninglady.feature.extraction

import cleaninglady.core.model.FileKind
import cleaninglady.core.model.FileType

/** The sidebar's "Detected types" groups. */
enum class FileCategory(val label: String) {
    DOCUMENTS("Documents"),
    IMAGES("Images"),
    TEXT("Text"),
    ARCHIVES("Archives"),
    AUDIO_VIDEO("Audio & video"),
    UNKNOWN("Unknown"),
}

/** ZIP containers that are documents rather than archives, when the name says so. */
private val zipDocuments = setOf("docx", "docm", "xlsx", "xlsm", "xlsb", "pptx", "pptm", "odt", "ods", "odp", "pages", "numbers", "key", "xps")

/** A mismatched name says nothing about the content, so its extension is only trusted when it matches. */
private fun trusted(extension: String, mismatch: Boolean) = if (mismatch) "" else extension

internal fun category(type: FileType, extension: String, mismatch: Boolean): FileCategory = when (type) {
    FileType.PDF, FileType.OLE2, FileType.RTF, FileType.EPUB, FileType.MOBI -> FileCategory.DOCUMENTS
    FileType.ZIP -> if (trusted(extension, mismatch) in zipDocuments) FileCategory.DOCUMENTS else FileCategory.ARCHIVES
    FileType.GZIP, FileType.SEVEN_ZIP, FileType.RAR -> FileCategory.ARCHIVES
    FileType.PNG, FileType.JPEG, FileType.GIF, FileType.WEBP, FileType.TIFF, FileType.BMP, FileType.HEIC -> FileCategory.IMAGES
    FileType.MP4, FileType.MP3, FileType.WAV, FileType.AVI -> FileCategory.AUDIO_VIDEO
    FileType.TEXT -> FileCategory.TEXT
    FileType.EMPTY, FileType.UNKNOWN -> FileCategory.UNKNOWN
}

/** The "Detected as" column. */
internal fun kind(type: FileType, extension: String, mismatch: Boolean): FileKind = when (type) {
    FileType.MP4 -> if (trusted(extension, mismatch) == "m4a") FileKind.AUDIO else FileKind.VIDEO
    FileType.MP3, FileType.WAV -> FileKind.AUDIO
    FileType.AVI -> FileKind.VIDEO
    FileType.EMPTY -> FileKind.EMPTY
    else -> when (category(type, extension, mismatch)) {
        FileCategory.DOCUMENTS -> FileKind.DOCUMENT
        FileCategory.IMAGES -> FileKind.IMAGE
        FileCategory.TEXT -> FileKind.TEXT
        FileCategory.ARCHIVES -> FileKind.ARCHIVE
        FileCategory.AUDIO_VIDEO -> FileKind.MEDIA
        FileCategory.UNKNOWN -> FileKind.UNKNOWN
    }
}

internal fun mimeType(type: FileType, extension: String, mismatch: Boolean): String = when (type) {
    FileType.PDF -> "application/pdf"
    FileType.PNG -> "image/png"
    FileType.JPEG -> "image/jpeg"
    FileType.GIF -> "image/gif"
    FileType.WEBP -> "image/webp"
    FileType.TIFF -> "image/tiff"
    FileType.BMP -> "image/bmp"
    FileType.HEIC -> if (trusted(extension, mismatch) == "avif") "image/avif" else "image/heic"
    FileType.MP4 -> when (trusted(extension, mismatch)) {
        "m4a" -> "audio/mp4"
        "mov", "qt" -> "video/quicktime"
        else -> "video/mp4"
    }
    FileType.MP3 -> "audio/mpeg"
    FileType.WAV -> "audio/wav"
    FileType.AVI -> "video/x-msvideo"
    FileType.ZIP -> when (trusted(extension, mismatch)) {
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
        else -> "application/zip"
    }
    FileType.EPUB -> "application/epub+zip"
    FileType.MOBI -> "application/x-mobipocket-ebook"
    FileType.OLE2 -> when (trusted(extension, mismatch)) {
        "doc" -> "application/msword"
        "xls" -> "application/vnd.ms-excel"
        "ppt" -> "application/vnd.ms-powerpoint"
        else -> "application/x-ole-storage"
    }
    FileType.RTF -> "application/rtf"
    FileType.GZIP -> "application/gzip"
    FileType.SEVEN_ZIP -> "application/x-7z-compressed"
    FileType.RAR -> "application/vnd.rar"
    FileType.TEXT -> "text/plain"
    FileType.EMPTY -> "application/x-empty"
    FileType.UNKNOWN -> "application/octet-stream"
}

/** How the scan recognised the type: "Magic bytes · 25 50 44 46 (%PDF)". */
internal fun detectedBy(type: FileType): String = when (type) {
    FileType.PDF -> "Magic bytes · 25 50 44 46 (%PDF)"
    FileType.PNG -> "Magic bytes · 89 50 4E 47 (PNG)"
    FileType.JPEG -> "Magic bytes · FF D8 FF (JPEG)"
    FileType.GIF -> "Magic bytes · 47 49 46 38 (GIF8)"
    FileType.WEBP -> "Magic bytes · RIFF … WEBP"
    FileType.TIFF -> "Magic bytes · 49 49 2A 00 / 4D 4D 00 2A (TIFF)"
    FileType.BMP -> "Magic bytes · 42 4D (BM)"
    FileType.HEIC -> "Magic bytes · ftyp box, HEIF brand"
    FileType.MP4 -> "Magic bytes · ftyp box (MP4/QuickTime)"
    FileType.MP3 -> "Magic bytes · ID3 tag or MPEG frame"
    FileType.WAV -> "Magic bytes · RIFF … WAVE"
    FileType.AVI -> "Magic bytes · RIFF … AVI"
    FileType.ZIP -> "Magic bytes · 50 4B 03 04 (PK)"
    FileType.EPUB -> "Magic bytes · PK, first entry mimetype = application/epub+zip"
    FileType.MOBI -> "Magic bytes · BOOKMOBI at byte 60 (Palm database)"
    FileType.OLE2 -> "Magic bytes · D0 CF 11 E0 (OLE2)"
    FileType.RTF -> "Magic bytes · 7B 5C 72 74 66 ({\\rtf)"
    FileType.GZIP -> "Magic bytes · 1F 8B (gzip)"
    FileType.SEVEN_ZIP -> "Magic bytes · 37 7A BC AF 27 1C (7z)"
    FileType.RAR -> "Magic bytes · 52 61 72 21 (Rar!)"
    FileType.TEXT -> "Content · no signature, reads as text"
    FileType.EMPTY -> "Size · 0 bytes"
    FileType.UNKNOWN -> "No known signature"
}

/**
 * "PDF" or "PDF, PNG, JPEG, text, Office": the types content extraction reads, for the sidebar.
 * The containers Office documents come in (OLE2, ZIP, RTF) are named as what is read from them.
 */
internal fun supportedTypesLabel(types: Set<FileType>): String = types.map {
    when (it) {
        FileType.OLE2, FileType.ZIP, FileType.RTF -> "Office"
        FileType.TEXT -> "text"
        else -> it.name
    }
}.distinct().joinToString()
