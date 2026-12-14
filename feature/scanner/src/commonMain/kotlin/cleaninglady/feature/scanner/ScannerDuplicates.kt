package cleaninglady.feature.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClAlertDialog
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClButtonStyle
import cleaninglady.core.designsystem.component.ClTooltip
import cleaninglady.core.designsystem.component.ClVerticalScrollbar
import cleaninglady.core.designsystem.component.FileTypeIcon
import cleaninglady.core.designsystem.component.SecondaryButton
import cleaninglady.core.designsystem.component.Tag
import cleaninglady.core.designsystem.component.TagPadding
import cleaninglady.core.designsystem.component.bottomLine
import cleaninglady.core.designsystem.component.clClickable
import cleaninglady.core.designsystem.component.fileTypeBadge
import cleaninglady.core.designsystem.component.shortHash
import cleaninglady.core.designsystem.component.topLine
import cleaninglady.core.designsystem.format.formatSize
import cleaninglady.core.designsystem.format.plural
import cleaninglady.core.designsystem.icon.ClIcons

// The Folder Scanner's Duplicates tab: the groups, Keep / Delete, and moving the extra copies to the Trash.

@Composable
internal fun ColumnScope.DuplicatesTab(duplicates: Duplicates, state: ScannerState, onAction: (ScannerAction) -> Unit) {
    Box(Modifier.weight(1f).fillMaxWidth().background(ClColors.Background)) {
        if (duplicates.groups.isEmpty()) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("No duplicates", style = CleaningLadyTheme.typography.title)
                Text("Every file in this folder is unique.", style = CleaningLadyTheme.typography.bodySmall, color = ClColors.TextSecondary)
            }
        } else {
            val listState = rememberLazyListState()
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                items(duplicates.groups, key = { it.fileHash.value }) { group ->
                    GroupCard(
                        group,
                        onKeep = { id -> onAction(ScannerAction.KeepCopy(group.fileHash, id)) },
                        onPreview = { onAction(ScannerAction.OpenCompare(group.fileHash)) },
                    )
                }
            }
            ClVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
    if (duplicates.groups.isNotEmpty()) DuplicatesFooter(duplicates, state.trashAvailable, state.trashing, onAction)
}

@Composable
private fun GroupCard(group: DuplicateGroupRow, onKeep: (Long) -> Unit, onPreview: () -> Unit) {
    val typography = CleaningLadyTheme.typography
    val border = ClColors.DuplicateBorder
    val subColor = ClColors.DuplicateText
    val shape = ClShapes.Card
    val badge = fileTypeBadge(group.type, group.extension, mismatch = false)
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(4.dp, shape, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.3f))
            .clip(shape)
            .background(ClColors.Surface)
            .border(1.5.dp, border, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .background(ClColors.DuplicateTint)
                .bottomLine(border)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Group ${group.number}",
                style = typography.caption,
                fontWeight = FontWeight.SemiBold,
                color = ClColors.OnAccent,
                modifier = Modifier
                    .clip(ClShapes.Chip)
                    .background(ClColors.DuplicatePill)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            )
            FileTypeIcon(badge.label, badge.color)
            Text("${group.copies.size} identical files", style = typography.title, color = ClColors.DuplicateDark)
            Text(
                "SHA-256 ${shortHash(group.fileHash.value)}",
                style = typography.monoCaption,
                color = subColor,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text("${formatSize(group.size)} each", style = typography.caption, color = subColor)
        }
        group.copies.forEachIndexed { index, copy ->
            CopyRow(copy, showTopLine = index > 0, onKeep = { onKeep(copy.fileId) }, onPreview = onPreview)
        }
    }
}

@Composable
private fun CopyRow(copy: DuplicateCopy, showTopLine: Boolean, onKeep: () -> Unit, onPreview: () -> Unit) {
    val typography = CleaningLadyTheme.typography
    val marked = !copy.keep
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (marked) ClColors.DangerTint else ClColors.Surface)
            .then(if (showTopLine) Modifier.topLine(ClColors.Divider) else Modifier)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The name opens the compare window too.
        Column(
            Modifier.weight(1f).clClickable(remember { MutableInteractionSource() }, cornerRadius = 4.dp, onClick = onPreview),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                copy.name,
                color = if (marked) ClColors.DangerText else ClColors.Text,
                textDecoration = if (marked) TextDecoration.LineThrough else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${copy.folder} · modified ${copy.modifiedLabel}",
                style = typography.monoCaption,
                color = ClColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (copy.isOldest) Tag("Oldest", ClColors.NeutralPill, ClColors.TextMuted, padding = TagPadding.Row)
        ClButton("Preview", onPreview, style = ClButtonStyle.Quiet, size = ClButtonSize.Small, icon = ClIcons.Eye, tooltip = "Preview and compare copies")
        KeepDeleteControl(keep = copy.keep, onKeep = onKeep)
    }
}

/**
 * Segmented Keep / Delete control: Keep in accent, Delete in danger red. One copy per group is
 * kept, so only Keep acts: keeping a copy marks the others for deletion. Delete just shows the state.
 */
