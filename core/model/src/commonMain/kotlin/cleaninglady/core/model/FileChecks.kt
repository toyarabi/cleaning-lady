package cleaninglady.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The files the user checked on Content Extraction and Classification, by [ScannedFile.id]. One
 * set for both screens; it belongs to one folder and is empty for any other, so opening another
 * folder starts clean. Kept in memory only: relaunching clears it. App-scoped, like [FolderSelection].
 */
class FileChecks {
    private val state = MutableStateFlow(Checked(folderId = null, ids = emptySet()))

    /** The checked file ids of [folderId]; emits on every change. */
    fun observe(folderId: Long): Flow<Set<Long>> = state.map { it.of(folderId) }.distinctUntilChanged()

    fun ids(folderId: Long): Set<Long> = state.value.of(folderId)

    /** Replaces [folderId]'s checked ids with what [change] makes of the current ones. */
    fun update(folderId: Long, change: (Set<Long>) -> Set<Long>) {
        state.value = Checked(folderId, change(state.value.of(folderId)))
    }

    fun clear(folderId: Long) = update(folderId) { emptySet() }

    private data class Checked(val folderId: Long?, val ids: Set<Long>) {
        fun of(folder: Long): Set<Long> = if (folderId == folder) ids else emptySet()
    }
}

/**
 * The items from [from] to [to] in [ordered] (the order the list shows), both included, whichever
 * comes first. Empty when either is not in the list.
 */
fun <T> idsBetween(ordered: List<T>, from: T, to: T): List<T> {
    val a = ordered.indexOf(from)
    val b = ordered.indexOf(to)
    if (a < 0 || b < 0) return emptyList()
    return ordered.subList(minOf(a, b), maxOf(a, b) + 1)
}
