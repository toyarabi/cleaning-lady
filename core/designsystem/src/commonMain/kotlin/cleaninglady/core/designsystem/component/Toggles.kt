package cleaninglady.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme

/**
 * 40×24 on/off switch: accent track when [checked], grey when not, the lighter border grey when
 * disabled. [label] names it for screen readers.
 */
@Composable
fun ClSwitch(checked: Boolean, onToggle: () -> Unit, label: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val track by animateColorAsState(
        when {
            !enabled -> ClColors.Border
            // The terminal look's fill is pale, so its on track is the darker accent line under a light knob.
            checked && ClColors.isTerminal -> if (hovered) ClColors.Accent.copy(alpha = 0.55f) else ClColors.AccentLine
            checked && hovered -> ClColors.AccentFillHover
            checked -> ClColors.AccentFill
            hovered -> ClColors.SwitchOffHover
            else -> ClColors.BorderStrong
        },
        tween(150),
    )
    val knobX by animateDpAsState(if (checked && enabled) 16.dp else 0.dp, tween(150))
    val shape = ClShapes.Card
    Box(
        modifier
            .size(40.dp, 24.dp)
            .semantics { contentDescription = label }
            .clToggleable(ToggleableState(checked && enabled), interaction, cornerRadius = 12.dp, enabled = enabled, role = Role.Switch, onClick = onToggle)
            .clip(shape)
            .background(track)
            .padding(2.dp),
    ) {
        Box(
            Modifier
                .offset(x = knobX)
                .size(20.dp)
                .shadow(1.dp, ClShapes.Panel)
                .background(if (ClColors.isDark) ClColors.Text else ClColors.Surface, ClShapes.Panel),
        )
    }
}

/** One choice of a [ClSegmentedControl]: [label] with a grey [detail] line below. */
data class Segment<T>(val value: T, val label: String, val detail: String? = null)

/**
 * Choices side by side in a grey 10dp-radius frame; the selected one is a white raised card.
 * Equal widths, together at most [maxWidth].
 */
@Composable
fun <T> ClSegmentedControl(
    segments: List<Segment<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxWidth: Dp = 420.dp,
) {
    val frame = ClShapes.Panel
    Row(
        modifier
            .widthIn(max = maxWidth)
            .height(IntrinsicSize.Min)
            .clip(frame)
            .background(ClColors.Background)
            .border(1.dp, ClColors.BorderStrong, frame)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        for (segment in segments) {
            SegmentButton(segment, segment.value == selected, enabled, { onSelect(segment.value) }, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun <T> SegmentButton(segment: Segment<T>, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = ClShapes.Segment
    Column(
        modifier
            .clClickable(interaction, cornerRadius = 7.dp, enabled = enabled, role = Role.RadioButton, selected = selected, onClick = onClick)
            .then(if (selected) Modifier.shadow(1.dp, shape) else Modifier)
            .clip(shape)
            .background(
                when {
                    selected -> ClColors.Surface
                    hovered && enabled -> ClColors.NeutralPill
                    else -> Color.Transparent
                },
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            segment.label,
            style = CleaningLadyTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
        if (segment.detail != null) {
            Text(segment.detail, style = CleaningLadyTheme.typography.captionSmall, color = ClColors.TextSecondary)
        }
    }
}
