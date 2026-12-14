package cleaninglady.feature.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.clCorner
import cleaninglady.core.designsystem.component.CheckboxRow
import cleaninglady.core.designsystem.component.ClLink
import cleaninglady.core.designsystem.component.ClTerminalBackdrop
import cleaninglady.core.designsystem.component.ClVerticalScrollbar
import cleaninglady.core.designsystem.component.LabeledListCard
import cleaninglady.core.designsystem.component.PrimaryButton
import cleaninglady.core.designsystem.component.SectionLabel
import cleaninglady.core.designsystem.component.Tag
import cleaninglady.core.designsystem.component.clCard
import cleaninglady.core.designsystem.component.clClickable
import cleaninglady.core.designsystem.format.formatSize
import cleaninglady.core.designsystem.format.plural
import cleaninglady.core.designsystem.icon.ClIcons

private val ContentMaxWidth = 640.dp
private val OptionsColumnMinWidth = 280.dp
private val OptionsGap = 24.dp

@Composable
fun DashboardScreen(
    state: DashboardState,
    onAction: (DashboardAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val folder = state.folder
    // The terminal look has its own folder screen, over a photo; "Choose folder" keeps its card, on the photo.
    // Neither shows the scan options or the recent folders.
    val terminal = ClColors.isTerminal
    if (terminal && folder != null) {
        TerminalDashboard(folder, onAction, modifier)
        return
    }
    val scrollState = rememberScrollState()
    BoxWithConstraints(modifier.fillMaxSize().background(ClColors.Background)) {
        if (terminal) ClTerminalBackdrop()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .heightIn(min = maxHeight)
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                if (folder == null) {
                    ChooseFolderCard(onChoose = { onAction(DashboardAction.ChooseFolder) })
                } else {
                    FolderCard(folder, onAction)
                }
                if (!terminal) OptionsAndRecent(state, onAction)
            }
        }
        ClVerticalScrollbar(scrollState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

// --- Screen 1: no folder yet ---

@Composable
private fun ChooseFolderCard(onChoose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ClShapes.Hero)
            .background(ClColors.Surface)
            .dashedBorder(ClColors.BorderStrong, width = 2.dp, radius = clCorner(16.dp))
            .padding(start = 32.dp, end = 32.dp, top = 46.dp, bottom = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconTile(size = 72.dp, radius = 16.dp) {
            Icon(ClIcons.FolderUpload, contentDescription = null, tint = ClColors.Accent, modifier = Modifier.size(32.dp))
        }
        Text(
            "Choose an input folder",
            style = CleaningLadyTheme.typography.headline,
            modifier = Modifier.padding(top = 18.dp),
        )
        Text(
            "Drop a folder here or pick one. Every file inside is identified by its content, " +
                "not just its extension. Files are read locally.",
            color = ClColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp).widthIn(max = 440.dp),
        )
        PrimaryButton(
            text = "Choose folder…",
            onClick = onChoose,
            contentPadding = PaddingValues(horizontal = 22.dp),
            modifier = Modifier.padding(top = 26.dp),
        )
    }
}

// --- Screen 1b: folder selected ---

@Composable
private fun FolderCard(folder: SelectedFolder, onAction: (DashboardAction) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clCard(radius = 16.dp).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(size = 56.dp, radius = 12.dp) {
                Icon(ClIcons.Folder, contentDescription = null, tint = ClColors.Accent, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        folder.path,
                        style = CleaningLadyTheme.typography.monoTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                    )
                    ClLink("Change", onClick = { onAction(DashboardAction.ChangeFolder) }, Modifier.alignByBaseline())
                }
                Text(scanText(folder.scan), style = CleaningLadyTheme.typography.bodySmall, color = ClColors.TextSecondary)
            }
            val scanning = folder.scan is ScanInfo.Running
            PrimaryButton(
                if (scanning) "Scanning…" else "Scan now",
                // While scanning it opens the scanner screen.
                onClick = { onAction(DashboardAction.ScanNow) },
                icon = ClIcons.Rescan,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Needs attention")
            if (folder.attention.isEmpty() && folder.scan is ScanInfo.Finished) {
                Text(
                    "Nothing needs attention. Every file is unique and readable.",
                    style = CleaningLadyTheme.typography.bodySmall,
                    color = ClColors.TextSecondary,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            folder.attention.forEach { item ->
                AttentionRow(item, onClick = { onAction(DashboardAction.ReviewAttention(item)) })
            }
        }
    }
}

private class AttentionStyle(val background: Color, val dot: Color, val title: Color, val detail: Color)

@Composable
private fun AttentionItem.style() = when (this) {
    is AttentionItem.Duplicates -> AttentionStyle(ClColors.DuplicateTint, ClColors.Duplicate, ClColors.DuplicateDark, ClColors.DuplicateText)
    is AttentionItem.ExtensionMismatches -> AttentionStyle(ClColors.WarningTint, ClColors.WarningDot, ClColors.WarningDark, ClColors.Warning)
    is AttentionItem.Unreadable -> AttentionStyle(ClColors.NeutralTint, ClColors.IconMuted, ClColors.TextMuted, ClColors.TextSecondary)
}

