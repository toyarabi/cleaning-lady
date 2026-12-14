package cleaninglady.core.designsystem.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.clCorner

/**
 * 12dp spinning ring (grey, accent top segment, 0.9s per turn) shown next to "Folder Scanner"
 * while a scan runs. Deliberately not a dot: a dot reads as "active page".
 */
@Composable
fun ScanSpinner(modifier: Modifier = Modifier) {
    ClTooltip("Scan in progress", modifier) { Spinner() }
}

/** 12dp spinning ring: grey, with an accent top segment, one turn per [periodMillis]. */
@Composable
fun Spinner(modifier: Modifier = Modifier, periodMillis: Int = 900) {
    val rotation by rememberInfiniteTransition(label = "spinner").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(periodMillis, easing = LinearEasing)),
        label = "rotation",
    )
    val track = ClColors.BorderStrong
    val head = ClColors.Accent
    Canvas(modifier.size(12.dp)) {
        val stroke = 2.dp.toPx()
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(stroke / 2, stroke / 2)
        drawArc(track, 0f, 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke))
        // A CSS border-top on a circle: the quarter centred on the top.
        drawArc(head, rotation - 135f, 90f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke))
    }
}

/** 6dp progress bar. [fraction] null: indeterminate, a 40% segment sweeping across every 1.6s. */
@Composable
fun ClProgressBar(fraction: Float?, modifier: Modifier = Modifier, color: Color = ClColors.AccentFill) {
    val sweep by rememberInfiniteTransition(label = "progress").animateFloat(
        initialValue = -0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "sweep",
    )
    val track = ClColors.Border
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        if (fraction != null) {
            drawRoundRect(color, size = Size(size.width * fraction.coerceIn(0f, 1f), size.height), cornerRadius = radius)
        } else {
            clipRect {
                drawRoundRect(color, topLeft = Offset(size.width * sweep, 0f), size = Size(size.width * 0.4f, size.height), cornerRadius = radius)
            }
        }
    }
}

/**
 * 84dp ring, clockwise from the top: [done] (0–1) in the accent, then up to [pending] (0–1, from the start, so at
 * least [done]) in a dim accent: files queued. [percent] and [count] in the middle; [description] is what a screen
 * reader says.
 */
@Composable
fun ProgressRing(done: Float, pending: Float, percent: String, count: String, description: String, modifier: Modifier = Modifier) {
    val doneShown by animateFloatAsState(done.coerceIn(0f, 1f), tween(400), label = "ringDone")
    val track = ClColors.Border
    val pendingColor = ClColors.AccentDisabled
    val doneColor = ClColors.AccentFill
    val typography = CleaningLadyTheme.typography
    Box(modifier.size(84.dp).clearAndSetSemantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(84.dp)) {
            val stroke = 7.dp.toPx()
            val radius = 32.dp.toPx()
            val topLeft = Offset(center.x - radius, center.y - radius)
            val arcSize = Size(radius * 2, radius * 2)
            fun arc(color: Color, fraction: Float) {
                // A zero-length arc with round caps would still draw a dot.
                if (fraction > 0f) drawArc(color, -90f, 360f * fraction, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            drawArc(track, 0f, 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke))
            arc(pendingColor, pending.coerceIn(0f, 1f))
            arc(doneColor, doneShown)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(percent, style = typography.titleLarge.copy(fontFeatureSettings = "tnum"), color = ClColors.AccentDark)
            Text(count, style = typography.captionTiny.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"), color = ClColors.TextSecondary)
        }
    }
}

/**
 * A table row's work in progress ("Extracting"): a [ClButtonSize.Mini] pill with the spinner, an accent outline
 * and a soft light band sweeping across it every 1.3s, so the row reads as busy at a glance.
 */
@Composable
fun RunningPill(label: String, modifier: Modifier = Modifier) {
    val sweep by rememberInfiniteTransition(label = "pill").animateFloat(
        initialValue = -0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "sweep",
    )
    val shape = RoundedCornerShape(clCorner(ClButtonSize.Mini.radius))
    val band = ClColors.AccentFill
    Row(
        modifier
            .height(ClButtonSize.Mini.height)
            .clip(shape)
            .background(ClColors.AccentTint)
            .drawWithContent {
                val width = size.width * 0.4f
                val left = size.width * sweep
                drawRect(
                    Brush.horizontalGradient(listOf(band.copy(alpha = 0f), band.copy(alpha = 0.2f), band.copy(alpha = 0f)), startX = left, endX = left + width),
                    topLeft = Offset(left, 0f),
                    size = Size(width, size.height),
                )
                drawContent()
            }
            .border(1.dp, ClColors.AccentLine, shape)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spinner(periodMillis = 800)
        Text(label, style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.Medium, color = ClColors.AccentDark, maxLines = 1)
    }
}
