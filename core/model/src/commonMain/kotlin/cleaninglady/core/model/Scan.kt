package cleaninglady.core.model

/** One scan run of a folder. Times are epoch millis. */
data class Scan(
    val id: Long,
    val folderId: Long,
    val startedAt: Long,
    val finishedAt: Long?,
    val status: ScanStatus,
    val counts: ScanCounts,
)

enum class ScanStatus {
    RUNNING,
    COMPLETED,
    CANCELLED,
    FAILED,

    /** The app quit or crashed mid-scan. The next scan picks up where it stopped (unchanged files are not re-hashed). */
    INTERRUPTED,
}

data class ScanCounts(
    /** Files the walk found so far. */
    val filesFound: Int = 0,
    val bytesFound: Long = 0,
    /** Files read and hashed in this run (new or changed). */
    val filesHashed: Int = 0,
    /** Files skipped because size and modified time match the previous scan. */
    val filesUnchanged: Int = 0,
    val filesNew: Int = 0,
    val filesChanged: Int = 0,
    /** Files that were in the database but not found on disk. Only set when the scan completes. */
    val filesRemoved: Int = 0,
    /** Unreadable files plus folders that could not be listed. */
    val errors: Int = 0,
)
