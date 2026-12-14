package cleaninglady.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class FileChecksTest {
    @Test
    fun checksBelongToOneFolder() {
        val checks = FileChecks()
        checks.update(1) { it + 10 + 11 }
        assertEquals(setOf(10L, 11L), checks.ids(1))
        assertEquals(emptySet(), checks.ids(2))
    }

    @Test
    fun updatingAnotherFolderStartsFromNothing() {
        val checks = FileChecks()
        checks.update(1) { it + 10 }
        checks.update(2) { it + 20 }
        assertEquals(setOf(20L), checks.ids(2))
        assertEquals(emptySet(), checks.ids(1))
    }

    @Test
    fun clearEmptiesTheFolder() {
        val checks = FileChecks()
        checks.update(1) { it + 10 }
        checks.clear(1)
        assertEquals(emptySet(), checks.ids(1))
    }

    @Test
    fun rangeRunsEitherWayAndIncludesBothEnds() {
        val list = listOf(5L, 6L, 7L, 8L, 9L)
        assertEquals(listOf(6L, 7L, 8L), idsBetween(list, 6, 8))
        assertEquals(listOf(6L, 7L, 8L), idsBetween(list, 8, 6))
        assertEquals(listOf(7L), idsBetween(list, 7, 7))
    }

    @Test
    fun rangeWithAnIdOutsideTheListIsEmpty() {
        assertEquals(emptyList(), idsBetween(listOf(1L, 2L), 1, 99))
    }
}
