package cleaninglady.feature.scanner

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClTerminalBackdrop
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClButtonStyle
import cleaninglady.core.designsystem.component.ClProgressBar
import cleaninglady.core.designsystem.component.ClTab
import cleaninglady.core.designsystem.component.ClVerticalScrollbar
import cleaninglady.core.designsystem.component.FileTypeIcon
import cleaninglady.core.designsystem.component.HashButton
import cleaninglady.core.designsystem.component.PrimaryButton
import cleaninglady.core.designsystem.component.SecondaryButton
import cleaninglady.core.designsystem.component.SectionLabel
import cleaninglady.core.designsystem.component.ClTooltip
import cleaninglady.core.designsystem.component.Tag
import cleaninglady.core.designsystem.component.ClTerminalBar
import cleaninglady.core.designsystem.component.ClTerminalBarLabel
import cleaninglady.core.designsystem.component.TagPadding
import cleaninglady.core.designsystem.component.bottomLine
import cleaninglady.core.designsystem.component.clCard
import cleaninglady.core.designsystem.component.clClickable
import cleaninglady.core.designsystem.component.fileTypeBadge
import cleaninglady.core.designsystem.component.keepVisible
import cleaninglady.core.designsystem.format.formatSize
import cleaninglady.core.designsystem.format.plural
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.folderName

private val ContentMaxWidth = 760.dp

/** The terminal look's panel over the photo: near-black at 88%, a faint cyan edge (as on the Dashboard). */
private val TerminalGlass = Color(0xFF080D0F).copy(alpha = 0.88f)
private val TerminalGlassEdge = Color(0xFF96DCEB).copy(alpha = 0.3f)
private val RotationMaxWidth = 1120.dp

/** [rotation]: the Rotation tab, which has its own view model. */
@Composable
fun ScannerScreen(
    state: ScannerState,
    onAction: (ScannerAction) -> Unit,
    modifier: Modifier = Modifier,
    rotation: RotationState = RotationState(),
    onRotationAction: (RotationAction) -> Unit = {},
) {
    val rotationTab = state.tab == ScannerTab.ROTATION && state.scan is ScannerScan.Finished
    // The Rotation tab needs room for its side panel (design: 1120 instead of 760).
    val maxWidth by animateDpAsState(if (rotationTab) RotationMaxWidth else ContentMaxWidth, tween(200), label = "width")
    // The dialogs cover the screen, so they share its box rather than following it in the caller's layout.
    Box(modifier.fillMaxSize()) {
        // The terminal Folder Scanner sits on the Dashboard's photo, in a glass panel like the Dashboard's
        // (30dp more on each side, so the content keeps its width); its cards keep their own fill.
        val terminal = ClColors.isTerminal
        if (terminal) ClTerminalBackdrop()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (terminal) Modifier else Modifier.background(ClColors.Background))
                .padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 24.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            val panel = if (terminal) {
                Modifier
                    .widthIn(max = maxWidth + 60.dp)
                    .background(TerminalGlass)
                    .border(1.dp, TerminalGlassEdge)
                    .padding(start = 30.dp, end = 30.dp, top = 24.dp, bottom = 28.dp)
            } else {
                Modifier.widthIn(max = maxWidth)
            }
            Column(panel.fillMaxWidth().fillMaxHeight()) {
                when (val scan = state.scan) {
                    ScannerScan.NotScanned -> NotScanned(onScan = { onAction(ScannerAction.ScanNow) })
                    is ScannerScan.Running -> Running(scan, state, onAction)
                    is ScannerScan.Finished -> Finished(scan, state, onAction, rotation, onRotationAction)
                }
            }
        }
        state.preview?.let { FilePreviewDialog(it, onAction) }
        state.compare?.let { DuplicateCompareDialog(it, onAction) }
        state.confirmTrash?.let { TrashConfirmDialog(it, onAction) }
        if (rotationTab && rotation.fullSize) RotationFullSize(rotation, onRotationAction)
        if (rotationTab) rotation.confirm?.let { RotateConfirmDialog(it, onRotationAction) }
    }
}

