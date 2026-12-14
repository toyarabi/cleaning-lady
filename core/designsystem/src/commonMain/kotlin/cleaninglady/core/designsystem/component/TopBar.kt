package cleaninglady.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.icon.ClIcons

/**
 * 52dp white app bar: logo + "Cleaning Lady", then [tabs], then [trailing] pushed to the end.
 */
@Composable
fun ClTopBar(
    modifier: Modifier = Modifier,
    tabs: @Composable RowScope.() -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val terminal = ClColors.isTerminal
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(if (terminal) Bar.Fill else ClColors.Surface)
            .bottomBorder(if (terminal) Bar.Edge else ClColors.Border)
            .padding(horizontal = 20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxHeight().padding(end = if (terminal) 28.dp else 30.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ClIcons.Logo, contentDescription = null, tint = if (terminal) Bar.Accent else ClColors.Accent, modifier = Modifier.size(30.dp))
            if (terminal) {
                Text("CLEANING LADY", style = TerminalLabel.copy(letterSpacing = 0.22.em, shadow = ClGlow), color = Bar.Bright)
            } else {
                Text("Cleaning Lady", style = CleaningLadyTheme.typography.title)
            }
        }
        Row(Modifier.fillMaxHeight(), content = tabs)
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/**
 * A tab, of the top bar, a page (Settings) or a card (the Folder Scanner's lists): 2dp accent
 * underline and semibold accent-dark text when [selected]. It fills its row's height. Keyboard focus
 * shows as the hover colour instead of a focus ring (it would be clipped by the bar).
 */
@Composable
fun ClTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    horizontalPadding: Dp = 14.dp,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val color = when {
        selected || hovered || focused -> ClColors.AccentDark
        else -> ClColors.TextSecondary
    }
    val underline = ClColors.Accent
    Row(
        modifier = modifier
            .fillMaxHeight()
            .clClickable(interaction, role = Role.Tab, focusRing = false, selected = selected, onClick = onClick)
            .drawBehind {
                if (selected) {
                    val y = size.height - 1.dp.toPx()
                    drawLine(underline, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx())
                }
            }
            .padding(start = horizontalPadding, end = horizontalPadding, top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        val terminal = ClColors.isTerminal
        Text(
            // The terminal pages set tabs as 12sp uppercase with wide tracking.
            if (terminal) text.uppercase() else text,
            style = if (terminal) TerminalLabel else CleaningLadyTheme.typography.body,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = color,
        )
        trailing()
    }
}

// The terminal look's top bar ("Top bar (shared)"): near-black glass with its own cyan scale.
private object Bar {
    val Fill = Color(0xFF080D0F).copy(alpha = 0.92f)
    val Edge = Color(0xFF96DCEB).copy(alpha = 0.22f)
    val EdgeHover = Color(0xFF96DCEB).copy(alpha = 0.5f)
    val Bright = Color(0xFFD6F3FA)
    val Mid = Color(0xFF8FD3E0)
    val Dim = Color(0xFF6FA3AE)
    val Accent = Color(0xFF9FE3EE)
}

/**
 * A tab of the app's top bar: a [ClTab], or in the terminal look the shared bar's tab: uppercase
 * 12sp, dim cyan, bright with a 1dp underline when [selected], without [icon].
 */
@Composable
fun ClBarTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    if (!ClColors.isTerminal) {
        ClTab(text, selected, onClick, modifier, icon = icon, trailing = trailing)
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = modifier
            .fillMaxHeight()
            .clClickable(interaction, role = Role.Tab, focusRing = false, selected = selected, onClick = onClick)
            .drawBehind {
                if (selected) {
                    val y = size.height - 0.5.dp.toPx()
                    drawLine(Bar.Accent, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                }
            }
            .padding(horizontal = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text.uppercase(), style = TerminalLabel, color = if (selected || hovered || focused) Bar.Bright else Bar.Dim, maxLines = 1)
        trailing()
    }
}

/** A count on a terminal top bar tab: 11sp in a thin cyan frame. */
@Composable
fun ClBarCount(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = CleaningLadyTheme.typography.monoTiny.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
        color = Bar.Mid,
        modifier = modifier.border(1.dp, Bar.EdgeHover).padding(horizontal = 6.dp),
    )
}

/** The folder path at the right of the terminal top bar. */
@Composable
fun ClBarPath(text: String, modifier: Modifier = Modifier) {
    Text(text, style = CleaningLadyTheme.typography.monoTiny.copy(fontSize = 12.sp), color = Bar.Mid, maxLines = 1, modifier = modifier)
}

/**
 * A top bar button (Settings, the look): a [ClIconButton], or in the terminal look a 34dp square in a
 * thin cyan frame, bright while hovered or [active].
 */
@Composable
fun ClBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) {
    if (!ClColors.isTerminal) {
        ClIconButton(icon, contentDescription, onClick, modifier, size = 36.dp, iconSize = 18.dp, active = active)
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        modifier
            .size(34.dp)
            .clClickable(interaction, cornerRadius = 0.dp, selected = active, onClick = onClick)
            .border(1.dp, if (active) Bar.Accent else if (hovered) Bar.EdgeHover else Bar.Edge),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = if (active || hovered) Bar.Bright else Bar.Mid, modifier = Modifier.size(16.dp))
    }
}

/** 1dp × 18dp vertical separator for the top bar. */
@Composable
fun TopBarDivider(modifier: Modifier = Modifier) {
    Box(modifier.width(1.dp).height(18.dp).background(ClColors.Border))
}

private fun Modifier.bottomBorder(color: Color) = drawBehind {
    val y = size.height - 0.5.dp.toPx()
    drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
}
