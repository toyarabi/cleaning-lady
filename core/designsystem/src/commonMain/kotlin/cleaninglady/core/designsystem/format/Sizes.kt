package cleaninglady.core.designsystem.format

/** Decimal units, as in the design: "412 KB", "3.7 MB", "1.2 GB". */
fun formatSize(bytes: Long): String {
    if (bytes < 1_000_000) return "${(bytes + 500) / 1000} KB"
    if (bytes < 1_000_000_000) return tenths(bytes, 100_000) + " MB"
    return tenths(bytes, 100_000_000) + " GB"
}

private fun tenths(bytes: Long, tenth: Long): String {
    val t = (bytes + tenth / 2) / tenth
    return "${t / 10}.${t % 10}"
}

/** "1 file", "3 files". */
fun plural(count: Long, one: String, many: String) = "$count ${if (count == 1L) one else many}"
