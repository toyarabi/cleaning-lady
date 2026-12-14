package cleaninglady.core.model

import kotlinx.coroutines.flow.StateFlow

/**
 * A long-running process (scanning now, classification later) that runs on the app's own
 * coroutine scope, independent of any screen. Screens only observe [state] and send commands.
 */
interface BackgroundJob<P> {
    val state: StateFlow<JobState<P>>
    fun cancel()
}

sealed interface JobState<out P> {
    data object Idle : JobState<Nothing>
    data class Running<P>(val progress: P) : JobState<P>
    data class Completed<P>(val result: P) : JobState<P>
    data class Cancelled<P>(val progress: P) : JobState<P>
    data class Failed<P>(val progress: P, val message: String) : JobState<P>
}
