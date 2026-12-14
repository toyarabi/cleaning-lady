package cleaninglady.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.designsystem.plexMono
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The quick look's magnifier (design: Magnifier Spec): a round lens that follows the pointer over
 * an image or a PDF page. On or off and the zoom live here, not in a view model: M and Esc are
 * read by the screens, the lens is drawn by [QuickLookOverlay]. Off whenever a quick look opens.
 * One per app, made by [cleaninglady.core.designsystem.CleaningLadyTheme] and read with [LocalMagnifier],
 * so the zoom is kept until the app quits.
 */
@Stable
class MagnifierState {

    var on by mutableStateOf(false)
        private set
    var zoom by mutableStateOf(2.5f)
        private set

    /** The quick look shows something to magnify: an image or a PDF (not its text). */
    fun available(quickLook: QuickLook): Boolean = quickLook.content is QuickLookContent.Image || quickLook.content is QuickLookContent.Pdf

    /** M, and the header button. */
    fun toggle(quickLook: QuickLook) {
        if (available(quickLook)) on = !on
    }

    /** The lens is out: the first Esc turns it off, the second closes the quick look. */
    fun active(quickLook: QuickLook): Boolean = on && available(quickLook)

    fun off() {
        on = false
    }

    /** One wheel notch: [steps] > 0 zooms in. */
    fun zoomBy(steps: Int) {
        zoom = (zoom + steps * STEP).coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    companion object {
        const val MIN_ZOOM = 1.5f
        const val MAX_ZOOM = 6f
        private const val STEP = 0.5f
    }
}

/** The app's [MagnifierState]: provided by [cleaninglady.core.designsystem.CleaningLadyTheme]. */
val LocalMagnifier = staticCompositionLocalOf<MagnifierState> { error("CleaningLadyTheme is not applied") }

private val LensSize = 180.dp
private val RingWidth = 4.dp
private val PillOffset = 10.dp
private val PillHeight = 22.dp

/** What the lens can magnify: a rendered image or page, where it lies in the window, and the date marks on it. */
internal class LensTarget(val bitmap: ImageBitmap, val bounds: Rect, val marks: List<DateMark>)

internal class LensRegistry {
    val targets = mutableStateMapOf<Any, LensTarget>()
}

private val LocalLensRegistry = compositionLocalOf<LensRegistry?> { null }

/**
 * Marks this element as magnifiable with [bitmap] ([fit]: the bitmap is drawn centred and fitted
 * inside the element, like `ContentScale.Fit`; otherwise it fills it). [marks]: found dates, where
 * the lens gives way to the click.
 */
@Composable
internal fun Modifier.lensTarget(key: Any, bitmap: ImageBitmap?, marks: List<DateMark> = emptyList(), fit: Boolean = false): Modifier {
    val registry = LocalLensRegistry.current ?: return this
    var bounds by remember { mutableStateOf<Rect?>(null) }
    DisposableEffect(key, bitmap, bounds, marks, fit) {
        val b = bounds
        if (bitmap != null && b != null) {
            registry.targets[key] = LensTarget(bitmap, if (fit) b.fitted(bitmap) else b, marks)
        }
        onDispose { registry.targets.remove(key) }
    }
    return onGloballyPositioned { bounds = it.boundsInWindow() }
}

private fun Rect.fitted(bitmap: ImageBitmap): Rect {
    val scale = min(width / bitmap.width, height / bitmap.height)
    val w = bitmap.width * scale
    val h = bitmap.height * scale
    return Rect(center.x - w / 2, center.y - h / 2, center.x + w / 2, center.y + h / 2)
}

/** The part of the target a date mark covers, in window coordinates. */
private fun LensTarget.markRects(): List<Rect> = marks.map {
    Rect(bounds.left + it.left * bounds.width, bounds.top + it.top * bounds.height, bounds.left + it.right * bounds.width, bounds.top + it.bottom * bounds.height)
}

/**
 * The area the lens works in: [content] with the lens drawn over it. While [enabled] the wheel
 * changes the zoom over a magnifiable element instead of scrolling, and the pointer is a crosshair.
 */
@Composable
internal fun MagnifierStage(enabled: Boolean, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val registry = remember { LensRegistry() }
    val magnifier = LocalMagnifier.current
    val pointer = remember { mutableStateOf<Offset?>(null) }
    val origin = remember { mutableStateOf(Offset.Zero) }
    val stageSize = remember { mutableStateOf(IntSize.Zero) }
    val lensShown = remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalLensRegistry provides registry) {
        Box(
            modifier
                .onGloballyPositioned {
                    origin.value = it.positionInWindow()
                    stageSize.value = it.size
                }
                .then(if (enabled && lensShown.value) Modifier.pointerHoverIcon(PointerIcon.Crosshair) else Modifier)
                .pointerInput(enabled) {
                    if (!enabled) {
                        pointer.value = null
                        return@pointerInput
                    }
                    awaitPointerEventScope {
                        while (true) {
                            // Initial pass: before the PDF list sees the wheel and scrolls.
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull() ?: continue
                            when (event.type) {
                                PointerEventType.Exit -> pointer.value = null
                                PointerEventType.Scroll -> {
                                    pointer.value = change.position
                                    if (lensTargetAt(registry, origin.value, change.position) != null) {
                                        val dy = change.scrollDelta.y
                                        if (dy != 0f) magnifier.zoomBy(if (dy > 0f) 1 else -1)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                                else -> pointer.value = change.position
                            }
                        }
                    }
                },
        ) {
            content()
            LensOverlay(enabled, registry, pointer, origin, stageSize, lensShown)
        }
    }
}

private fun lensTargetAt(registry: LensRegistry, origin: Offset, pointer: Offset): LensTarget? {
    val inWindow = pointer + origin
    return registry.targets.values.firstOrNull { it.bounds.contains(inWindow) }
}

private class Shown(val pointer: Offset, val target: LensTarget, val origin: Offset)

@Composable
private fun BoxScope.LensOverlay(
    enabled: Boolean,
    registry: LensRegistry,
    pointerState: State<Offset?>,
    originState: State<Offset>,
    stageSize: State<IntSize>,
    lensShown: androidx.compose.runtime.MutableState<Boolean>,
) {
    val pointer = pointerState.value
    val origin = originState.value
    val target = if (enabled && pointer != null) lensTargetAt(registry, origin, pointer) else null
    // Over a date mark the lens gives way, so the click lands on the mark.
    val current = if (target != null && pointer != null && target.markRects().none { it.contains(pointer + origin) }) Shown(pointer, target, origin) else null
    androidx.compose.runtime.SideEffect { lensShown.value = current != null }
    // Kept while fading out.
    val last = remember { arrayOfNulls<Shown>(1) }
    if (current != null) last[0] = current
    val alpha by animateFloatAsState(if (current != null) 1f else 0f, tween(120))
    val shown = current ?: last[0]
    if (shown == null || alpha <= 0f) return

    val density = LocalDensity.current
    val d = with(density) { LensSize.toPx() }
    val ring = with(density) { RingWidth.toPx() }
    val zoom = LocalMagnifier.current.zoom
    val x = (shown.pointer.x - d / 2 - ring).roundToInt()
    val y = (shown.pointer.y - d / 2 - ring).roundToInt()
    Box(
        Modifier
            .offset { IntOffset(x, y) }
            .graphicsLayer { this.alpha = alpha }
            .size(LensSize + RingWidth * 2)
            .shadow(10.dp, CircleShape)
            .background(ClColors.Accent, CircleShape)
            .padding(RingWidth)
            .clip(CircleShape)
            .background(ClColors.Background),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = shown.target
            val bounds = t.bounds.translate(-shown.origin)
            val topLeft = center + (bounds.topLeft - shown.pointer) * zoom
            drawImage(
                t.bitmap,
                dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
                dstSize = IntSize((bounds.width * zoom).roundToInt(), (bounds.height * zoom).roundToInt()),
                filterQuality = FilterQuality.High,
            )
            drawCircle(Color.White, radius = size.minDimension / 2 - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
        }
    }
    // The zoom, 10 px under the lens, above it when the stage ends there.
    val pillH = with(density) { PillHeight.toPx() }
    val gap = with(density) { PillOffset.toPx() }
    val below = shown.pointer.y + d / 2 + ring + gap
    val pillY = if (below + pillH > stageSize.value.height) shown.pointer.y - d / 2 - ring - gap - pillH else below
    val pillW = with(density) { 48.dp.toPx() }
    Box(
        Modifier
            .offset { IntOffset((shown.pointer.x - pillW / 2).roundToInt(), pillY.roundToInt()) }
            .graphicsLayer { this.alpha = alpha }
            .width(48.dp)
            .height(PillHeight)
            .clip(RoundedCornerShape(11.dp))
            .background(ClColors.Text),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "${(zoom * 10).roundToInt() / 10f}×".replace(".0×", "×"),
            style = CleaningLadyTheme.typography.captionTiny.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = ClColors.Background,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/**
 * "Magnifier  M" in the quick look header: outlined; on: accent border, tint and text; disabled
 * when there is nothing to magnify ([disabledReason] explains in its tooltip).
 */
@Composable
internal fun MagnifierButton(on: Boolean, enabled: Boolean, disabledReason: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = ClShapes.Segment
    val border = when {
        !enabled -> ClColors.Border
        on -> ClColors.Accent
        hovered -> ClColors.IconMuted
        else -> ClColors.BorderStrong
    }
    val tint = when {
        !enabled -> ClColors.IconMuted.copy(alpha = 0.6f)
        on -> ClColors.Accent
        else -> ClColors.Text
    }
    ClTooltip(if (enabled) "Magnifier (M)" else disabledReason) {
        Row(
            Modifier
                .height(30.dp)
                .clClickable(interaction, cornerRadius = 7.dp, enabled = enabled, onClick = onClick)
                .clip(shape)
                .background(if (on && enabled) ClColors.AccentTint else if (hovered && enabled) ClColors.Background else Color.Transparent)
                .border(1.dp, border, shape)
                .padding(start = 9.dp, end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ClIcons.Search, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
            Text("Magnifier", style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.Medium, color = tint, maxLines = 1)
            Box(
                Modifier
                    .size(width = 18.dp, height = 18.dp)
                    .clip(ClShapes.Small)
                    .background(if (on && enabled) ClColors.Accent.copy(alpha = 0.08f) else ClColors.SurfaceSubtle)
                    .border(1.dp, if (on && enabled) ClColors.AccentDisabled else ClColors.Border, ClShapes.Small),
                contentAlignment = Alignment.Center,
            ) {
                Text("M", style = CleaningLadyTheme.typography.caption.copy(fontSize = 11.sp, fontFamily = plexMono()), color = tint)
            }
        }
    }
}
