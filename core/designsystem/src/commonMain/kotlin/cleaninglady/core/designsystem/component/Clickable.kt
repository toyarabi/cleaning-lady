package cleaninglady.core.designsystem.component

import cleaninglady.core.designsystem.corner
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.LocalClPalette
import kotlinx.coroutines.launch

/**
 * Clickable without ripple: hand cursor, and a 2dp accent focus ring 2dp outside the bounds
 * (the design's `:focus-visible` outline). Hover styling is up to the caller via [interactionSource].
 * Pass [focusRing] = false where the ring would be clipped (e.g. full-height top bar tabs) and show
 * focus some other way. Disabled: no hand cursor, and neither clickable nor focusable.
 * [selected] set: one of a set (a row, a tab, a filter), and a screen reader says whether it is the one.
 */
fun Modifier.clClickable(
    interactionSource: MutableInteractionSource,
    cornerRadius: Dp = 0.dp,
    enabled: Boolean = true,
    role: Role = Role.Button,
    focusRing: Boolean = true,
    selected: Boolean? = null,
    onClick: () -> Unit,
): Modifier {
    val indication = if (focusRing) FocusRing(cornerRadius) else null
    return this
        .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
        .then(
            if (selected != null) {
                Modifier.selectable(selected, interactionSource, indication, enabled, role, onClick)
            } else {
                Modifier.clickable(interactionSource, indication, enabled, role = role, onClick = onClick)
            },
        )
}

/**
 * [clClickable] for a checkbox or a switch: a screen reader hears [role] and its [state] (on, off,
 * some: [ToggleableState.Indeterminate]).
 */
fun Modifier.clToggleable(
    state: ToggleableState,
    interactionSource: MutableInteractionSource,
    cornerRadius: Dp = 0.dp,
    enabled: Boolean = true,
    role: Role = Role.Checkbox,
    focusRing: Boolean = true,
    onClick: () -> Unit,
): Modifier = this
    .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
    .triStateToggleable(state, interactionSource, if (focusRing) FocusRing(cornerRadius) else null, enabled, role, onClick)

/** The focus ring as an indication: drawn while the element has the keyboard focus. */
private data class FocusRing(val cornerRadius: Dp) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = FocusRingNode(interactionSource, cornerRadius)
}

private class FocusRingNode(
    private val interactionSource: InteractionSource,
    private val cornerRadius: Dp,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var focused = false

    override fun onAttach() {
        coroutineScope.launch {
            val focuses = mutableListOf<FocusInteraction.Focus>()
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> focuses += interaction
                    is FocusInteraction.Unfocus -> focuses -= interaction.focus
                }
                val now = focuses.isNotEmpty()
                if (now != focused) {
                    focused = now
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!focused) return
        val inset = 3.dp.toPx() // 2dp offset + half the stroke
        drawRoundRect(
            color = currentValueOf(LocalClPalette).accent,
            topLeft = Offset(-inset, -inset),
            size = Size(size.width + 2 * inset, size.height + 2 * inset),
            cornerRadius = CornerRadius(currentValueOf(LocalClPalette).corner(cornerRadius).toPx() + inset),
            style = Stroke(2.dp.toPx()),
        )
    }
}
