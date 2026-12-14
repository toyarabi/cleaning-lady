package cleaninglady.core.designsystem.component

import cleaninglady.core.designsystem.clCorner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.icon.ClIcons

private val FieldRadius = 9.dp

/**
 * 40dp single-line text field in mono 13.5 (addresses, paths). Border turns accent with a 3dp
 * accent-tint ring when focused; [isError] makes the border red (and the ring a red tint). Not
 * [enabled]: can't be edited or focused (the caller dims it).
 */
@Composable
fun ClTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    enabled: Boolean = true,
    placeholder: String? = null,
    /** E.g. [androidx.compose.ui.text.input.PasswordVisualTransformation] for a secret. */
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        visualTransformation = visualTransformation,
        interactionSource = interaction,
        textStyle = fieldTextStyle(),
        cursorBrush = SolidColor(ClColors.Accent),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner -> FieldDecoration(isError, focused, placeholder.takeIf { value.isEmpty() }, inner) },
    )
}

/** [ClTextField] that also tells where the cursor is, for inserting text at it. */
@Composable
fun ClTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        interactionSource = interaction,
        textStyle = fieldTextStyle(),
        cursorBrush = SolidColor(ClColors.Accent),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner -> FieldDecoration(isError, focused, null, inner) },
    )
}

@Composable
private fun FieldDecoration(isError: Boolean, focused: Boolean, placeholder: String?, inner: @Composable () -> Unit) {
    Box(
        Modifier
            .height(40.dp)
            .fieldFrame(border = fieldBorder(isError, focused), ring = focused, ringColor = if (isError) ClColors.DangerRing else ClColors.AccentTint)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (placeholder != null) Text(placeholder, style = fieldTextStyle(), color = ClColors.IconMuted, maxLines = 1)
        inner()
    }
}

/**
 * Multi-line text area in sans 14/20 (prose, like a type's description for the model), at least
 * [minLines] high and growing with its text; otherwise like [ClTextField].
 */
@Composable
fun ClTextArea(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    minLines: Int = 5,
    isError: Boolean = false,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        minLines = minLines,
        interactionSource = interaction,
        textStyle = CleaningLadyTheme.typography.bodySmall.copy(lineHeight = 20.sp, color = ClColors.Text),
        cursorBrush = SolidColor(ClColors.Accent),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box(
                Modifier
                    .fieldFrame(border = fieldBorder(isError, focused), ring = focused, ringColor = if (isError) ClColors.DangerRing else ClColors.AccentTint)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) { inner() }
        },
    )
}

@Composable
private fun fieldBorder(isError: Boolean, focused: Boolean) = when {
    isError -> ClColors.Danger
    focused -> ClColors.AccentLine
    else -> ClColors.BorderStrong
}

/** 40dp dropdown in the text field's look: [value] and a chevron; a click lists [options]. */
@Composable
fun ClSelect(
    value: String,
    options: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    var width by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(modifier.fillMaxWidth().onSizeChanged { width = with(density) { it.width.toDp() } }) {
        Row(
            Modifier
                .fillMaxWidth()
                .clClickable(interaction, cornerRadius = FieldRadius, focusRing = false) { expanded = true }
                .height(40.dp)
                .fieldFrame(border = if (focused || expanded) ClColors.AccentLine else ClColors.BorderStrong, ring = focused || expanded, ringColor = ClColors.AccentTint)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(value, style = fieldTextStyle(), maxLines = 1, modifier = Modifier.weight(1f))
            Icon(ClIcons.ChevronDown, contentDescription = null, tint = ClColors.TextSecondary, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(width).background(ClColors.Surface),
        ) {
            for (option in options) {
                DropdownMenuItem(
                    text = {
                        Text(
                            option,
                            style = fieldTextStyle(),
                            color = if (option == value) ClColors.AccentDark else ClColors.Text,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                    modifier = if (option == value) Modifier.background(ClColors.AccentTintLight) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun fieldTextStyle() = CleaningLadyTheme.typography.monoSmall.copy(fontSize = 13.5.sp, color = ClColors.Text)

/** White box, 1dp [border], radius 9; [ring]: the 3dp [ringColor] focus ring outside it. */
@Composable
private fun Modifier.fieldFrame(border: Color, ring: Boolean, ringColor: Color): Modifier {
    val radius = clCorner(FieldRadius)
    val shape = RoundedCornerShape(radius)
    return this
        .drawBehind {
            if (ring) {
                val spread = 3.dp.toPx()
                drawRoundRect(
                    color = ringColor,
                    topLeft = Offset(-spread, -spread),
                    size = Size(size.width + 2 * spread, size.height + 2 * spread),
                    cornerRadius = CornerRadius(radius.toPx() + spread),
                )
            }
        }
        .clip(shape)
        .background(ClColors.Surface)
        .border(1.dp, border, shape)
}