@Composable
internal fun KeepDeleteControl(keep: Boolean, onKeep: () -> Unit) {
    val shape = ClShapes.Row
    Row(Modifier.clip(shape).background(ClColors.Background).border(1.dp, ClColors.Border, shape).padding(2.dp)) {
        Segment(
            "Keep",
            selected = keep,
            selectedColor = ClColors.AccentFill,
            tooltip = if (keep) "The copy that stays" else "Keep this copy instead",
            onClick = onKeep.takeUnless { keep },
        )
        Segment(
            "Delete",
            selected = !keep,
            selectedColor = ClColors.Danger,
            tooltip = if (keep) "Choose Keep on another copy to delete this one" else "Goes to the Trash",
            onClick = null,
        )
    }
}

/** [onClick] null: not clickable. Also the preview's Page / Text switch. */
@Composable
internal fun Segment(text: String, selected: Boolean, selectedColor: Color, tooltip: String, onClick: (() -> Unit)?) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    ClTooltip(tooltip) {
        Box(
            modifier = Modifier
                .height(32.dp)
                .then(if (onClick != null) Modifier.clClickable(interaction, cornerRadius = 6.dp, onClick = onClick) else Modifier)
                .clip(ClShapes.Chip)
                .background(if (selected) selectedColor else if (hovered && onClick != null) ClColors.HoverOverlay else Color.Transparent)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text,
                style = CleaningLadyTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) ClColors.OnAccent else ClColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun DuplicatesFooter(duplicates: Duplicates, trashAvailable: Boolean, trashing: Boolean, onAction: (ScannerAction) -> Unit) {
    val marked = duplicates.markedCount
    val canMove = trashAvailable && marked > 0 && !trashing
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).topLine(ClColors.Border).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (marked > 0) {
                "${plural(marked.toLong(), "file", "files")} marked for deletion · ${formatSize(duplicates.markedBytes)}"
            } else {
                "No files marked for deletion"
            },
            style = CleaningLadyTheme.typography.bodySmall,
            color = ClColors.TextSecondary,
            modifier = Modifier.weight(1f),
        )
        SecondaryButton("Keep oldest in each group", onClick = { onAction(ScannerAction.KeepOldest) }, size = ClButtonSize.Small, contentPadding = PaddingValues(horizontal = 14.dp))
        ClButton(
            if (trashing) "Moving…" else "Move $marked to Trash",
            onClick = { onAction(ScannerAction.MoveToTrash) },
            style = ClButtonStyle.Danger,
            size = ClButtonSize.Small,
            enabled = canMove,
            tooltip = when {
                !trashAvailable -> "This system has no Trash, so nothing can be moved"
                trashing -> "Moving files to the Trash…"
                else -> "Files go to the Trash, not deleted permanently"
            },
        )
    }
}

@Composable
internal fun TrashConfirmDialog(confirm: TrashConfirmation, onAction: (ScannerAction) -> Unit) {
    // No Enter: files leave the folder.
    ClAlertDialog(
        title = "Move ${plural(confirm.files.toLong(), "file", "files")} to the Trash?",
        message = "This frees ${formatSize(confirm.bytes)}. One copy of every file stays in the folder, and " +
            "you can restore the moved files from the Trash.",
        onDismiss = { onAction(ScannerAction.CancelTrash) },
    ) {
        SecondaryButton("Cancel", onClick = { onAction(ScannerAction.CancelTrash) })
        ClButton("Move to Trash", onClick = { onAction(ScannerAction.ConfirmTrash) }, style = ClButtonStyle.Danger)
    }
}

@Composable
internal fun TrashReportBanner(report: TrashReport, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val typography = CleaningLadyTheme.typography
    val shape = ClShapes.Card
    val problem = report.skipped.isNotEmpty() || report.note != null
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (problem) ClColors.WarningTint else ClColors.AccentTint)
            .border(1.dp, if (problem) ClColors.WarningBorder else ClColors.Accent, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (problem) ClIcons.Warning else ClIcons.Check,
                contentDescription = null,
                tint = if (problem) ClColors.Warning else ClColors.AccentDark,
                modifier = Modifier.size(20.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    report.note ?: "Moved ${plural(report.moved.toLong(), "file", "files")} to the Trash · ${formatSize(report.bytes)} freed",
                    style = typography.title,
                    color = if (problem) ClColors.WarningDark else ClColors.AccentDark,
                )
                if (report.skipped.isNotEmpty()) {
                    Text(
                        "${plural(report.skipped.size.toLong(), "copy was", "copies were")} left in place:",
                        style = typography.bodySmall,
                        color = ClColors.Warning,
                    )
                }
            }
            SecondaryButton("Dismiss", onClick = onDismiss, size = ClButtonSize.Small, contentPadding = PaddingValues(horizontal = 14.dp))
        }
        if (report.skipped.isNotEmpty()) {
            Column(Modifier.padding(start = 34.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                report.skipped.forEach { Text("${it.path} — ${it.reason}", style = typography.monoCaption, color = ClColors.WarningDark) }
            }
        }
    }
}
