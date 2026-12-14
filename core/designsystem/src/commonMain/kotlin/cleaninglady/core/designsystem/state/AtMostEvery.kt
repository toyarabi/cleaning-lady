package cleaninglady.core.designsystem.state

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transform

/**
 * The newest value at most once per [millis]: the first at once, then after each pause the newest that came
 * meanwhile, so the last one is never lost. For a trigger that fires on every batch a scan saves, where each
 * firing reloads the folder's whole file list.
 */
fun <T> Flow<T>.atMostEvery(millis: Long): Flow<T> = conflate().transform {
    emit(it)
    delay(millis)
}

/** How often a screen reloads its folder while a scan saves batches. */
const val RELOAD_AT_MOST_EVERY_MS = 1_000L
