package cleaninglady.core.designsystem.state

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class AtMostEveryTest {

    @Test
    fun theFirstComesAtOnceThenTheNewestOncePerPauseAndTheLastIsNeverLost() = runTest {
        val source = MutableSharedFlow<Int>()
        val seen = mutableListOf<Int>()
        val collecting = launch { source.atMostEvery(1_000).collect { seen += it } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(1), seen)

        // A burst within the pause: only its newest comes, when the pause ends.
        for (i in 2..5) source.emit(i)
        advanceTimeBy(999)
        runCurrent()
        assertEquals(listOf(1), seen)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf(1, 5), seen)

        source.emit(6)
        advanceUntilIdle()
        assertEquals(listOf(1, 5, 6), seen)
        collecting.cancel()
    }
}
