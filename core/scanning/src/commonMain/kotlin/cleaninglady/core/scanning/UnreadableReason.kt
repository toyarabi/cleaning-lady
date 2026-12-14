package cleaninglady.core.scanning

import cleaninglady.core.model.ScannedFile

/**
 * Why a folder's unreadable files couldn't be read, in a few words: the most common error, plus
 * the subfolder when all files with it share one. Paths start with [folderName]:
 * "Permission denied in Inbox/private/".
 */
fun unreadableReason(unreadable: List<ScannedFile>, folderName: String): String =
    unreadableReasonOf(unreadable.map { "$folderName/${it.relPath}" to (it.error ?: "Could not read") })

/** [files] are (relative path, error) pairs. */
internal fun unreadableReasonOf(files: List<Pair<String, String>>): String {
    val (error, withError) = files.groupBy({ it.second }, { it.first }).maxByOrNull { it.value.size } ?: return "Could not read"
    val folders = withError.map { it.substringBeforeLast('/', missingDelimiterValue = "") }.distinct()
    val folder = folders.singleOrNull()?.takeIf { it.isNotEmpty() }
    return if (folder != null) "$error in $folder/" else error
}
