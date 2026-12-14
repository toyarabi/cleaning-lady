package cleaninglady.core.designsystem.component

import cleaninglady.core.designsystem.clCorner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme

/** White card with a 1dp border. Radius 12 for lists, 16 for hero cards. */
@Composable
fun Modifier.clCard(radius: Dp = 12.dp): Modifier {
    val shape = RoundedCornerShape(clCorner(radius))
    return clip(shape).background(ClColors.Surface).border(1.dp, ClColors.Border, shape)
}

/** A side panel's card: [clCard] with 14dp padding, its parts 12dp apart. */
@Composable
fun SideCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

/** A full-width 1dp line between parts of a panel or a list. */
@Composable
fun ClDivider(modifier: Modifier = Modifier, color: Color = ClColors.Border) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

// 1dp lines along one edge, drawn half a dp in so they are crisp and inside the element.

/** A 1dp [color] line along the top edge. */
fun Modifier.topLine(color: Color): Modifier = drawBehind {
    val y = 0.5.dp.toPx()
    drawLine(color, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
}

/** A 1dp [color] line along the bottom edge. */
fun Modifier.bottomLine(color: Color): Modifier = drawBehind {
    val y = size.height - 0.5.dp.toPx()
    drawLine(color, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
}

/** A 1dp [color] line along the start (left) edge. */
fun Modifier.startLine(color: Color): Modifier = drawBehind {
    val x = 0.5.dp.toPx()
    drawLine(color, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
}

/** A 1dp [color] line along the end (right) edge. */
fun Modifier.endLine(color: Color): Modifier = drawBehind {
    val x = size.width - 0.5.dp.toPx()
    drawLine(color, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
}

/** Uppercase section header ("SCAN OPTIONS"). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = CleaningLadyTheme.typography.sectionLabel, color = ClColors.TextSecondary, modifier = modifier)
}

/** A [SectionLabel] above a bordered card holding list rows. */
@Composable
fun LabeledListCard(label: String, modifier: Modifier = Modifier, rows: @Composable ColumnScope.() -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(label)
        Column(Modifier.clCard().padding(vertical = 4.dp), content = rows)
    }
}

/** Small filled tag ("Current"). Radius 6. File rows use [TagPadding.Row]. */
@Composable
fun Tag(
    text: String,
    background: Color,
    color: Color,
    modifier: Modifier = Modifier,
    padding: PaddingValues = TagPadding.Default,
) {
    Text(
        text = text,
        style = CleaningLadyTheme.typography.pill,
        color = color,
        modifier = modifier
            .clip(ClShapes.Chip)
            .background(background)
            .padding(padding),
    )
}

object TagPadding {
    val Default = PaddingValues(horizontal = 7.dp, vertical = 2.dp)

    /** "New", "Duplicate", "Oldest" in file rows. */
    val Row = PaddingValues(horizontal = 8.dp, vertical = 3.dp)
}
