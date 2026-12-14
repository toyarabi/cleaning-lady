package cleaninglady.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClDivider
import cleaninglady.core.designsystem.component.ClLink
import cleaninglady.core.designsystem.component.ClSegmentedControl
import cleaninglady.core.designsystem.component.ClSwitch
import cleaninglady.core.designsystem.component.ClTextArea
import cleaninglady.core.designsystem.component.ClTextField
import cleaninglady.core.designsystem.component.ClTooltip
import cleaninglady.core.designsystem.component.SecondaryButton
import cleaninglady.core.designsystem.component.Segment
import cleaninglady.core.designsystem.component.clClickable
import cleaninglady.core.designsystem.component.colors
import cleaninglady.core.designsystem.component.topLine
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FolderTemplate
import cleaninglady.core.model.SortMode


private val Modes = SortMode.entries.map { Segment(it, it.label) }

/** Settings → Classification: the sorting settings shared by all types, then one card per type. */
@Composable
internal fun ClassificationTab(state: SettingsState, onAction: (SettingsAction) -> Unit) {
    val draft = state.classificationDraft
    Section("Sorting", "Shared by all types. Only confirmed documents are sorted, and nothing moves until you review the list on the Sorting screen.", spacing = 20.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label("Destination folder")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClTextField(
                    value = draft.destination,
                    onValueChange = { onAction(SettingsAction.DestinationChanged(it)) },
                    placeholder = "Choose where sorted files go",
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    "Choose…",
                    onClick = { onAction(SettingsAction.ChooseDestination) },
                    size = ClButtonSize.Field,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                )
            }
            state.destinationExample?.let {
                Text(it, style = CleaningLadyTheme.typography.monoSmall, color = ClColors.TextSecondary)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label("When sorting")
            ClSegmentedControl(Modes, selected = draft.mode, onSelect = { onAction(SettingsAction.SortModeChanged(it)) }, maxWidth = 240.dp)
        }
        Row(
            Modifier.fillMaxWidth().clip(ClShapes.Panel).background(ClColors.Background).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(ClIcons.Info, contentDescription = null, tint = ClColors.TextSecondary, modifier = Modifier.padding(top = 1.dp).size(16.dp))
            Text(
                "Existing files are never overwritten. An identical file is skipped; a different file with the same name gets a short code added (e.g. a1b2c3d4).",
                style = CleaningLadyTheme.typography.caption.copy(lineHeight = 18.sp),
                color = ClColors.TextMuted,
            )
        }
    }
    ClDivider()
    Section("Types", "How the model recognises each type, and where its files go.") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (type in DocumentType.entries) TypeCard(type, state, onAction)
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.SemiBold, color = ClColors.TextMuted)
}

@Composable
private fun TypeCard(type: DocumentType, state: SettingsState, onAction: (SettingsAction) -> Unit) {
    val rule = state.rule(type)
    val open = type in state.expandedTypes
    val errors = state.errorCount(type)
    val shape = ClShapes.Card
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ClColors.Surface)
            .border(1.dp, if (errors > 0 && !open) ClColors.DangerBorder else ClColors.Border, shape),
    ) {
        CardHeader(type, rule.folder, sorted = rule.sort, errors = errors, open = open) {
            onAction(SettingsAction.TypeExpandToggled(type))
        }
        if (open) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .topLine(ClColors.Divider)
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Sort files of this type", style = CleaningLadyTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        if (!rule.sort) {
                            Text("Files of this type stay where they are.", style = CleaningLadyTheme.typography.caption, color = ClColors.TextSecondary)
                        }
                    }
                    ClSwitch(checked = rule.sort, onToggle = { onAction(SettingsAction.TypeSortToggled(type)) }, label = "Sort files of this type")
                }
                CardBody(type, state, onAction)
            }
        }
    }
}

@Composable
private fun CardHeader(type: DocumentType, folder: String, sorted: Boolean, errors: Int, open: Boolean, onToggle: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clClickable(interaction, focusRing = false, onClick = onToggle)
            .background(if (hovered) ClColors.SurfaceSubtle else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            ClIcons.ChevronRight,
            contentDescription = if (open) "Collapse" else "Expand",
            tint = ClColors.TextSecondary,
            modifier = Modifier.size(14.dp).rotate(if (open) 90f else 0f),
        )
        TypePill(type)
        Text(
            folder.ifEmpty { "—" },
            style = CleaningLadyTheme.typography.monoCaption,
            color = if (sorted) ClColors.TextSecondary else ClColors.IconMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (errors > 0 && !open) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(ClShapes.Swatch).background(ClColors.DangerText))
                Text(
                    if (errors == 1) "1 error" else "$errors errors",
                    style = CleaningLadyTheme.typography.captionSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ClColors.DangerText,
                )
            }
        }
        if (!sorted) Tag("Off", ClColors.TextSecondary, ClColors.NeutralTint, fontSize = 12f, horizontal = 7)
    }
}

