package cleaninglady.core.model

/** What the user does to the checks of a list whose rows are keyed by [K]: the same on Content Extraction and Classification. */
sealed interface CheckAction<out K> {
    /** A row's checkbox; with [range] (Shift) it checks from the last toggled row to this one. */
    data class Toggle<K>(val key: K, val range: Boolean = false) : CheckAction<K>

    /** X: checks or unchecks the selected row. */
    data object ToggleSelected : CheckAction<Nothing>

    /** Shift+↑ / ↓: checks the selected row and the next one, and moves on. */
    data class Extend(val by: Int) : CheckAction<Nothing>

    /** The header checkbox and ⌘A: checks every row the filter shows; when all are checked, unchecks them. */
    data object ToggleAllShown : CheckAction<Nothing>

    /** "Invert": checked rows the filter shows become unchecked and the other way round. */
    data object Invert : CheckAction<Nothing>

    /** Esc and "Clear": unchecks everything, also what the filter hides. */
    data object Clear : CheckAction<Nothing>

    /** A "Select…" entry: [add] (Shift) keeps what is checked, otherwise only these rows end up checked. */
    data class Where(val ruleId: String, val add: Boolean) : CheckAction<Nothing>
}

/**
 * What a [CheckAction] does to the checked file ids ([FileChecks]) of a list: [change] them, and with
 * a toggle or a Shift+arrow, the new [anchor] for the next Shift-click and the row to [select].
 */
class CheckOutcome<K>(val change: (Set<Long>) -> Set<Long>, val anchor: K? = null, val select: K? = null)

/**
 * The rows a list [shows], in order, keyed by [K]: a file id, or a content hash standing for all its
 * copies. The checks are file ids: [idsOf] gives a row's, and a row is checked when one of them is.
 * Rows outside [checkable] (left out) are never checked. Every change works on the checks as they are
 * when it is applied, so two quick clicks don't act on a stale state.
 */
class CheckedRows<K>(
    private val shows: List<K>,
    private val checkable: Set<K>,
    private val idsOf: (K) -> Set<Long>,
) {
    private fun Set<Long>.has(row: K) = idsOf(row).any { it in this }

    private fun idsOfAll(rows: Iterable<K>): Set<Long> = rows.flatMapTo(HashSet(), idsOf)

    /**
     * What [action] does, with [selected] the row the detail panel shows, [anchor] the last toggled
     * row and [where] the rows a "Select…" entry picks; null when it does nothing.
     */
    fun apply(action: CheckAction<K>, selected: K?, anchor: K?, where: (ruleId: String) -> Set<K>): CheckOutcome<K>? {
        val open = shows.filter { it in checkable }
        return when (action) {
            is CheckAction.Toggle -> toggle(action.key, action.range, selected, anchor)
            CheckAction.ToggleSelected -> selected?.let { toggle(it, range = false, selected, anchor) }
            is CheckAction.Extend -> selected?.let { extend(it, action.by) }
            CheckAction.ToggleAllShown -> {
                val ids = idsOfAll(open)
                CheckOutcome({ checked -> if (open.all { checked.has(it) }) checked - ids else checked + ids })
            }
            CheckAction.Invert -> CheckOutcome({ checked ->
                val (on, off) = open.partition { checked.has(it) }
                checked - idsOfAll(on) + idsOfAll(off)
            })
            CheckAction.Clear -> CheckOutcome({ emptySet() })
            is CheckAction.Where -> {
                val ids = idsOfAll(where(action.ruleId).filter { it in checkable })
                CheckOutcome({ checked -> if (action.add) checked + ids else ids })
            }
        }
    }

    /** Checks or unchecks [key]; with [range] checks everything from the last toggled row to it. */
    private fun toggle(key: K, range: Boolean, selected: K?, anchor: K?): CheckOutcome<K>? {
        if (key !in checkable) return null
        if (range) {
            val span = idsOfAll(idsBetween(shows, anchor ?: selected ?: key, key).filter { it in checkable })
            return CheckOutcome({ checked -> checked + span }, anchor = key)
        }
        val ids = idsOf(key)
        return CheckOutcome({ checked -> if (checked.has(key)) checked - ids else checked + ids }, anchor = key)
    }

    /**
     * Checks [selected] and the row [by] rows on, which becomes the selected one. Moving onto a row that
     * is already checked (back into the selection) unchecks the row left behind.
     */
    private fun extend(selected: K, by: Int): CheckOutcome<K>? {
        val current = shows.indexOf(selected)
        if (current < 0) return null
        val next = shows[(current + by).coerceIn(0, shows.lastIndex)]
        if (next == selected) return null
        val change = { checked: Set<Long> ->
            if (checked.has(next) && checked.has(selected)) checked - idsOf(selected)
            else checked + idsOfAll(listOf(selected, next).filter { it in checkable })
        }
        return CheckOutcome(change, anchor = next, select = next)
    }
}
