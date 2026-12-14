package cleaninglady.core.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The first value matching [what]; fails after [timeoutMillis], with the last value of a [StateFlow].
 * Under `runTest` the timeout is virtual: it fires as soon as nothing else is left to run before it,
 * so a value that never comes fails at once instead of after ten real seconds.
 */
suspend fun <T> Flow<T>.await(timeoutMillis: Long = 10_000, what: (T) -> Boolean): T =
    withTimeoutOrNull(timeoutMillis) { first(what) }
        ?: error(if (this is StateFlow<*>) "Timed out, last value: $value" else "Timed out")
