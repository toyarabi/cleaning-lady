package cleaninglady.feature.cleaning

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.CheckBox
import cleaninglady.core.designsystem.component.CheckState
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClButtonStyle
import cleaninglady.core.designsystem.component.ClDivider
import cleaninglady.core.designsystem.component.ClLink
import cleaninglady.core.designsystem.component.ClLinkTone
import cleaninglady.core.designsystem.component.ClProgressBar
import cleaninglady.core.designsystem.component.ClTooltip
import cleaninglady.core.designsystem.component.ClVerticalScrollbar
import cleaninglady.core.designsystem.component.LocalMagnifier
import cleaninglady.core.designsystem.component.QuickLookCallbacks
import cleaninglady.core.designsystem.component.QuickLookOverlay
import cleaninglady.core.designsystem.component.Spinner
import cleaninglady.core.designsystem.component.clClickable
import cleaninglady.core.designsystem.component.clScreenBackground
import cleaninglady.core.designsystem.component.clToggleable
import cleaninglady.core.designsystem.component.colors
import cleaninglady.core.designsystem.component.keepVisible
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.DocumentType

/**
 * Design "Cleaning Conflict Options" 3a: a sidebar that sums up, acts and holds the type checkboxes, a filter row above
 * one-line rows; an "Already there" row opens its Keep archived / Use new location choice under itself.
 */
@Composable
fun CleaningScreen(state: CleaningState, onAction: (CleaningAction) -> Unit, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    val magnifier = LocalMagnifier.current
    val focused = state.rows.firstOrNull { it.focused }
    // In the terminal look the rows lie on the screen's glass over the photo: no fill of their own.
    val rowFill = if (ClColors.isTerminal) Color.Transparent else ClColors.Surface
    Row(modifier.fillMaxSize().clScreenBackground(glass = true)) {
        Sidebar(state, onAction, Modifier.width(250.dp).fillMaxHeight())
        Box(Modifier.width(1.dp).fillMaxHeight().background(ClColors.Border))
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                // ↑/↓ move over the rows (not the ones with nothing to decide), a row with a choice opens; ← / → pick a card
                // of an open choice and Enter saves it (a click on a card saves at once); Space previews the file, Esc
                // closes the preview, M its magnifier. Before the focused element sees the key.
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || event.isMetaPressed || event.isCtrlPressed || event.isAltPressed) return@onPreviewKeyEvent false
                    val quickLook = state.quickLook
                    val choiceOpen = focused?.resolve?.open == true
                    when {
                        event.key == Key.DirectionUp -> onAction(CleaningAction.MoveFocus(-1))
                        event.key == Key.DirectionDown -> onAction(CleaningAction.MoveFocus(1))
                        event.key == Key.Spacebar -> onAction(CleaningAction.ToggleQuickLook)
                        event.key == Key.M && quickLook != null -> magnifier.toggle(quickLook)
                        // The first Esc turns the lens off, the second closes the preview.
                        event.key == Key.Escape && quickLook != null && magnifier.active(quickLook) -> magnifier.off()
                        event.key == Key.Escape && quickLook != null -> onAction(CleaningAction.CloseQuickLook)
                        quickLook != null -> return@onPreviewKeyEvent false
                        event.key == Key.DirectionLeft && choiceOpen -> onAction(CleaningAction.PickWithArrow(useNew = false))
                        event.key == Key.DirectionRight && choiceOpen -> onAction(CleaningAction.PickWithArrow(useNew = true))
                        (event.key == Key.Enter || event.key == Key.NumPadEnter) && focused != null -> onAction(CleaningAction.ConfirmFocus)
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                },
        ) {
            Table(state, onAction, focus, Modifier.fillMaxSize().background(rowFill))
            val quickLook = state.quickLook
            if (quickLook != null) {
                QuickLookOverlay(
                    quickLook,
                    details = state.quickLookDetails,
                    callbacks = QuickLookCallbacks(
                        onClose = { onAction(CleaningAction.CloseQuickLook) },
                        onToggleText = {},
                        onShowPage = { onAction(CleaningAction.ShowQuickLookPage(it)) },
                    ),
                )
            }
        }
    }
}

