package cleaninglady.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CheckedRowsTest {
    /** Rows "a".."e"; "c" is left out; "b" stands for two copies, files 20 and 21. */
    private val rows = CheckedRows(
        shows = listOf("a", "b", "c", "d", "e"),
        checkable = setOf("a", "b", "d", "e"),
        idsOf = { if (it == "b") setOf(20L, 21L) else setOf(it[0].code.toLong()) },
    )
    private val a = 'a'.code.toLong()
    private val d = 'd'.code.toLong()
    private val e = 'e'.code.toLong()

    private fun CheckAction<String>.on(checked: Set<Long>, selected: String? = null, anchor: String? = null, where: Set<String> = emptySet()) =
        rows.apply(this, selected, anchor) { where }!!.change(checked)

    @Test
    fun aToggleChecksAllCopiesAndUnchecksWhenOneIsChecked() {
        assertEquals(setOf(20L, 21L), CheckAction.Toggle("b").on(emptySet()))
        assertEquals(emptySet(), CheckAction.Toggle("b").on(setOf(21L)))
    }

    @Test
    fun aLeftOutRowCantBeChecked() {
        assertNull(rows.apply(CheckAction.Toggle("c"), null, null) { emptySet() })
    }

    @Test
    fun aRangeRunsFromTheAnchorAndSkipsLeftOutRows() {
        val outcome = rows.apply(CheckAction.Toggle("d", range = true), selected = "e", anchor = "a") { emptySet() }!!
        assertEquals(setOf(a, 20L, 21L, d), outcome.change(emptySet()))
        assertEquals("d", outcome.anchor)
        // Without an anchor it runs from the selected row.
        assertEquals(setOf(d, e), CheckAction.Toggle("d", range = true).on(emptySet(), selected = "e"))
    }

    @Test
    fun allShownChecksTheRestThenUnchecksThemAll() {
        val all = setOf(a, 20L, 21L, d, e)
        assertEquals(all, CheckAction.ToggleAllShown.on(setOf(a)))
        assertEquals(setOf(99L), CheckAction.ToggleAllShown.on(all + 99L))
    }

    @Test
    fun invertFlipsTheShownRowsAndKeepsHiddenChecks() {
        assertEquals(setOf(20L, 21L, e, 99L), CheckAction.Invert.on(setOf(a, d, 99L)))
    }

    @Test
    fun whereReplacesOrAdds() {
        assertEquals(setOf(d), CheckAction.Where("x", add = false).on(setOf(a), where = setOf("d", "c")))
        assertEquals(setOf(a, d), CheckAction.Where("x", add = true).on(setOf(a), where = setOf("d")))
    }

    @Test
    fun extendChecksBothAndMovesOnBackIntoTheChecksUnchecksTheRowLeftBehind() {
        val down = rows.apply(CheckAction.Extend(1), selected = "a", anchor = null) { emptySet() }!!
        assertEquals(setOf(a, 20L, 21L), down.change(emptySet()))
        assertEquals("b", down.select)
        assertEquals(setOf(a), CheckAction.Extend(-1).on(setOf(a, 20L, 21L), selected = "b"))
        // At the end of the list nothing moves.
        assertNull(rows.apply(CheckAction.Extend(1), selected = "e", anchor = null) { emptySet() })
    }

    @Test
    fun clearEmptiesEverything() {
        assertEquals(emptySet(), CheckAction.Clear.on(setOf(a, 99L)))
    }
}
