package cleaninglady.core.designsystem.component

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.resources.Res
import cleaninglady.core.designsystem.resources.terminal_backdrop
import org.jetbrains.compose.resources.painterResource

// Parts of the terminal look ("— terminal" pages) that the palette, corners and type don't cover.

private val ScanLine = Color(0xFFBEEBF5).copy(alpha = 0.05f)

/**
 * The terminal pages' scan lines (`.cl-screen::before`), drawn over the content: a 1dp line of pale
 * cyan at 5% every 3dp. They don't take input.
 */
fun Modifier.clScanlines(): Modifier = drawWithCache {
    val period = 3.dp.toPx()
    val stop = 1.dp.toPx() / period
    val brush = Brush.verticalGradient(
        0f to ScanLine,
        stop to ScanLine,
        stop to Color.Transparent,
        1f to Color.Transparent,
        startY = 0f,
        endY = period,
        tileMode = TileMode.Repeated,
    )
    onDrawWithContent {
        drawContent()
        drawRect(brush)
    }
}

/**
 * The photo behind the terminal Dashboard and Folder Scanner: the cleaning lady in the locker room,
 * cropped to fill, under the design's 30% light veil. Fills its parent; put the screen on top.
 */
@Composable
fun ClTerminalBackdrop(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        Image(
            painterResource(Res.drawable.terminal_backdrop),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(PhotoVeil))
    }
}

private val PhotoVeil = Color(0xFFF3F2EE).copy(alpha = 0.30f)

/** The list pages' glass over the photo: near-black at 88%, so the photo only just shows. */
private val ScreenGlass = Color(0xFF080D0F).copy(alpha = 0.88f)

/**
 * A screen's background: [ClColors.Background], or in the terminal look the photo of
 * [ClTerminalBackdrop]; [glass] lays the list pages' (Content Extraction, Classification, Cleaning)
 * 88% near-black over it.
 */
@Composable
fun Modifier.clScreenBackground(glass: Boolean = false): Modifier =
    if (!ClColors.isTerminal) {
        background(ClColors.Background)
    } else {
        paint(painterResource(Res.drawable.terminal_backdrop), sizeToIntrinsics = false, contentScale = ContentScale.Crop)
            .background(PhotoVeil)
            .then(if (glass) Modifier.background(ScreenGlass) else Modifier)
    }

private val PulseWash = Color(0xFF9FE3EE)

/** CSS `ease-in-out`. */
private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/**
 * The selected row of a list in the terminal look (`.cl-sel`): a pale cyan wash over its fill that
 * breathes from nothing to 5.5% and back every 1.05s. Put it after the row's background. Nothing in
 * the other looks.
 */
@Composable
fun Modifier.clSelectedPulse(): Modifier {
    if (!ClColors.isTerminal) return this
    val alpha = rememberInfiniteTransition(label = "selected").animateFloat(
        initialValue = 0f,
        targetValue = 0.055f,
        animationSpec = infiniteRepeatable(tween(525, easing = EaseInOut), RepeatMode.Reverse),
        label = "wash",
    )
    // Read while drawing: the pulse redraws the row, it doesn't recompose it.
    return drawBehind { drawRect(PulseWash.copy(alpha = alpha.value)) }
}

/** `.cl-glow`: the soft cyan halo around the terminal Dashboard's big text. */
val ClGlow = Shadow(color = Color(0xFF82D7EB).copy(alpha = 0.5f), offset = Offset.Zero, blurRadius = 14f)

/** 12sp mono, 0.16em tracking: the terminal pages' uppercase tabs and bracketed buttons ("[ CHANGE ]"). */
val TerminalLabel: TextStyle
    @Composable @ReadOnlyComposable get() = CleaningLadyTheme.typography.monoTiny.copy(fontSize = 12.sp, letterSpacing = 0.16.em)
