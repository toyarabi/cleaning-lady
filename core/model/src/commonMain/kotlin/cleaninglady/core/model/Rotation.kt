package cleaninglady.core.model

import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.flow.Flow

/**
 * A page the rotation check flagged: an image, or a scanned page of a PDF, that isn't upright.
 * Turns are clockwise degrees: 90, 180 or 270.
 */
data class PageRotation(
    val fileHash: FileHash,
    /** 1-based page of a PDF; [IMAGE] for an image. */
    val page: Int,
    /** The PDF's page count; null for an image. */
    val pageCount: Int?,
    /** The turn that makes the page upright; null when the check wasn't sure (see [guess]). */
    val suggested: Int?,
    /** The detector's own answer, also when it wasn't sure. */
    val guess: Int,
    /** The detector's confidence (Tesseract's orientation confidence; [SURE] and above counts as sure). */
    val confidence: Double,
) {
    val sure: Boolean get() = suggested != null

    /** A key for one page of one content. */
    val key: String get() = "${fileHash.value}#$page"

    companion object {
        const val IMAGE = 0

        /**
         * Confidence from which a suggestion is trusted. Tested 2026-09-30 on real scans:
         * every answer at 5 or more was right (17 of 17), none below 4 was.
         */
        const val SURE = 5.0

        /** Confidence from which a suggestion is called "very sure" on screen. */
        const val VERY_SURE = 10.0
    }
}

/** A file the rotation check has to look at: an image or a PDF whose content wasn't checked yet. */
data class RotationTarget(val fileId: Long, val fileHash: FileHash, val relPath: String, val type: FileType)

/** Files the rotation check and rotating can handle. */
object Rotatable {
    /**
     * PDFs (pages turned by their rotation flag) and images Java can read and write again. A TIFF
     * only by its extension: camera raw files (DNG, NEF, …) look like TIFFs and must not be rewritten.
     */
    fun supports(type: FileType?, relPath: String): Boolean = when (type) {
        FileType.PDF, FileType.JPEG, FileType.PNG, FileType.BMP -> true
        FileType.TIFF -> extensionOf(relPath.substringAfterLast('/')) in setOf("tif", "tiff")
        else -> false
    }
}

/** Storage port for rotation checks, by content hash (copies share them). Blocking I/O: call off the main thread. */
interface RotationRepository {
    /** Files of [folderId] that [Rotatable] supports and whose content wasn't checked yet, one per hash, by path. */
    fun unchecked(folderId: Long): List<RotationTarget>

    /** Marks [fileHash] as checked and stores the pages the check flagged (none: the file is upright). */
    fun saveCheck(fileHash: FileHash, flagged: List<PageRotation>, now: Long)

    /** Flagged pages of [folderId]'s contents that nobody dismissed, by hash and page; emits on every change. */
    fun observe(folderId: Long): Flow<List<PageRotation>>

    /** "Keep original": [keys] ([PageRotation.key]) stay as they are and aren't listed again. */
    fun dismiss(keys: Collection<String>)

    /** Deletes checks of contents no known file has any more. Returns how many. */
    fun removeOrphans(): Long
}
