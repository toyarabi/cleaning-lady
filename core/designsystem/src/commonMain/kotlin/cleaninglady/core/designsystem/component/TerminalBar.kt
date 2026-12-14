package cleaninglady.core.designsystem.component

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.CleaningLadyTheme

// The terminal look's 60dp dotted bar: the Dashboard's "INITIATE SCAN" and the Folder Scanner's
// progress bar, which turns into "RESCAN" when the scan is over.

private val BarCyan = Color(0xFF96DCEB)
private val BarDot = Color(0xFFC8F5FC)
private val BarEdge = Color(0xFF9FE3EE).copy(alpha = 0.65f)
private val BarEdgeHover = BarDot.copy(alpha = 0.95f)
private val BarGlow = Color(0xFF82D7EB)
private val BarText = Color(0xFFD6F3FA)
private val BarRadius = 10.dp

/** CSS `ease-in-out`. */
private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/**
 * A 60dp bar with rounded corners, a pale cyan dot screen and a cyan halo. [lit]: the brighter
 * fill and dots of a finished scan. [sweeping]: a brighter dotted segment, 40% wide, sweeps across
 * every 1.6s (a scan whose length isn't known). With [onClick] it's a button: brighter fill, a
 * wider halo and a near-white edge on hover. [content] is centred, 16dp apart.
 */
@Composable
fun ClTerminalBar(
    modifier: Modifier = Modifier,
    lit: Boolean = false,
    sweeping: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val hover = hovered && onClick != null
    val shape = RoundedCornerShape(BarRadius)
    val sweep = if (sweeping) {
        rememberInfiniteTransition(label = "bar").animateFloat(
            initialValue = -0.4f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1600, easing = EaseInOut), RepeatMode.Restart),
            label = "sweep",
        )
    } else {
        null
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .halo(hover)
            .then(if (onClick != null) Modifier.clClickable(interaction, cornerRadius = BarRadius, onClick = onClick) else Modifier)
            .dotScreen(
                fill = BarCyan.copy(alpha = if (hover) 0.13f else if (lit) 0.13f else 0.05f),
                dots = BarDot.copy(alpha = if (lit) 0.7f else 0.45f),
                sweep = sweep,
            )
            .border(1.dp, if (hover) BarEdgeHover else BarEdge, shape),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The bar's label: 15sp mono, 0.34em tracking, glowing. */
@Composable
fun ClTerminalBarLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = CleaningLadyTheme.typography.mono.copy(fontSize = 15.sp, letterSpacing = 0.34.em, color = BarText, shadow = ClGlow),
        modifier = modifier,
    )
}

/** A dot screen tile: a dot of [color], [radius] across, centred in a [cell] square. */
private fun dotTile(cell: Float, radius: Float, color: Color): ShaderBrush {
    val side = kotlin.math.ceil(cell).toInt()
    val tile = ImageBitmap(side, side)
    Canvas(tile).drawCircle(Offset(side / 2f, side / 2f), radius, Paint().apply { this.color = color })
    return ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
}

/**
 * `background: [fill]` under `radial-gradient(...) 3px 3px`: a 0.6dp dot every 3dp, in the bar's
 * rounded shape; and, while [sweep] runs, the brighter segment at that place (-0.4 to 1 of the width).
 */
private fun Modifier.dotScreen(fill: Color, dots: Color, sweep: State<Float>?) = drawWithCache {
    val cell = 3.dp.toPx().coerceAtLeast(2f)
    val brush = dotTile(cell, 0.6.dp.toPx(), dots)
    val brightBrush = dotTile(cell, 0.7.dp.toPx(), BarDot.copy(alpha = 0.85f))
    val radius = CornerRadius(BarRadius.toPx())
    val outline = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, radius)) }
    onDrawBehind {
        drawRoundRect(fill, cornerRadius = radius)
        drawRoundRect(brush, cornerRadius = radius)
        val at = sweep?.value ?: return@onDrawBehind
        clipPath(outline) {
            val left = at * size.width
            val segment = Size(size.width * 0.4f, size.height)
            drawRect(BarCyan.copy(alpha = 0.16f), Offset(left, 0f), segment)
            drawRect(brightBrush, Offset(left, 0f), segment)
        }
    }
}

/** `box-shadow: 0 0 26px` in cyan: rings fading outwards from the edge, wider and stronger on [hovered]. */
private fun Modifier.halo(hovered: Boolean) = drawBehind {
    val strength = if (hovered) 0.34f else 0.2f
    val rings = 8
    val reach: Dp = if (hovered) 40.dp else 26.dp
    val step = reach.toPx() / rings
    for (i in 1..rings) {
        val spread = i * step
        val alpha = strength * (1f - i.toFloat() / (rings + 1)) / rings * 2.2f
        drawRoundRect(
            color = BarGlow.copy(alpha = alpha.coerceIn(0f, 1f)),
            topLeft = Offset(-spread, -spread),
            size = Size(size.width + 2 * spread, size.height + 2 * spread),
            cornerRadius = CornerRadius(BarRadius.toPx() + spread),
            style = Stroke(step),
        )
    }
}
