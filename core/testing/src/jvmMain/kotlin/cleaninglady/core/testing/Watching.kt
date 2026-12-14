package cleaninglady.core.testing

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Collects flows as a screen on display does, until [stop]: a screen's state only runs while something
 * collects it (`WhileOnScreen`), so a test watches it before reading its `value`.
 */
class Watching(dispatcher: CoroutineDispatcher) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    fun watch(flow: Flow<*>) {
        scope.launch { flow.collect {} }
    }

    fun stop() = scope.cancel()
}
