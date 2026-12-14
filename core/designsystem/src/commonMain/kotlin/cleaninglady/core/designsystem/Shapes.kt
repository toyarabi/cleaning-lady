package cleaninglady.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * [radius] in this palette's look: the terminal pages square every corner, 2dp up to 9, 3dp up to 12
 * (panels, cards), 4dp above (dialogs, hero cards); 2dp and less, and the other looks, keep it.
 */
fun ClPalette.corner(radius: Dp): Dp = when {
    !isTerminal || radius <= 2.dp -> radius
    radius <= 9.dp -> 2.dp
    radius <= 12.dp -> 3.dp
    else -> 4.dp
}

/** [radius] in the current look ([ClPalette.corner]). */
@Composable
@ReadOnlyComposable
fun clCorner(radius: Dp): Dp = LocalClPalette.current.corner(radius)

@Immutable
private class ShapeSet(private val palette: ClPalette) {
    private fun shape(radius: Dp) = RoundedCornerShape(palette.corner(radius))
    val dot = shape(2.dp)
    val swatch = shape(3.dp)
    val small = shape(4.dp)
    val chip = shape(6.dp)
    val segment = shape(7.dp)
    val row = shape(8.dp)
    val iconTile = shape(9.dp)
    val panel = shape(10.dp)
    val card = shape(12.dp)
    val dialog = shape(14.dp)
    val hero = shape(16.dp)
}

private val RoundShapes = ShapeSet(LightPalette)
private val TerminalShapes = ShapeSet(TerminalPalette)

private val current: ShapeSet
    @Composable @ReadOnlyComposable get() = if (LocalClPalette.current.isTerminal) TerminalShapes else RoundShapes

/** The app's corner radii, by what they round; the terminal look squares them ([ClPalette.corner]). */
object ClShapes {
    /** 2dp: a type's 7dp dot, a page in a thumbnail. */
    val Dot: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.dot

    /** 3dp: a filter's 10dp square, a date mark on a preview. */
    val Swatch: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.swatch

    /** 4dp: a key cap, a checkbox, a small framed box. */
    val Small: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.small

    /** 6dp: chips, pills, tooltips, small buttons. */
    val Chip: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.chip

    /** 7dp: a segment of a segmented control, a compact button. */
    val Segment: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.segment

    /** 8dp: list rows, fields, buttons, notes inside a card. */
    val Row: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.row

    /** 9dp: a 36dp icon tile. */
    val IconTile: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.iconTile

    /** 10dp: panels and notes inside a screen, a segmented control's frame. */
    val Panel: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.panel

    /** 12dp: cards, previews, the quick look, dialogs. */
    val Card: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.card

    /** 14dp: a large dialog. */
    val Dialog: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.dialog

    /** 16dp: a hero card. */
    val Hero: RoundedCornerShape @Composable @ReadOnlyComposable get() = current.hero
}