// --- Not scanned yet ---

@Composable
private fun NotScanned(onScan: () -> Unit) {
    Text("Not scanned yet", style = CleaningLadyTheme.typography.display)
    Text(
        "Scan the folder to identify every file in it by its content and find duplicates.",
        color = ClColors.TextSecondary,
        modifier = Modifier.padding(top = 12.dp),
    )
    PrimaryButton("Scan now", onClick = onScan, icon = ClIcons.Rescan, modifier = Modifier.padding(top = 24.dp))
}

// --- Screen 2: scanning ---

@Composable
private fun ColumnScope.Running(scan: ScannerScan.Running, state: ScannerState, onAction: (ScannerAction) -> Unit) {
    val folderName = folderName(state.folderPath.orEmpty())
    Text("Scanning…", style = CleaningLadyTheme.typography.display)
    // The terminal look's bar continues the Dashboard's "INITIATE SCAN": a dotted segment sweeps across it.
    if (ClColors.isTerminal) ClTerminalBar(Modifier.padding(top = 16.dp), sweeping = true)
    else ClProgressBar(fraction = null, modifier = Modifier.padding(top = 16.dp))
    Text(
        text = scan.currentFile?.let { "Reading $folderName/$it" } ?: "Starting…",
        style = CleaningLadyTheme.typography.monoSmall,
        color = ClColors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 10.dp),
    )
    CounterTiles(scan.counters, Modifier.padding(top = 20.dp))
    Column(Modifier.padding(top = 20.dp).weight(1f).fillMaxWidth().clCard()) {
        Box(
            modifier = Modifier.fillMaxWidth().height(40.dp).bottomLine(ClColors.Divider).padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) { SectionLabel("Detected") }
        FileList(scan.files, empty = "Looking for files…", selectedId = state.preview?.file?.id, onAction = onAction)
    }
    Row(Modifier.padding(top = 20.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
        SecondaryButton("Cancel", onClick = { onAction(ScannerAction.Cancel) })
        PrimaryButton("Show results so far", onClick = { onAction(ScannerAction.ShowResults) })
    }
}

// --- Screen 2b: scan finished ---

