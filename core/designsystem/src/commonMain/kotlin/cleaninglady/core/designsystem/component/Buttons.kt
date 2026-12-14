package cleaninglady.core.designsystem.component

import cleaninglady.core.designsystem.clCorner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClOnDark
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme

/** What a [ClButton] looks like: its fill, outline and content colors, at rest and hovered. */
enum class ClButtonStyle {
    /** Filled accent: the screen's main action ("Scan now", "Save"). */
    Primary,

    /** White with a strong outline: "Cancel", "Stop", "Re-run this file". */
    Secondary,

    /** White with a light outline that darkens on hover, muted content: a row's small controls ("Preview", "180°"). */
    Quiet,

    /** White with a strong outline, grey on hover: the selection bar's and a row's "Leave out", "Extract". */
    Bar,

    /** White with an accent outline and accent text, tinted on hover: "Extract content", "Dry run". */
    Accent,

    /** Accent tint with an accent outline and accent text: a table row's "Extract" and "Run OCR". */
    Tinted,

    /** Filled red: "Move to Trash". */
    Danger,

    /** Green tint with a green outline: "Confirmed · Next". */
    Success,

    /** White with an amber outline and text, in a warning banner: "Show files". */
    Warning,

    /** A light outline on the dark full-size view. */
    OnDark,
}

/** A [ClButton]'s height, corners, padding, icon and text. */
@Immutable
data class ClButtonSize(
    val height: Dp,
    val radius: Dp,
    val horizontalPadding: Dp,
    /** Between the icon, the text and what follows. */
    val gap: Dp,
    val iconSize: Dp,
    val text: ClButtonText,
) {
    companion object {
        /** 44dp, the main target size: a screen's or a dialog's buttons. */
        val Large = ClButtonSize(44.dp, 10.dp, 20.dp, 10.dp, 16.dp, ClButtonText.Button)

        /** 40dp, a text field's height ("Choose…") and a list dialog's buttons. */
        val Field = ClButtonSize(40.dp, 9.dp, 20.dp, 8.dp, 14.dp, ClButtonText.BodySmall)

        /** 38dp: a detail panel's or a side card's full-width buttons. */
        val Medium = ClButtonSize(38.dp, 9.dp, 16.dp, 8.dp, 14.dp, ClButtonText.BodySmall)

        /** 36dp: a banner's, a footer's or a confirmation's buttons. */
        val Small = ClButtonSize(36.dp, 8.dp, 14.dp, 8.dp, 16.dp, ClButtonText.BodySmall)

        /** 32dp: a list row's controls. */
        val Compact = ClButtonSize(32.dp, 8.dp, 12.dp, 6.dp, 16.dp, ClButtonText.Caption)

        /** 30dp: the selection bar's buttons and a table row's. */
        val Mini = ClButtonSize(30.dp, 7.dp, 10.dp, 6.dp, 13.dp, ClButtonText.Caption)
    }
}

/** A [ClButtonSize]'s text style. */
enum class ClButtonText { Button, BodySmall, Caption }

private class ButtonColors(val background: Color, val hoverBackground: Color, val border: Color?, val hoverBorder: Color?, val content: Color, val borderWidth: Dp = 1.dp)


