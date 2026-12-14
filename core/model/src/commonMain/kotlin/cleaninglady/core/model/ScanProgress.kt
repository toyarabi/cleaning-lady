package cleaninglady.core.model

/** Live state of a scan, published through [BackgroundJob.state]. */
data class ScanProgress(
    val folderId: Long,
    val scanId: Long,
    val folderPath: String,
    val counts: ScanCounts = ScanCounts(),
    /** Relative path of the file being processed, null between files. */
    val currentFile: String? = null,
)