@Composable
private fun ColumnScope.Finished(
    scan: ScannerScan.Finished,
    state: ScannerState,
    onAction: (ScannerAction) -> Unit,
    rotation: RotationState,
    onRotationAction: (RotationAction) -> Unit,
) {
    val typography = CleaningLadyTheme.typography
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutcomeBadge(scan.outcome)
        Text(
            when (scan.outcome) {
                ScanOutcome.COMPLETED -> "Scan complete"
                ScanOutcome.STOPPED -> "Scan stopped"
                ScanOutcome.FAILED -> "Scan failed"
            },
            style = typography.display,
        )
    }
    if (ClColors.isTerminal) {
        // Lit when the scan completed; a click scans the folder again.
        ClTerminalBar(Modifier.padding(top = 16.dp), lit = scan.outcome == ScanOutcome.COMPLETED, onClick = { onAction(ScannerAction.ScanNow) }) {
            ClTerminalBarLabel("Rescan")
        }
    } else {
        ClProgressBar(
            fraction = 1f,
            color = if (scan.outcome == ScanOutcome.COMPLETED) ClColors.AccentFill else ClColors.BorderStrong,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
    Text(
        text = when (scan.outcome) {
            ScanOutcome.COMPLETED -> "Finished ${scan.finishedLabel} · ${state.folderPath}"
            ScanOutcome.STOPPED -> "Stopped ${scan.finishedLabel} · ${state.folderPath} · only part of the folder was read"
            ScanOutcome.FAILED -> "Failed ${scan.finishedLabel} · ${state.folderPath} · only part of the folder was read"
        },
        style = typography.monoSmall,
        color = ClColors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 10.dp),
    )
    CounterTiles(
        counters = scan.counters,
        modifier = Modifier.padding(top = 20.dp),
        onClick = { onAction(ScannerAction.SelectTab(ScannerTab.ALL_FILES)) },
        duplicates = scan.duplicates.takeIf { it.groups.isNotEmpty() },
        onDuplicatesClick = { onAction(ScannerAction.SelectTab(ScannerTab.DUPLICATES)) },
        alreadyHave = scan.alreadyHave,
        onlyAlreadyHave = scan.onlyAlreadyHave,
        onAlreadyHaveClick = { onAction(ScannerAction.ToggleAlreadyHave) },
    )
    state.trashReport?.let { report ->
        TrashReportBanner(report, onDismiss = { onAction(ScannerAction.DismissTrashReport) }, modifier = Modifier.padding(top = 16.dp))
    }
    scan.unreadable?.let { unreadable ->
        UnreadableBanner(
            unreadable = unreadable,
            expanded = state.showUnreadableFiles,
            onToggle = { onAction(ScannerAction.ToggleUnreadableFiles) },
            modifier = Modifier.padding(top = 16.dp),
        )
    }
    Column(Modifier.padding(top = 16.dp).weight(1f).heightIn(min = 180.dp).fillMaxWidth().clCard()) {
        Row(Modifier.fillMaxWidth().height(44.dp).bottomLine(ClColors.Border).padding(horizontal = 8.dp)) {
            ClTab(
                if (scan.onlyAlreadyHave) "Already have" else "All files",
                selected = state.tab == ScannerTab.ALL_FILES,
                onClick = { onAction(ScannerAction.SelectTab(ScannerTab.ALL_FILES)) },
                horizontalPadding = 12.dp,
            ) { CountTag(scan.files.size.toString(), state.tab == ScannerTab.ALL_FILES) }
            // No duplicates, no Duplicates tab.
            if (scan.duplicates.groups.isNotEmpty()) {
                ClTab(
                    "Duplicates",
                    selected = state.tab == ScannerTab.DUPLICATES,
                    onClick = { onAction(ScannerAction.SelectTab(ScannerTab.DUPLICATES)) },
                    horizontalPadding = 12.dp,
                ) { CountTag(plural(scan.duplicates.groups.size.toLong(), "group", "groups"), state.tab == ScannerTab.DUPLICATES) }
            }
            ClTab(
                "Rotation",
                selected = state.tab == ScannerTab.ROTATION,
                onClick = { onAction(ScannerAction.SelectTab(ScannerTab.ROTATION)) },
                horizontalPadding = 12.dp,
            ) { CountTag(rotationCount(rotation), state.tab == ScannerTab.ROTATION) }
        }
        when (state.tab) {
            ScannerTab.ALL_FILES -> FileList(
                scan.files,
                empty = if (scan.onlyAlreadyHave) {
                    "None of these files is in the archive, filed before or in another scanned folder."
                } else {
                    "No readable files in this folder."
                },
                selectedId = state.preview?.file?.id,
                onAction = onAction,
            )
            ScannerTab.DUPLICATES -> DuplicatesTab(scan.duplicates, state, onAction)
            ScannerTab.ROTATION -> RotationTab(rotation, onRotationAction)
        }
    }
}

@Composable
private fun OutcomeBadge(outcome: ScanOutcome) {
    val (background, icon, tint) = when (outcome) {
        ScanOutcome.COMPLETED -> Triple(ClColors.AccentFill, ClIcons.Check, ClColors.OnAccent)
        ScanOutcome.STOPPED -> Triple(ClColors.WarningTint, ClIcons.Warning, ClColors.Warning)
        ScanOutcome.FAILED -> Triple(ClColors.DangerTintStrong, ClIcons.Warning, ClColors.DangerText)
    }
    Box(Modifier.size(34.dp).clip(CircleShape).background(background), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (outcome == ScanOutcome.COMPLETED) 16.dp else 18.dp))
    }
}

/** A list tab's count: accent on the selected tab. */
@Composable
private fun CountTag(count: String, selected: Boolean) {
    Tag(
        count,
        background = if (selected) ClColors.AccentTint else ClColors.NeutralPill,
        color = if (selected) ClColors.AccentDark else ClColors.TextMuted,
        padding = PaddingValues(horizontal = 7.dp, vertical = 1.dp),
    )
}

