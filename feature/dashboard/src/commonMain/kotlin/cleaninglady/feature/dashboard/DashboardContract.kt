package cleaninglady.feature.dashboard

/**
 * Dashboard screen state. `folder == null` shows "Choose folder" (screen 1),
 * otherwise the folder card with "Needs attention" (screen 1b).
 */
data class DashboardState(
    val folder: SelectedFolder? = null,
    val scanOptions: ScanOptions = ScanOptions(),
    val recentFolders: List<RecentFolder> = emptyList(),
)

data class SelectedFolder(
    val id: Long,
    /** For display: the home folder is shown as `~`. */
    val path: String,
    val scan: ScanInfo,
    /** Only kinds with a count above zero are listed. */
    val attention: List<AttentionItem>,
)

sealed interface ScanInfo {
    data object Never : ScanInfo

    data class Running(val filesFound: Int) : ScanInfo

    /** [fileCount] and [totalBytes] are what the database holds now, not only what this scan found. */
    data class Finished(
        /** Already relative to now, e.g. "yesterday at 14:12". */
        val whenLabel: String,
        val outcome: ScanOutcome,
        val fileCount: Long,
        val totalBytes: Long,
    ) : ScanInfo
}

enum class ScanOutcome {
    COMPLETED,

    /** Cancelled, or the app quit mid-scan. The results cover only part of the folder. */
    STOPPED,
    FAILED,
}

data class ScanOptions(
    val includeSubfolders: Boolean = true,
    val skipHiddenFiles: Boolean = true,
)

data class RecentFolder(
    val id: Long,
    val path: String,
    /** e.g. "Yesterday", "2026-09-18". */
    val lastUsedLabel: String,
)

sealed interface AttentionItem {
    data class Duplicates(val groupCount: Long, val fileCount: Long, val reclaimableBytes: Long) : AttentionItem
    data class ExtensionMismatches(val count: Long, val example: MismatchExample) : AttentionItem
    data class Unreadable(val count: Long, val reason: String) : AttentionItem
}

data class MismatchExample(val fileName: String, val detectedType: String)

sealed interface DashboardAction {
    data object ChooseFolder : DashboardAction

    /** Result of the folder picker opened by [DashboardEffect.PickFolder]. Absolute path. */
    data class FolderPicked(val path: String) : DashboardAction
    data object ChangeFolder : DashboardAction
    data class SelectRecentFolder(val id: Long) : DashboardAction
    data object ScanNow : DashboardAction
    data object ToggleIncludeSubfolders : DashboardAction
    data object ToggleSkipHiddenFiles : DashboardAction
    data class ReviewAttention(val item: AttentionItem) : DashboardAction
}

/** One-off things the dashboard asks the app to do. */
sealed interface DashboardEffect {
    /** Show the native folder picker, then send [DashboardAction.FolderPicked] unless the user cancelled. */
    data object PickFolder : DashboardEffect

    /** Open the Folder Scanner, on its Duplicates tab or with the unreadable files listed if asked. */
    data class ShowScanner(val duplicates: Boolean = false, val unreadable: Boolean = false) : DashboardEffect

    /** Open Content Extraction filtered to the files whose extension doesn't match their content. */
    data object ShowMismatches : DashboardEffect
}