/** The type's colour chip: a square dot and its name on the type's tint. */
@Composable
private fun TypePill(type: DocumentType) {
    val colors = type.colors
    Row(
        Modifier.height(24.dp).clip(ClShapes.Chip).background(colors.tint).padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(ClShapes.Dot).background(colors.dot))
        Text(type.label, style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.SemiBold, color = colors.text)
    }
}

@Composable
private fun Tag(text: String, color: Color, background: Color, fontSize: Float, horizontal: Int, radius: Int = 5) {
    Text(
        text,
        style = CleaningLadyTheme.typography.caption.copy(fontSize = fontSize.sp),
        fontWeight = FontWeight.SemiBold,
        color = color,
        modifier = Modifier.clip(RoundedCornerShape(radius.dp)).background(background).padding(horizontal = horizontal.dp, vertical = 1.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardBody(type: DocumentType, state: SettingsState, onAction: (SettingsAction) -> Unit) {
    val rule = state.rule(type)
    val enabled = rule.sort
    val error = state.folderError(type)
    Column(Modifier.alpha(if (enabled) 1f else 0.45f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val edited = state.descriptionEdited(type)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Description for the model")
                if (edited) Tag("Edited", ClColors.InfoDark, ClColors.InfoTint, fontSize = 11.5f, horizontal = 6)
            }
            val descriptionError = state.descriptionError(type)
            ClTextArea(
                value = rule.description,
                onValueChange = { onAction(SettingsAction.DescriptionChanged(type, it)) },
                isError = descriptionError != null,
                enabled = enabled,
            )
            if (descriptionError != null) {
                Text(descriptionError, style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.Medium, color = ClColors.DangerText)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Changes apply to documents classified after saving.",
                    style = CleaningLadyTheme.typography.caption,
                    color = ClColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                if (edited && enabled) ClLink("Reset to default", onClick = { onAction(SettingsAction.DescriptionReset(type)) })
            }
        }

        // The field's cursor is kept here, so a placeholder chip goes in where it was, even after the chip took focus.
        // A folder changed elsewhere (Reset, another type's undo) shows with the cursor at its end: read, not written here.
        var typed by remember(type) { mutableStateOf(TextFieldValue(rule.folder, TextRange(rule.folder.length))) }
        val field = if (typed.text == rule.folder) typed else TextFieldValue(rule.folder, TextRange(rule.folder.length))
        val focus = remember { FocusRequester() }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label("Folder")
            ClTextField(
                value = field,
                onValueChange = {
                    typed = it
                    if (it.text != rule.folder) onAction(SettingsAction.FolderChanged(type, it.text))
                },
                isError = error != null,
                enabled = enabled,
                modifier = Modifier.focusRequester(focus),
            )
            if (error != null) {
                Text(error, style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.Medium, color = ClColors.DangerText)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Insert into folder", style = CleaningLadyTheme.typography.caption, color = ClColors.TextSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((placeholder, tip) in FolderTemplate.PLACEHOLDERS) {
                    PlaceholderChip(placeholder, tip, enabled) {
                        val start = minOf(field.selection.start, field.selection.end)
                        val end = maxOf(field.selection.start, field.selection.end)
                        val text = field.text.substring(0, start) + placeholder + field.text.substring(end)
                        typed = TextFieldValue(text, TextRange(start + placeholder.length))
                        onAction(SettingsAction.FolderChanged(type, text))
                        focus.requestFocus()
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(
                Modifier.fillMaxWidth().clip(ClShapes.Row).background(ClColors.Background).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Example", style = CleaningLadyTheme.typography.pill, color = ClColors.TextSecondary)
                    if (state.exampleIsSample(type)) Tag("sample", ClColors.TextSecondary, ClColors.Border, fontSize = 12f, horizontal = 5, radius = 4)
                }
                Text(state.example(type), style = CleaningLadyTheme.typography.monoCaption.copy(lineHeight = 18.sp))
            }
            state.longPathWarning(type)?.let { warning ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(ClIcons.Warning, contentDescription = null, tint = ClColors.Warning, modifier = Modifier.padding(top = 2.dp).size(14.dp))
                    Text(
                        warning,
                        style = CleaningLadyTheme.typography.caption.copy(lineHeight = 18.sp),
                        fontWeight = FontWeight.Medium,
                        color = ClColors.Warning,
                    )
                }
            }
        }
    }
}

/** A mono placeholder button, "{YYYY}", with what it stands for in a tooltip. */
@Composable
private fun PlaceholderChip(placeholder: String, tip: String, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = ClShapes.Chip
    ClTooltip(tip) {
        Box(
            Modifier
                .height(26.dp)
                .clClickable(interaction, cornerRadius = 6.dp, enabled = enabled, onClick = onClick)
                .clip(shape)
                .background(if (hovered && enabled) ClColors.Background else ClColors.Surface)
                .border(1.dp, if (hovered && enabled) ClColors.BorderStrong else ClColors.Border, shape)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(placeholder, style = CleaningLadyTheme.typography.monoTiny, color = ClColors.TextMuted)
        }
    }
}