@Composable
private fun AttentionRow(item: AttentionItem, onClick: () -> Unit) {
    val style = item.style()
    val (title, detail, action) = attentionText(item)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val typography = CleaningLadyTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clClickable(interaction, cornerRadius = 10.dp, onClick = onClick)
            .clip(ClShapes.Panel)
            .background(style.background)
            .background(if (hovered) ClColors.HoverOverlay else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(ClShapes.Swatch).background(style.dot))
        Text(title, style = typography.title, color = style.title)
        Text(detail, style = typography.bodySmall, color = style.detail, modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(action, style = typography.bodySmall, fontWeight = FontWeight.SemiBold, color = style.title)
            Icon(ClIcons.ArrowRight, contentDescription = null, tint = style.title, modifier = Modifier.size(14.dp))
        }
    }
}

/** A "Needs attention" line's title, detail and action. */
internal fun attentionText(item: AttentionItem): Triple<String, String, String> = when (item) {
    is AttentionItem.Duplicates -> Triple(
        plural(item.groupCount, "duplicate group", "duplicate groups"),
        "${item.fileCount} files · ${formatSize(item.reclaimableBytes)} to free",
        "Review",
    )
    is AttentionItem.ExtensionMismatches -> Triple(
        plural(item.count, "extension mismatch", "extension mismatches"),
        if (item.count == 1L) "${item.example.fileName} is a ${item.example.detectedType}" else "Content doesn’t match the name",
        "Review",
    )
    is AttentionItem.Unreadable -> Triple(plural(item.count, "unreadable file", "unreadable files"), item.reason, "Show")
}

// --- Shared by 1 and 1b ---

@Composable
private fun OptionsAndRecent(state: DashboardState, onAction: (DashboardAction) -> Unit) {
    val options: @Composable (Modifier) -> Unit = { modifier ->
        LabeledListCard("Scan options", modifier) {
            CheckboxRow("Include subfolders", state.scanOptions.includeSubfolders, { onAction(DashboardAction.ToggleIncludeSubfolders) })
            CheckboxRow("Skip hidden files", state.scanOptions.skipHiddenFiles, { onAction(DashboardAction.ToggleSkipHiddenFiles) })
        }
    }
    val recent: @Composable (Modifier) -> Unit = { modifier ->
        LabeledListCard("Recent folders", modifier) {
            state.recentFolders.forEach { folder ->
                RecentFolderRow(
                    folder = folder,
                    isCurrent = folder.id == state.folder?.id,
                    onClick = { onAction(DashboardAction.SelectRecentFolder(folder.id)) },
                )
            }
        }
    }
    // CSS grid `repeat(auto-fit, minmax(280px, 1fr))`: two columns when both fit, otherwise stacked.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= OptionsColumnMinWidth * 2 + OptionsGap) {
            Row(horizontalArrangement = Arrangement.spacedBy(OptionsGap), verticalAlignment = Alignment.Top) {
                options(Modifier.weight(1f))
                recent(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(OptionsGap)) {
                options(Modifier)
                recent(Modifier)
            }
        }
    }
}

@Composable
private fun RecentFolderRow(folder: RecentFolder, isCurrent: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clClickable(interaction, selected = isCurrent, onClick = onClick)
            .background(if (hovered) ClColors.SurfaceSubtle else Color.Transparent)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ClIcons.Folder, contentDescription = null, tint = ClColors.TextSecondary, modifier = Modifier.size(18.dp))
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                folder.path,
                style = CleaningLadyTheme.typography.mono,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isCurrent) Tag("Current", background = ClColors.AccentTint, color = ClColors.AccentDark)
        }
        Text(folder.lastUsedLabel, style = CleaningLadyTheme.typography.caption, color = ClColors.TextSecondary)
    }
}

@Composable
private fun IconTile(size: Dp, radius: Dp, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier.size(size).clip(RoundedCornerShape(clCorner(radius))).background(ClColors.AccentTint),
        contentAlignment = Alignment.Center,
    ) { content() }
}

private fun Modifier.dashedBorder(color: Color, width: Dp, radius: Dp) = drawBehind {
    val stroke = width.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(stroke / 2, stroke / 2),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(radius.toPx() - stroke / 2),
        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * stroke, 3 * stroke))),
    )
}

// --- Formatting ---

internal fun scanText(scan: ScanInfo): String = when (scan) {
    ScanInfo.Never -> "Not scanned yet"
    is ScanInfo.Running -> "Scanning… ${plural(scan.filesFound.toLong(), "file", "files")} found"
    is ScanInfo.Finished -> {
        val contents = "${plural(scan.fileCount, "file", "files")} · ${formatSize(scan.totalBytes)}"
        when (scan.outcome) {
            ScanOutcome.COMPLETED -> "Last scanned ${scan.whenLabel} · $contents"
            ScanOutcome.STOPPED -> "Last scan stopped ${scan.whenLabel} · $contents so far"
            ScanOutcome.FAILED -> "Last scan failed ${scan.whenLabel} · $contents so far"
        }
    }
}

// --- Previews ---

@Preview
@Composable
private fun ChooseFolderPreview() {
    CleaningLadyTheme {
        DashboardScreen(DashboardState(recentFolders = SampleDashboardData.recentFolders), onAction = {})
    }
}

@Preview
@Composable
private fun FolderSelectedPreview() {
    CleaningLadyTheme {
        DashboardScreen(
            DashboardState(folder = SampleDashboardData.inbox, recentFolders = SampleDashboardData.recentFolders),
            onAction = {},
        )
    }
}
