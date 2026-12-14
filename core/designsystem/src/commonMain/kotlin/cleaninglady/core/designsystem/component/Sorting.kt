package cleaninglady.core.designsystem.component

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import cleaninglady.core.designsystem.ClColors

/** A table sorted by [column], ascending or [descending]. No sort at all is a null `Sort`. */
data class Sort<C>(val column: C, val descending: Boolean = false)

/** What a click on [column]'s header does: sorts by it ascending, then descending, then back to the table's own order. */
fun <C> Sort<C>?.clicked(column: C): Sort<C>? = when {
    this == null || this.column != column -> Sort(column)
    !descending -> Sort(column, descending = true)
    else -> null
}

/** A column header that sorts the table when clicked; [sort] is the table's current sort. */
@Composable
fun <C> SortHeader(
    label: String,
    column: C,
    sort: Sort<C>?,
    style: TextStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false,
) {
    val active = sort?.takeIf { it.column == column }
    Row(
        modifier
            .clClickable(remember { MutableInteractionSource() }, onClick = onClick)
            .semantics { stateDescription = active?.let { if (it.descending) "Sorted descending" else "Sorted ascending" } ?: "Not sorted" },
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (active != null) {
            Text(if (active.descending) " ↓" else " ↑", style = style.copy(color = ClColors.Accent))
        }
    }
}
