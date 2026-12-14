package cleaninglady.feature.dashboard

/** Sample data from the design spec (`~/Documents/Inbox`), for previews. */
internal object SampleDashboardData {
    val recentFolders = listOf(
        RecentFolder(1, "~/Documents/Inbox", "Yesterday"),
        RecentFolder(2, "~/Downloads/scans", "2026-09-18"),
        RecentFolder(3, "/Volumes/NAS/input", "2026-09-02"),
    )

    val inbox = SelectedFolder(
        id = 1,
        path = "~/Documents/Inbox",
        scan = ScanInfo.Finished("yesterday at 14:12", ScanOutcome.COMPLETED, fileCount = 14, totalBytes = 19_800_000),
        attention = listOf(
            AttentionItem.Duplicates(groupCount = 3, fileCount = 7, reclaimableBytes = 3_682_000),
            AttentionItem.ExtensionMismatches(count = 1, example = MismatchExample("receipt.png", "PDF")),
            AttentionItem.Unreadable(count = 2, reason = "Permission denied in Inbox/private/"),
        ),
    )
}