@Composable
private fun Sidebar(state: CleaningState, onAction: (CleaningAction) -> Unit, modifier: Modifier) {
    val scroll = rememberScrollState()
    val typography = CleaningLadyTheme.typography
    val small = typography.captionSmall.copy(lineHeight = 17.sp)
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Cleaning", style = typography.titleLarge)
                    Text("→ ${state.destination ?: "No destination set"}", style = typography.monoTiny, color = ClColors.TextSecondary)
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(state.modeText, style = small, fontWeight = FontWeight.Medium, color = ClColors.Text, modifier = Modifier.weight(1f, fill = false))
                        ClLink("Change", { onAction(CleaningAction.OpenSettings) })
                    }
                }
                if (state.dryRun == null && state.run == null) {
                    Text(state.summary, style = typography.caption.copy(lineHeight = 18.sp), color = ClColors.TextSecondary)
                }
                if (state.checking) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spinner(Modifier.size(12.dp))
                        Text("Checking destination…", style = typography.caption, color = ClColors.AccentDark)
                    }
                }
                state.dryRun?.let { DryRunCounts(it) }
                state.run?.let { RunBox(it, onAction) }
                if (state.stale) Note("Files changed since the dry run. Run it again to see conflicts.")
                state.problem?.let { Note(it) }
                state.done?.let { done ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(done.text, style = typography.caption.copy(lineHeight = 18.sp), color = ClColors.SuccessText, modifier = Modifier.weight(1f))
                            if (done.canUndo) ClLink("Undo", { onAction(CleaningAction.Undo) })
                        }
                        if (done.skipped > 0) ClLink("${done.skipped} skipped", { onAction(CleaningAction.SetFilter(CleaningFilter.SKIPPED)) }, small = true, tone = ClLinkTone.Warning)
                        done.trashNote?.let { Text(it, style = small, color = ClColors.TextSecondary) }
                    }
                }
                TypeList(state, onAction)
            }
            ClVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            state.heldWarning?.takeIf { state.run == null }?.let { HeldWarningBox(it) { onAction(CleaningAction.SetFilter(CleaningFilter.SKIPPED)) } }
            // Accent until a dry run is shown, then plain.
            val dryRunDone = state.dryRun != null
            ClButton(
                if (dryRunDone) "Dry run again" else "Dry run",
                onClick = { onAction(CleaningAction.DryRun) },
                modifier = Modifier.fillMaxWidth(),
                style = if (dryRunDone) ClButtonStyle.Secondary else ClButtonStyle.Accent,
                size = ClButtonSize.Medium,
                icon = ClIcons.Search,
                enabled = state.canRun,
            )
            ClButton(
                state.runLabel,
                onClick = { onAction(CleaningAction.Run) },
                modifier = Modifier.fillMaxWidth(),
                style = ClButtonStyle.Primary,
                size = ClButtonSize.Medium,
                enabled = state.canRun,
            )
            state.splitLine?.let { Text(it, style = typography.captionTiny.copy(lineHeight = 16.sp), color = ClColors.TextSecondary, textAlign = TextAlign.Center) }
            state.trashLine?.let { Text(it, style = typography.captionTiny.copy(lineHeight = 16.sp), color = ClColors.TextSecondary, textAlign = TextAlign.Center) }
            ClLink("Folder rules in Settings", { onAction(CleaningAction.OpenSettings) })
        }
    }
}

@Composable
private fun DryRunCounts(dry: DryRunSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("DRY RUN · ${dry.at}", style = CleaningLadyTheme.typography.sectionLabel, color = ClColors.TextSecondary)
        CountLine("New in destination", dry.new, ClColors.Text)
        CountLine("Already there", dry.alreadyThere, if (dry.alreadyThere > 0) ClColors.Warning else ClColors.TextSecondary)
        CountLine("Same file twice", dry.twice, ClColors.TextSecondary)
        if (dry.archivedToTrash > 0) CountLine("Archived copies → Trash", dry.archivedToTrash, ClColors.Warning)
    }
}