// --- Counter tiles ---

private class TileColors(val background: Color, val border: Color, val label: Color, val value: Color)

private val PlainTile: TileColors @Composable get() = TileColors(ClColors.Surface, ClColors.Border, ClColors.TextSecondary, ClColors.Text)
private val HighlightTile: TileColors @Composable get() = TileColors(ClColors.AccentTint, ClColors.Accent, ClColors.AccentDark, ClColors.AccentDark)
private val DuplicatesTile: TileColors @Composable get() = TileColors(ClColors.DuplicateTint, ClColors.Duplicate, ClColors.DuplicateText, ClColors.DuplicateDark)

/** Outlined while the list shows only these files. */
@Composable
private fun alreadyHaveTile(active: Boolean) =
    TileColors(ClColors.SuccessTint, if (active) ClColors.Success else ClColors.Border, ClColors.SuccessText, ClColors.SuccessText)

/**
 * [onClick] makes the plain tiles clickable (2b). [duplicates] adds the purple tile, [alreadyHave] the green one,
 * which shows only those files in the list (or all again).
 */
@Composable
private fun CounterTiles(
    counters: Counters,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    duplicates: Duplicates? = null,
    onDuplicatesClick: () -> Unit = {},
    alreadyHave: AlreadyHave? = null,
    onlyAlreadyHave: Boolean = false,
    onAlreadyHaveClick: () -> Unit = {},
) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (counters.firstScan) {
            Tile("Discovered files", counters.files.toString(), HighlightTile, onClick)
        } else {
            Tile("Known files", counters.knownFiles.toString(), PlainTile, onClick)
            if (counters.newFiles > 0) Tile("New files discovered", counters.newFiles.toString(), HighlightTile, onClick)
        }
        Tile("Total size", formatSize(counters.bytes), PlainTile, onClick)
        if (duplicates != null) {
            Tile(
                label = "Duplicates · same hash",
                value = plural(duplicates.fileCount.toLong(), "file", "files"),
                colors = DuplicatesTile,
                onClick = onDuplicatesClick,
                hover = ClColors.DuplicateTintHover,
                subtitle = "${plural(duplicates.groups.size.toLong(), "group", "groups")} · ${formatSize(duplicates.reclaimableBytes)} to free",
            )
        }
        if (alreadyHave != null) {
            Tile(
                label = if (onlyAlreadyHave) "Already have · shown" else "Already have",
                value = plural(alreadyHave.files.toLong(), "file", "files"),
                colors = alreadyHaveTile(onlyAlreadyHave),
                // Nothing to show: no click, unless it is on and turns off.
                onClick = onAlreadyHaveClick.takeIf { alreadyHave.files > 0 || onlyAlreadyHave },
                hover = ClColors.SuccessTintHover,
                subtitle = alreadyHave.summary,
            )
        }
    }
}

@Composable
private fun RowScope.Tile(
    label: String,
    value: String,
    colors: TileColors,
    onClick: (() -> Unit)?,
    hover: Color? = null,
    subtitle: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = ClShapes.Card
    val typography = CleaningLadyTheme.typography
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .then(if (onClick != null) Modifier.clClickable(interaction, cornerRadius = 12.dp, onClick = onClick) else Modifier)
            .clip(shape)
            .background(if (hovered && hover != null) hover else colors.background)
            .background(if (hovered && hover == null) ClColors.HoverOverlay else Color.Transparent)
            .border(1.dp, colors.border, shape)
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
    ) {
        Text(label, style = typography.caption, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = typography.counter, color = colors.value, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
        if (subtitle != null) Text(subtitle, style = typography.caption, color = colors.label)
    }
}

// --- Unreadable files ---

