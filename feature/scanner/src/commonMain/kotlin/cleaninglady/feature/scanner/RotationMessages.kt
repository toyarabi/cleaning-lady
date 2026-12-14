package cleaninglady.feature.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClDialog
import cleaninglady.core.designsystem.component.ClLink
import cleaninglady.core.designsystem.component.ClProgressBar
import cleaninglady.core.designsystem.component.ClTooltip
import cleaninglady.core.designsystem.component.PrimaryButton
import cleaninglady.core.designsystem.component.SecondaryButton
import cleaninglady.core.designsystem.component.Spinner
import cleaninglady.core.designsystem.component.clCard
import cleaninglady.core.designsystem.component.clClickable
import cleaninglady.core.designsystem.component.topLine
import cleaninglady.core.designsystem.format.plural
import cleaninglady.core.designsystem.icon.ClIcons

// What the Rotation tab shows instead of the list or above it: the rotate question, the report, checking and empty states.

@Composable
internal fun ReportBanner(report: RotationReport, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val typography = CleaningLadyTheme.typography
    val shape = ClShapes.Card
    Column(
        modifier.fillMaxWidth().clip(shape).background(ClColors.AccentTint).border(1.dp, ClColors.AccentDisabled, shape).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(ClColors.AccentFill), contentAlignment = Alignment.Center) {
                Icon(ClIcons.Check, contentDescription = null, tint = ClColors.OnAccent, modifier = Modifier.size(12.dp))
            }
            Column(Modifier.weight(1f)) {
                val title = report.note ?: buildString {
                    append(if (report.rotated == 0) "No files rotated" else "${plural(report.rotated.toLong(), "file", "files")} rotated")
                    if (report.trashed > 0) append(" · ${report.trashed} ${if (report.trashed == 1) "original" else "originals"} in the Trash")
                }
                Text(title, style = typography.title, color = ClColors.AccentDark)
                if (report.note == null && report.rotated > 0) {
                    Text("Folder rescanned · text will be read again on Content Extraction", style = typography.bodySmall, color = ClColors.AccentDark)
                }
            }
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            ClTooltip("Dismiss") {
                Box(
                    Modifier
                        .size(32.dp)
                        .clClickable(interaction, cornerRadius = 8.dp, onClick = onClose)
                        .clip(ClShapes.Row)
                        .background(if (hovered) ClColors.AccentTintHover else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) { Icon(ClIcons.Close, contentDescription = "Dismiss", tint = ClColors.AccentDark, modifier = Modifier.size(14.dp)) }
            }
        }
        if (report.problems.isNotEmpty()) {
            val inner = ClShapes.Row
            Column(
                Modifier.padding(start = 36.dp).fillMaxWidth().clip(inner).background(ClColors.WarningTint).border(1.dp, ClColors.WarningBorder, inner)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    if (report.problems.size == 1) "1 file couldn’t be rotated" else "${report.problems.size} files couldn’t be rotated",
                    style = typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ClColors.WarningDark,
                )
                report.problems.forEach { Text(it, style = typography.monoCaption, color = ClColors.WarningDark) }
            }
        }
    }
}

@Composable
internal fun ColumnScope.Applying(files: Int) {
    Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Spinner()
                Text("Rotating ${plural(files.toLong(), "file", "files")}…", style = CleaningLadyTheme.typography.title, maxLines = 1)
            }
            ClProgressBar(fraction = null)
            Text(
                "Turning pages and saving images · then the folder is rescanned",
                style = CleaningLadyTheme.typography.monoSmall,
                color = ClColors.TextSecondary,
            )
        }
    }
}

@Composable
internal fun ColumnScope.Checking(status: RotationStatus.Checking) {
    Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Spinner()
                Text("Checking page rotation…", style = CleaningLadyTheme.typography.title)
            }
            ClProgressBar(fraction = if (status.total > 0) status.done.toFloat() / status.total else null)
            Text("File ${minOf(status.done + 1, status.total)} of ${status.total}", style = CleaningLadyTheme.typography.monoSmall, color = ClColors.TextSecondary)
        }
    }
}

