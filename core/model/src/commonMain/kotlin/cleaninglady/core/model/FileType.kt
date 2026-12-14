package cleaninglady.core.model

/**
 * A file's real format, identified from its first bytes (magic bytes), not its name.
 * [extensions] are the extensions a file of this type may legitimately have.
 */
enum class FileType(val label: String, val extensions: Set<String>) {
    PDF("PDF document", setOf("pdf", "ai")),
    PNG("PNG image", setOf("png")),
    JPEG("JPEG image", setOf("jpg", "jpeg", "jpe", "jfif")),
    GIF("GIF image", setOf("gif")),
    WEBP("WebP image", setOf("webp")),
    TIFF("TIFF image", setOf("tif", "tiff", "dng", "nef", "cr2", "arw")),
    BMP("BMP image", setOf("bmp", "dib")),
    HEIC("HEIC image", setOf("heic", "heif", "avif")),
    MP4("MP4/QuickTime video", setOf("mp4", "m4v", "m4a", "mov", "3gp", "qt")),
    MP3("MP3 audio", setOf("mp3")),
    WAV("WAV audio", setOf("wav")),
    AVI("AVI video", setOf("avi")),

    /** ZIP container: also Office Open XML, OpenDocument, JAR and iWork files. An EPUB is told apart: [EPUB]. */
    ZIP(
        "ZIP archive",
        setOf("zip", "docx", "xlsx", "pptx", "docm", "xlsm", "xlsb", "pptm", "odt", "ods", "odp", "jar", "apk",
            "pages", "numbers", "key", "xps", "kmz"),
    ),

    /** A ZIP whose first entry is `mimetype` saying `application/epub+zip`, as the EPUB standard requires. */
    EPUB("EPUB ebook", setOf("epub")),

    /** A Mobipocket / Kindle book: a Palm database of type `BOOKMOBI` (MOBI, AZW, AZW3). */
    MOBI("Kindle ebook", setOf("mobi", "azw", "azw3", "prc")),

    /** Legacy Microsoft Office container. */
    OLE2("Legacy Office document", setOf("doc", "xls", "ppt", "msg", "vsd", "pub", "msi")),
    RTF("RTF document", setOf("rtf")),
    GZIP("GZIP archive", setOf("gz", "tgz")),
    SEVEN_ZIP("7-Zip archive", setOf("7z")),
    RAR("RAR archive", setOf("rar")),

    /** No magic bytes; looks like text. Never flagged as a mismatch against text extensions. */
    TEXT("Text", emptySet()),
    EMPTY("Empty file", emptySet()),
    UNKNOWN("Unknown", emptySet()),
    ;

    /** True for types identified by a signature, i.e. everything except TEXT, EMPTY and UNKNOWN. */
    val hasSignature: Boolean get() = extensions.isNotEmpty()

    companion object {
        private val signatureExtensions: Set<String> = entries.flatMapTo(HashSet()) { it.extensions }

        /**
         * Whether a file's [extension] disagrees with its [detected] type:
         * - a signature type whose extension isn't one of its own (`photo.pdf` that is a JPEG), or
         * - a text/unknown file wearing a signature type's extension (`report.pdf` that is HTML).
         * Files without an extension and empty files are never flagged.
         */
        fun isMismatch(extension: String, detected: FileType): Boolean = when {
            extension.isEmpty() || detected == EMPTY -> false
            detected.hasSignature -> extension !in detected.extensions
            else -> extension in signatureExtensions
        }
    }
}

/** What a file is, in a word for the lists ("Detected as"): told by its [FileType] and, for containers, its name. */
enum class FileKind(val label: String) {
    DOCUMENT("Document"),
    IMAGE("Image"),
    TEXT("Text"),
    ARCHIVE("Archive"),
    AUDIO("Audio"),
    VIDEO("Video"),
    MEDIA("Media"),
    EMPTY("Empty"),
    UNKNOWN("Unknown"),
}
