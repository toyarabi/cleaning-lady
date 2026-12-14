package cleaninglady.core.filesystem

/**
 * Why reaching a file failed, in the app's own words: the platform's exceptions differ (on the JVM
 * NoSuchFileException, AccessDeniedException…), so code outside the adapters asks [fileProblem]
 * instead of looking at exception classes.
 */
enum class FileProblem {
    /** Moved or deleted since it was listed. */
    MISSING,
    PERMISSION_DENIED,
    OTHER,
}

/** What kind of [FileProblem] this failure is. */
expect fun Throwable.fileProblem(): FileProblem