@Composable
private fun UnreadableBanner(unreadable: Unreadable, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val typography = CleaningLadyTheme.typography
    val shape = ClShapes.Card
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ClColors.WarningTint)
            .border(1.dp, ClColors.WarningBorder, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ClIcons.Warning, contentDescription = null, tint = ClColors.Warning, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${plural(unreadable.count.toLong(), "file", "files")} couldn’t be read",
                    style = typography.title,
                    color = ClColors.WarningDark,
                )
                Text("${unreadable.reason}. They were skipped.", style = typography.bodySmall, color = ClColors.Warning)
            }
            ClButton(if (expanded) "Hide files" else "Show files", onToggle, style = ClButtonStyle.Warning, size = ClButtonSize.Small)
        }
        if (expanded) {
            Column(Modifier.padding(start = 36.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                unreadable.paths.forEach { Text(it, style = typography.monoCaption, color = ClColors.WarningDark) }
            }
        }
    }
}

// --- File list (2 and 2b "All files") ---

/** Clicking a row opens its preview; [selectedId] is the previewed file, kept in view as the arrow keys move. */
@Composable
private fun ColumnScope.FileList(files: List<FileRow>, empty: String, selectedId: Long?, onAction: (ScannerAction) -> Unit) {
    if (files.isEmpty()) {
        Text(empty, style = CleaningLadyTheme.typography.bodySmall, color = ClColors.TextSecondary, modifier = Modifier.padding(16.dp))
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(selectedId) {
        val index = files.indexOfFirst { it.id == selectedId }
        if (index >= 0) listState.keepVisible(index)
    }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(files, key = { it.id }) { file ->
                FileRowItem(file, selected = file.id == selectedId, onClick = { onAction(ScannerAction.OpenPreview(file.id)) })
            }
        }
        ClVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun FileRowItem(file: FileRow, selected: Boolean, onClick: () -> Unit) {
    val badge = fileTypeBadge(file.type, file.extension, file.extensionMismatch)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            // The list clips a focus ring; the selection shows as the accent tint instead.
            .clClickable(interaction, focusRing = false, selected = selected, onClick = onClick)
            .background(if (selected) ClColors.AccentTint else if (hovered) ClColors.HoverOverlay else Color.Transparent)
            .bottomLine(ClColors.Divider)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileTypeIcon(badge.label, badge.color)
        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (file.isNew) Tag("New", ClColors.AccentTint, ClColors.AccentDark, padding = TagPadding.Row)
        if (file.extensionMismatch) Tag("Extension mismatch", ClColors.WarningTint, ClColors.Warning, padding = TagPadding.Row)
        if (file.duplicate) Tag("Duplicate", ClColors.DuplicateTint, ClColors.DuplicateText, padding = TagPadding.Row)
        file.known?.let { known ->
            ClTooltip(known.path) { Tag(known.label, ClColors.SuccessTint, ClColors.SuccessText, padding = TagPadding.Row) }
        }
        HashButton(file.fileHash.value)
        Text(
            formatSize(file.size),
            style = CleaningLadyTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = ClColors.TextSecondary,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(64.dp),
        )
    }
}

// --- Duplicates tab ---

// --- Move to Trash: confirmation and result ---

// --- Previews ---

@Preview
@Composable
private fun ScanningPreview() {
    CleaningLadyTheme {
        ScannerScreen(SampleScannerData.scanning, onAction = {})
    }
}

@Preview
@Composable
private fun CompletePreview() {
    CleaningLadyTheme {
        ScannerScreen(SampleScannerData.complete, onAction = {})
    }
}

@Preview
@Composable
private fun DuplicatesPreview() {
    CleaningLadyTheme {
        ScannerScreen(SampleScannerData.complete.copy(tab = ScannerTab.DUPLICATES), onAction = {})
    }
}

@Preview
@Composable
private fun RotationPreview() {
    CleaningLadyTheme {
        ScannerScreen(SampleScannerData.complete.copy(tab = ScannerTab.ROTATION), onAction = {}, rotation = SampleScannerData.rotation)
    }
}

@Preview
@Composable
private fun NotScannedPreview() {
    CleaningLadyTheme {
        ScannerScreen(ScannerState(folderPath = "~/Documents/Inbox"), onAction = {})
    }
}