@Composable
private fun ClButtonStyle.colors(): ButtonColors = when (this) {
    ClButtonStyle.Primary -> ButtonColors(ClColors.AccentFill, ClColors.AccentFillHover, null, null, ClColors.OnAccent)
    ClButtonStyle.Secondary -> ButtonColors(ClColors.Surface, ClColors.SurfaceSubtle, ClColors.BorderStrong, ClColors.BorderStrong, ClColors.Text)
    ClButtonStyle.Quiet -> ButtonColors(ClColors.Surface, ClColors.SurfaceSubtle, ClColors.Border, ClColors.BorderStrong, ClColors.TextMuted)
    ClButtonStyle.Bar -> ButtonColors(ClColors.Surface, ClColors.Background, ClColors.BorderStrong, ClColors.IconMuted, ClColors.Text)
    ClButtonStyle.Accent -> ButtonColors(ClColors.Surface, ClColors.AccentTint, ClColors.AccentLine, ClColors.AccentLine, ClColors.AccentDark)
    // The terminal page's shades (#131A1B, #1A2C2F on hover, the outline lit); elsewhere the two accent tints.
    ClButtonStyle.Tinted -> if (ClColors.isTerminal) {
        ButtonColors(ClColors.AccentTintHover, ClColors.Divider, ClColors.AccentLine, ClColors.AccentFill, ClColors.AccentDark)
    } else {
        ButtonColors(ClColors.AccentTint, ClColors.AccentTintHover, ClColors.AccentLine, ClColors.AccentLine, ClColors.AccentDark)
    }
    ClButtonStyle.Danger -> ButtonColors(ClColors.Danger, ClColors.DangerHover, null, null, ClColors.OnAccent)
    ClButtonStyle.Success -> ButtonColors(ClColors.SuccessTint, ClColors.SuccessTintHover, ClColors.Success, ClColors.Success, ClColors.SuccessText, borderWidth = 1.5.dp)
    ClButtonStyle.Warning -> ButtonColors(ClColors.Surface, ClColors.WarningHover, ClColors.WarningBorder, ClColors.WarningBorder, ClColors.WarningDark)
    ClButtonStyle.OnDark -> ButtonColors(Color.Transparent, ClOnDark.Hover, ClOnDark.Line, ClOnDark.Line, ClOnDark.Text)
}

/** Filled styles say what happens; outlined ones read lighter. */
private val ClButtonStyle.fontWeight: FontWeight
    get() = when (this) {
        ClButtonStyle.Primary, ClButtonStyle.Danger, ClButtonStyle.Accent, ClButtonStyle.Success, ClButtonStyle.Warning -> FontWeight.SemiBold
        else -> FontWeight.Medium
    }

@Composable
private fun ClButtonText.style(): TextStyle = when (this) {
    ClButtonText.Button -> CleaningLadyTheme.typography.button
    ClButtonText.BodySmall -> CleaningLadyTheme.typography.bodySmall
    ClButtonText.Caption -> CleaningLadyTheme.typography.caption
}

/**
 * The app's button: [text] and/or [icon] in [style] at [size], with the focus ring, hover and hand
 * pointer of [clClickable]. Not [enabled]: faded (a [ClButtonStyle.Primary] turns pale) and inert.
 * [trailing] follows the text (a key cap). [tooltip] shows on hover. A caller's [modifier] size wins
 * over [size]'s height. [takesFocus] false: clicks only, for a view whose keys must stay with it.
 */