@Composable
internal fun ColumnScope.Empty(state: RotationState) {
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(ClColors.AccentTint), contentAlignment = Alignment.Center) {
                Icon(ClIcons.Check, contentDescription = null, tint = ClColors.Accent, modifier = Modifier.size(20.dp))
            }
            Text("No rotated pages found", style = CleaningLadyTheme.typography.title)
            Text(
                state.message ?: if (state.report != null) "Everything that was flagged is fixed." else "Every image and scanned PDF page looks upright.",
                style = CleaningLadyTheme.typography.bodySmall,
                color = ClColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 360.dp),
            )
        }
    }
}

@Composable
internal fun ColumnScope.NoDetector() {
    val uriHandler = LocalUriHandler.current
    val shape = ClShapes.Card
    Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.padding(top = 8.dp).widthIn(max = 520.dp).fillMaxWidth().clCard()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(36.dp).clip(ClShapes.IconTile).background(ClColors.InfoTint), contentAlignment = Alignment.Center) {
                Icon(ClIcons.RotateRight, contentDescription = null, tint = ClColors.InfoDark, modifier = Modifier.size(16.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Automatic rotation check needs Tesseract (free)", style = CleaningLadyTheme.typography.title)
                Text(
                    "Install it, then rescan the folder. On a Mac: brew install tesseract.",
                    style = CleaningLadyTheme.typography.bodySmall,
                    color = ClColors.TextSecondary,
                )
                ClLink("How to install", onClick = { runCatching { uriHandler.openUri(InstallUrl) } }, Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
internal fun ColumnScope.CheckOff(onTurnOn: () -> Unit) {
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Rotation wasn’t checked in this scan", style = CleaningLadyTheme.typography.title)
            Text("“Check page rotation” is off in the scan options.", style = CleaningLadyTheme.typography.bodySmall, color = ClColors.TextSecondary)
            SecondaryButton("Turn on and rescan", onClick = onTurnOn, size = ClButtonSize.Small, contentPadding = PaddingValues(horizontal = 16.dp))
        }
    }
}

@Composable
internal fun RotateConfirmDialog(confirm: RotationConfirmation, onAction: (RotationAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    // Enter rotates: the originals go to the Trash, so it can be undone.
    ClDialog(
        onDismiss = { onAction(RotationAction.CancelRotate) },
        modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
        onConfirm = { onAction(RotationAction.ConfirmRotate) },
        shape = ClShapes.Dialog,
        outerPadding = 32.dp,
    ) {
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(ClShapes.IconTile).background(ClColors.InfoTint), contentAlignment = Alignment.Center) {
                    Icon(ClIcons.RotateRight, contentDescription = null, tint = ClColors.InfoDark, modifier = Modifier.size(16.dp))
                }
                Text("Rotate ${plural(confirm.lines.size.toLong(), "file", "files")}?", style = typography.headline, fontSize = 20.sp, lineHeight = 28.sp)
            }
            Text(
                "PDF pages are turned without changing their content. Images are saved upright. The " +
                    "originals move to the Trash, so you can restore them.",
                style = typography.bodySmall,
                color = ClColors.TextMuted,
            )
            val listShape = ClShapes.Panel
            Column(
                Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(listShape).border(1.dp, ClColors.Border, listShape).verticalScroll(rememberScrollState()),
            ) {
                confirm.lines.forEachIndexed { index, line ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 40.dp).then(if (index > 0) Modifier.topLine(ClColors.Divider) else Modifier)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(line.name, style = typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(line.what, style = typography.caption, color = ClColors.TextSecondary, maxLines = 1)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                SecondaryButton("Cancel", onClick = { onAction(RotationAction.CancelRotate) })
                PrimaryButton("Rotate", onClick = { onAction(RotationAction.ConfirmRotate) })
            }
        }
    }
}