@Composable
private fun CountLine(label: String, value: Int, color: Color) {
    val style = CleaningLadyTheme.typography.caption.copy(fontSize = 13.5.sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = style, color = color)
        Text(value.toString(), style = style.copy(fontFeatureSettings = "tnum"), color = color)
    }
}

@Composable
private fun RunBox(run: RunProgress, onAction: (CleaningAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    Column(
        Modifier.fillMaxWidth().clip(ClShapes.Panel).background(ClColors.AccentTint).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spinner(Modifier.size(12.dp))
            Text(run.title, style = typography.caption, fontWeight = FontWeight.SemiBold, color = ClColors.AccentDark, modifier = Modifier.weight(1f))
            ClLink("Stop", { onAction(CleaningAction.Stop) })
        }
        ClProgressBar(run.fraction, Modifier.fillMaxWidth())
        run.current?.let { Text(it, style = typography.monoTiny, color = ClColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = CleaningLadyTheme.typography.captionSmall.copy(lineHeight = 17.sp),
        color = ClColors.WarningDark,
        modifier = Modifier.fillMaxWidth().clip(ClShapes.Panel).background(ClColors.WarningTint).padding(horizontal = 10.dp, vertical = 8.dp),
    )
}

/** Amber box above the buttons: what won't be filed and why; "Show them" opens the Skipped filter. */
@Composable
private fun HeldWarningBox(warning: HeldWarning, onShow: () -> Unit) {
    val typography = CleaningLadyTheme.typography
    Column(
        Modifier
            .fillMaxWidth()
            .clip(ClShapes.Row)
            .background(ClColors.WarningTint)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text("⚠ ${warning.title}", style = typography.caption, fontWeight = FontWeight.SemiBold, color = ClColors.WarningDark)
        warning.reasons.forEach { (reason, n) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(reason, style = typography.captionSmall, color = ClColors.WarningDark)
                Text(n.toString(), style = typography.captionSmall.copy(fontFeatureSettings = "tnum"), color = ClColors.WarningDark)
            }
        }
        ClLink("Show them", onShow, Modifier.padding(top = 2.dp), small = true, tone = ClLinkTone.Warning)
    }
}

@Composable
private fun Table(state: CleaningState, onAction: (CleaningAction) -> Unit, focus: FocusRequester, modifier: Modifier) {
    val list = rememberLazyListState()
    val typography = CleaningLadyTheme.typography
    val focused = state.rows.firstOrNull { it.focused }
    // The focused row (and its opened choice) stays in view.
    LaunchedEffect(focused?.key, focused?.resolve?.open) {
        val index = state.rows.indexOfFirst { it.focused }
        if (index < 0) return@LaunchedEffect
        list.keepVisible(index)
    }
    // Keys work once the screen is shown; a click on a row or a status hands the focus back to the table.
    LaunchedEffect(state.quickLook == null) { if (state.quickLook == null) focus.requestFocus() }
    val clicked: (CleaningAction) -> Unit = { action ->
        onAction(action)
        focus.requestFocus()
    }
    Column(
        modifier
            .focusRequester(focus)
            .focusTarget(),
    ) {
        FilterRow(state, onAction)
        ClDivider()
        Row(
            Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf("File", "Type", "Destination", "Status").forEachIndexed { i, label ->
                Text(label, style = typography.captionSmall, fontWeight = FontWeight.SemiBold, color = ClColors.TextSecondary, modifier = column(i))
            }
        }
        ClDivider()
        Box(Modifier.weight(1f)) {
            if (state.rows.isEmpty()) {
                Text(state.emptyText, style = typography.bodySmall, color = ClColors.TextSecondary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 32.dp))
            }
            LazyColumn(Modifier.fillMaxSize(), state = list) {
                items(state.rows, key = { it.key }) { row -> FileRow(row, clicked) }
                if (state.hasChoices) {
                    item(key = "hint") {
                        Text(
                            "↑ ↓ move, ← → choose, Enter confirms. Or click any amber status.",
                            style = typography.captionSmall,
                            color = ClColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                    }
                }
            }
            ClVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

/** All / Conflicts / New / Skipped with their counts, and the document types dropdown on the right. */
@Composable
private fun FilterRow(state: CleaningState, onAction: (CleaningAction) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CleaningFilter.entries.forEach { f ->
            FilterChip(f.label, state.counts[f] ?: 0, selected = state.filter == f) { onAction(CleaningAction.SetFilter(f)) }
        }
    }
}

@Composable
private fun FilterChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val style = CleaningLadyTheme.typography.caption
    Row(
        Modifier
            .height(28.dp)
            .clClickable(interaction, cornerRadius = 7.dp, selected = selected, onClick = onClick)
            .clip(ClShapes.Segment)
            .background(if (selected) ClColors.AccentTint else if (hovered) ClColors.SurfaceSubtle else Color.Transparent)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = style, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = if (selected) ClColors.AccentDark else ClColors.TextMuted)
        Text(count.toString(), style = style.copy(fontFeatureSettings = "tnum"), color = ClColors.IconMuted)
    }
}

/** The document type checkboxes (kept in the sidebar, not in a dropdown); only checked types are listed, dry-run and filed. */
@Composable
private fun TypeList(state: CleaningState, onAction: (CleaningAction) -> Unit) {
    Column(Modifier.padding(top = 4.dp)) {
        Text("DOCUMENT TYPES", style = CleaningLadyTheme.typography.sectionLabel, color = ClColors.TextSecondary, modifier = Modifier.padding(bottom = 6.dp))
        TypeRow(null, "All documents", state.allChecked, state.allCount, bold = true) { onAction(CleaningAction.ToggleAll) }
        state.types.forEach { t -> TypeRow(t.type, t.type.label, t.checked, t.readyCount) { onAction(CleaningAction.ToggleType(t.type)) } }
        TypeRow(null, "Other files", state.others.checked, state.others.readyCount, dot = ClColors.BorderStrong) { onAction(CleaningAction.ToggleOthers) }
        Text(
            "Only documents you confirmed are filed. Other files go to other/ with their folders.",
            style = CleaningLadyTheme.typography.captionSmall.copy(lineHeight = 18.sp),
            color = ClColors.IconMuted,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** A document type with its checkbox; the whole row toggles it. [type] null: "All documents". */
@Composable
private fun TypeRow(type: DocumentType?, label: String, checked: Boolean, count: Int, bold: Boolean = false, dot: Color? = type?.colors?.dot, onToggle: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clToggleable(ToggleableState(checked), interaction, cornerRadius = 8.dp, onClick = onToggle)
            .clip(ClShapes.Row)
            .background(if (hovered) ClColors.NeutralPill else Color.Transparent)
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CheckBox(if (checked) CheckState.On else CheckState.Off, size = 16.dp)
        if (dot != null) Box(Modifier.size(10.dp).clip(ClShapes.Swatch).background(dot))
        Text(
            label,
            style = CleaningLadyTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = if (checked || bold) ClColors.Text else ClColors.IconMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(count.toString(), style = CleaningLadyTheme.typography.caption.copy(fontFeatureSettings = "tnum"), color = ClColors.TextSecondary)
    }
}

/** The design's grid: File 1fr, Type 104 (120 here: "Bank statement"), Destination 1.5fr, Status 168. */
@Composable
private fun RowScope.column(index: Int): Modifier = when (index) {
    0 -> Modifier.weight(1f)
    1 -> Modifier.width(120.dp)
    2 -> Modifier.weight(1.5f)
    else -> Modifier.width(168.dp)
}

@Composable
private fun FileRow(row: CleaningRow, onAction: (CleaningAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    val open = row.resolve?.open == true
    val accent = ClColors.Accent
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (open) ClColors.OpenRow else if (row.focused) ClColors.AccentTint else if (ClColors.isTerminal) Color.Transparent else ClColors.Surface)
            .drawBehind { if (row.focused) drawRect(accent, Offset.Zero, Size(3.dp.toPx(), size.height)) },
    ) {
        val rowInteraction = remember { MutableInteractionSource() }
        val nameInteraction = remember { MutableInteractionSource() }
        val nameHovered by nameInteraction.collectIsHoveredAsState()
        Row(
            Modifier.fillMaxWidth().height(48.dp)
                // A click selects the row (Space previews it); a click on the name previews it at once.
                .clClickable(rowInteraction, selected = row.focused, onClick = { onAction(CleaningAction.Focus(row.key)) })
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(column(0), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    row.name,
                    style = typography.body.copy(fontSize = 14.5.sp, textDecoration = if (nameHovered) TextDecoration.Underline else null),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alignByBaseline().weight(1f, fill = false)
                        .clClickable(nameInteraction, cornerRadius = 2.dp, onClick = { onAction(CleaningAction.Preview(row.key)) }),
                )
                Text(row.source, style = typography.monoTiny.copy(fontSize = 11.5.sp), color = ClColors.IconMuted, maxLines = 1, modifier = Modifier.alignByBaseline())
            }
            Row(column(1), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val type = row.type
                Box(Modifier.size(7.dp).clip(ClShapes.Dot).background(type?.colors?.dot ?: ClColors.BorderStrong))
                Text(type?.label ?: if (row.other) "Other" else "—", style = typography.caption, color = ClColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(column(2)) {
                val path = row.destination
                if (path != null) {
                    // One line; the whole path on hover.
                    ClTooltip(path) {
                        Text(
                            path,
                            style = typography.monoCaption,
                            color = if (row.destinationStyle == PathStyle.NORMAL) ClColors.Text else ClColors.IconMuted,
                            textDecoration = if (row.destinationStyle == PathStyle.STRUCK) TextDecoration.LineThrough else null,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(row.noPath, style = typography.caption, color = ClColors.IconMuted, maxLines = 1)
                }
            }
            Box(column(3)) { Status(row, onAction) }
        }
        row.resolve?.takeIf { it.open }?.let { ResolvePanel(row.key, it, row.focused, onAction) }
        ClDivider(color = ClColors.Divider)
    }
}

@Composable
private fun Status(row: CleaningRow, onAction: (CleaningAction) -> Unit) {
    when (val s = row.status) {
        is RowStatus.WillFile -> Pill(s.label, ClColors.SuccessText, ClColors.SuccessTint)
        is RowStatus.Conflict -> {
            val chevron = if (!s.resolvable) null else if (row.resolve?.open == true) "▴" else "▾"
            Pill(s.label, ClColors.Warning, ClColors.WarningTint, trailing = chevron, onClick = if (s.resolvable) ({ onAction(CleaningAction.ToggleResolve(row.key)) }) else null)
        }
        is RowStatus.Twice -> Pill(s.label, ClColors.TextSecondary, ClColors.Background)
        is RowStatus.ToTrash -> Pill(s.label, ClColors.TextSecondary, ClColors.Background)
        is RowStatus.Filed -> Pill(s.label, ClColors.SuccessText, ClColors.SuccessTint, check = true)
        is RowStatus.Settled -> Pill(s.label, ClColors.TextSecondary, ClColors.Background)
        is RowStatus.RunSkipped -> ClTooltip(s.text) {
            Text(
                s.text,
                style = CleaningLadyTheme.typography.captionSmall,
                fontWeight = FontWeight.Medium,
                color = ClColors.WarningDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        is RowStatus.Held -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f, fill = false)) { Pill(s.reason, ClColors.TextSecondary, ClColors.Background) }
            row.reviewHash?.let { hash -> ClLink("Review", { onAction(CleaningAction.Review(hash)) }) }
            if (row.openable) ClLink("Open", { onAction(CleaningAction.Open(row.key)) })
        }
    }
}

@Composable
private fun Pill(text: String, color: Color, background: Color, check: Boolean = false, trailing: String? = null, onClick: (() -> Unit)? = null) {
    val shape = ClShapes.Chip
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .height(24.dp)
            .then(if (onClick != null) Modifier.clClickable(interaction, cornerRadius = 6.dp, onClick = onClick) else Modifier)
            .clip(shape)
            .background(background)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (check) Icon(ClIcons.Check, contentDescription = null, tint = color, modifier = Modifier.size(13.dp))
        val style = CleaningLadyTheme.typography.captionSmall
        Text(text, style = style, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        trailing?.let { Text(it, style = style, color = color) }
    }
}

/** The two cards under an "Already there" row. */
@Composable
private fun ResolvePanel(key: String, resolve: Resolve, focused: Boolean, onAction: (CleaningAction) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(resolve.question, style = CleaningLadyTheme.typography.caption, color = ClColors.TextSecondary)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ChoiceCard("Keep archived", "default", selected = !resolve.useNew, lines = resolve.keep, hint = null, modifier = Modifier.weight(1f)) {
                onAction(CleaningAction.Choose(key, useNew = false))
            }
            ChoiceCard("Use new location", null, selected = resolve.useNew, lines = resolve.replace, hint = resolve.blocked, modifier = Modifier.weight(1f)) {
                onAction(CleaningAction.Choose(key, useNew = true))
            }
        }
        if (resolve.arrowPick) {
            Text(
                "Enter to save: ${if (resolve.useNew) "Use new location" else "Keep archived"}",
                style = CleaningLadyTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
                color = ClColors.AccentDark,
            )
        } else if (focused) {
            Text(
                "← → to choose, Enter to go on",
                style = CleaningLadyTheme.typography.caption,
                color = ClColors.IconMuted,
            )
        }
    }
}

/** A radio card: title, the paths that stay (✓) and go to the Trash (✕). Off when [hint] says why. */
@Composable
private fun ChoiceCard(title: String, tag: String?, selected: Boolean, lines: List<PathLine>, hint: String?, modifier: Modifier, onClick: () -> Unit) {
    val typography = CleaningLadyTheme.typography
    val enabled = hint == null
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = ClShapes.Panel
    Column(
        modifier
            .fillMaxHeight()
            // Off: still read as a choice, with its state, but inert.
            .clClickable(interaction, cornerRadius = 10.dp, enabled = enabled, role = Role.RadioButton, selected = selected, onClick = onClick)
            .clip(shape)
            .background(if (enabled && hovered && !selected) ClColors.SurfaceSubtle else ClColors.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) ClColors.Accent else ClColors.BorderStrong, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.alpha(if (enabled) 1f else 0.4f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(14.dp).clip(CircleShape)
                        .border(if (selected) 4.dp else 1.5.dp, if (selected) ClColors.Accent else ClColors.IconMuted, CircleShape),
                )
                Text(title, style = typography.bodySmall, fontWeight = FontWeight.SemiBold)
                tag?.let { Text(it, style = typography.captionTiny, color = ClColors.TextSecondary) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                lines.forEach { line ->
                    val (mark, color) = when (line.kind) {
                        LineKind.KEPT -> "✓" to ClColors.SuccessText
                        LineKind.TRASHED -> "✕" to ClColors.Warning
                        LineKind.UNCHANGED -> "·" to ClColors.IconMuted
                    }
                    Text("$mark ${line.text}", style = typography.monoTiny.copy(lineHeight = 17.sp), color = color)
                }
            }
        }
        hint?.let { Text(it, style = typography.captionSmall, color = ClColors.TextSecondary) }
    }
}