@Composable
fun ClButton(
    text: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ClButtonStyle = ClButtonStyle.Secondary,
    size: ClButtonSize = ClButtonSize.Large,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    fontWeight: FontWeight = style.fontWeight,
    contentPadding: PaddingValues? = null,
    tooltip: String? = null,
    takesFocus: Boolean = true,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = style.colors()
    val radius = clCorner(size.radius)
    val shape = RoundedCornerShape(radius)
    val paleFill = style == ClButtonStyle.Primary && !enabled
    val background = when {
        paleFill -> ClColors.AccentDisabled
        hovered && enabled -> colors.hoverBackground
        else -> colors.background
    }
    val border = if (hovered && enabled) colors.hoverBorder else colors.border
    // Square around an icon alone.
    val padding = contentPadding ?: PaddingValues(horizontal = if (text == null && icon != null) (size.height - size.iconSize) / 2 else size.horizontalPadding)
    val button = @Composable { outer: Modifier ->
        Row(
            modifier = outer
                .height(size.height)
                .widthIn(min = size.height.takeIf { text == null } ?: 0.dp)
                .then(if (!enabled && !paleFill) Modifier.alpha(0.45f) else Modifier)
                .then(
                    when {
                        // Inert, but still a button for a screen reader, which says it is off.
                        !enabled -> Modifier.hoverable(interaction).semantics {
                            role = Role.Button
                            disabled()
                        }
                        takesFocus -> Modifier.clClickable(interaction, cornerRadius = radius, onClick = onClick)
                        // Without the keyboard focus, but a screen reader can still press it.
                        else -> Modifier.hoverable(interaction).pointerHoverIcon(PointerIcon.Hand).pointerInput(onClick) { detectTapGestures { onClick() } }
                            .semantics {
                                role = Role.Button
                                onClick { onClick(); true }
                            }
                    },
                )
                .clip(shape)
                .background(background)
                .then(if (border != null) Modifier.border(colors.borderWidth, border, shape) else Modifier)
                .padding(padding),
            // Centred when a caller makes the button wider than its content.
            horizontalArrangement = Arrangement.spacedBy(size.gap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, contentDescription = if (text == null) tooltip else null, tint = colors.content, modifier = Modifier.size(size.iconSize))
            if (text != null) {
                Text(text, style = size.text.style(), fontWeight = fontWeight, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing?.invoke(this)
        }
    }
    if (tooltip != null) ClTooltip(tooltip, modifier) { button(Modifier) } else button(modifier)
}

/** [ClButton] in [ClButtonStyle.Primary]: 44dp filled accent, pale and inert when not [enabled]. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    contentPadding: PaddingValues? = null,
    enabled: Boolean = true,
) = ClButton(text, onClick, modifier, ClButtonStyle.Primary, ClButtonSize.Large, icon, enabled, contentPadding = contentPadding)

/** [ClButton] in [ClButtonStyle.Secondary]: white and outlined ("Cancel"), 44dp unless a smaller [size]. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: ClButtonSize = ClButtonSize.Large,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
    enabled: Boolean = true,
) = ClButton(text, onClick, modifier, ClButtonStyle.Secondary, size, enabled = enabled, contentPadding = contentPadding)

/** A square icon button without an outline, tinted on hover and while its page is open ([active]): the Settings gear, a close button. */
@Composable
fun ClIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    iconSize: Dp = 16.dp,
    tint: Color = ClColors.TextMuted,
    tooltip: String? = null,
    /** Set for a button that opens a page: tinted, and selected for a screen reader, while it's open. */
    active: Boolean? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val button = @Composable { outer: Modifier ->
        Box(
            outer
                .size(size)
                .clClickable(interaction, cornerRadius = 8.dp, selected = active, onClick = onClick)
                .clip(ClShapes.Row)
                .background(
                    when {
                        active == true -> ClColors.AccentTint
                        hovered -> ClColors.Background
                        else -> Color.Transparent
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
        }
    }
    if (tooltip != null) ClTooltip(tooltip, modifier) { button(Modifier) } else button(modifier)
}

/** A [ClLink]'s color. */
enum class ClLinkTone { Accent, Warning }

/**
 * An inline text action ("Change", "Re-run"): accent, darker on hover; [small] in caption size.
 * [underline]: always, as text links are; false: only on hover, for a bar of links.
 */
@Composable
fun ClLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    tone: ClLinkTone = ClLinkTone.Accent,
    underline: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val typography = CleaningLadyTheme.typography
    Text(
        text = text,
        style = (if (small) typography.caption else typography.bodySmall).copy(
            fontWeight = FontWeight.Medium,
            textDecoration = if (underline || hovered) TextDecoration.Underline else TextDecoration.None,
        ),
        color = when (tone) {
            ClLinkTone.Accent -> if (hovered) ClColors.AccentDark else ClColors.Accent
            ClLinkTone.Warning -> ClColors.Warning
        },
        modifier = modifier.clClickable(interaction, cornerRadius = 2.dp, onClick = onClick),
    )
}
