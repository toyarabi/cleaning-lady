package cleaninglady.feature.extraction

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.clScreenBackground
import cleaninglady.core.designsystem.component.CheckableTable
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClButtonStyle
import cleaninglady.core.designsystem.component.ClDivider
import cleaninglady.core.designsystem.component.ClLink
import cleaninglady.core.designsystem.component.ClTooltip
import cleaninglady.core.designsystem.component.FileCell
import cleaninglady.core.designsystem.component.FileKindColors
import cleaninglady.core.designsystem.component.FilterDot
import cleaninglady.core.designsystem.component.FilterIcon
import cleaninglady.core.designsystem.component.ListKeys
import cleaninglady.core.designsystem.component.ListSidebar
import cleaninglady.core.designsystem.component.LocalMagnifier
import cleaninglady.core.designsystem.component.ProgressRing
import cleaninglady.core.designsystem.component.QuickLookCallbacks
import cleaninglady.core.designsystem.component.QuickLookOverlay
import cleaninglady.core.designsystem.component.RunBanner
import cleaninglady.core.designsystem.component.RunningPill
import cleaninglady.core.designsystem.component.RunCardHeader
import cleaninglady.core.designsystem.component.RunProgress
import cleaninglady.core.designsystem.component.SectionLabel
import cleaninglady.core.designsystem.component.SideCard
import cleaninglady.core.designsystem.component.SidebarFilterRow
import cleaninglady.core.designsystem.component.SortHeader
import cleaninglady.core.designsystem.component.WarningNote
import cleaninglady.core.designsystem.component.listScreenKey
import cleaninglady.core.designsystem.format.formatSize
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.ExtractionMethod
import kotlin.math.roundToInt

private val SidebarWidth = 232.dp
internal val DetailWidth = 320.dp
private val ContentColumn = 118.dp
private val KindColumn = 96.dp
private val SizeColumn = 64.dp
private val ModifiedColumn = 100.dp

@Composable
fun ExtractionScreen(
    state: ExtractionState,
    onAction: (ExtractionAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Shift is held: a click on a checkbox checks the range, a "Select…" entry adds.
    var shiftHeld by remember { mutableStateOf(false) }
    val magnifier = LocalMagnifier.current
    Row(
        modifier
            .fillMaxSize()
            .clScreenBackground(glass = true)
            // The list screens' keys (listScreenKey).
            .onPreviewKeyEvent { event ->
                shiftHeld = event.isShiftPressed
                event.type == KeyEventType.KeyDown && listScreenKey(
                    event,
                    state.quickLook,
                    hasChecks = state.checkedIds.isNotEmpty(),
                    magnifier,
                    ListKeys(
                        onCheck = { onAction(ExtractionAction.Check(it)) },
                        onSelectPrevious = { onAction(ExtractionAction.SelectPrevious) },
                        onSelectNext = { onAction(ExtractionAction.SelectNext) },
                        onToggleLeftOut = { state.detail?.row?.id?.let { onAction(ExtractionAction.ToggleLeftOut(it)) } },
                        onToggleQuickLook = { onAction(ExtractionAction.ToggleQuickLook) },
                        onCloseQuickLook = { onAction(ExtractionAction.CloseQuickLook) },
                        onToggleQuickLookText = { onAction(ExtractionAction.ToggleQuickLookText) },
                    ),
                )
            },
    ) {
        Sidebar(state, onAction)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            FileTable(state, onAction, shiftHeld, Modifier.fillMaxSize())
            val quickLook = state.quickLook
            val row = state.detail?.row
            if (quickLook != null && row != null) {
                QuickLookOverlay(
                    quickLook,
                    details = "${row.kind.label} · ${formatSize(row.size)}",
                    callbacks = QuickLookCallbacks(
                        onClose = { onAction(ExtractionAction.CloseQuickLook) },
                        onToggleText = { onAction(ExtractionAction.ToggleQuickLookText) },
                        onShowPage = { onAction(ExtractionAction.ShowQuickLookPage(it)) },
                    ),
                )
            }
        }
        state.detail?.let { DetailPanel(it, state.panel.supportedTypes, onAction) }
    }
}

// --- Sidebar: extraction card, type filters, flags ---

@Composable
private fun Sidebar(state: ExtractionState, onAction: (ExtractionAction) -> Unit) {
    ListSidebar {
        ExtractionCard(state.panel, onAction)
        SectionLabel("Detected types", Modifier.padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 8.dp))
        state.categories.forEach { c ->
            SidebarFilterRow(
                label = c.label,
                count = c.count,
                selected = state.filter == c.filter,
                onClick = { onAction(ExtractionAction.Open(c.filter)) },
                leading = { FilterDot(categoryDot(c.filter)) },
            )
        }
        ClDivider(Modifier.padding(horizontal = 10.dp, vertical = 14.dp))
        SectionLabel("Flags", Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp))
        SidebarFilterRow(
            label = "Extension mismatch",
            count = state.mismatchCount,
            selected = state.filter == FileFilter.Mismatches,
            onClick = { onAction(ExtractionAction.Open(FileFilter.Mismatches)) },
            color = ClColors.Warning,
            selectedBackground = ClColors.WarningTint,
            hoverBackground = ClColors.WarningTint,
            leading = { FilterIcon(ClIcons.Warning, ClColors.Warning) },
        )
        SidebarFilterRow(
            label = "Left out",
            count = state.leftOutCount,
            selected = state.filter == FileFilter.LeftOut,
            onClick = { onAction(ExtractionAction.Open(FileFilter.LeftOut)) },
            color = ClColors.TextSecondary,
            leading = { FilterIcon(ClIcons.LeftOut, ClColors.TextSecondary) },
        )
    }
}

@Composable
private fun ExtractionCard(panel: ExtractionPanel, onAction: (ExtractionAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    SideCard {
        RunCardHeader("Content extraction", panelSummary(panel))
        if (panel.supportedFiles > 0) ExtractionRing(panel)
        panel.problem?.let { WarningNote("Some files were skipped: $it. They’ll be tried again next time.") }
        val run = panel.run
        when {
            // The file being read is named in the bar over the list.
            run != null -> RunProgress(runLabel(run), run.fraction, run.currentFile, showFile = false) { onAction(ExtractionAction.Stop) }
            panel.checkedFiles > 0 -> CheckedAction(panel, onAction)
            panel.supportedFiles > 0 -> {
                val (label, action) = when {
                    panel.extractedFiles == 0 -> "Start extraction" to ExtractionAction.ExtractAll
                    panel.remainingFiles > 0 -> "Extract remaining ${panel.remainingFiles}" to ExtractionAction.ExtractAll
                    else -> "Re-run extraction" to ExtractionAction.ExtractAllAgain
                }
                ClButton(
                    label,
                    onClick = { onAction(action) },
                    modifier = Modifier.fillMaxWidth(),
                    style = ClButtonStyle.Primary,
                    size = ClButtonSize.Field,
                    icon = ClIcons.Sparkle,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                )
            }
        }
    }
}

/** How far the files the filter shows are: extracted, then queued or being read. */
@Composable
private fun ExtractionRing(panel: ExtractionPanel) {
    val total = panel.supportedFiles.toFloat()
    val done = panel.extractedFiles / total
    ProgressRing(
        done = done,
        pending = (panel.extractedFiles + panel.pendingFiles) / total,
        percent = "${(done * 100).roundToInt()}%",
        count = "${panel.extractedFiles}/${panel.supportedFiles}",
        description = buildString {
            append("${panel.extractedFiles} of ${panel.supportedFiles} files extracted")
            if (panel.pendingFiles > 0) append(" · ${panel.pendingFiles} in the queue")
        },
        modifier = Modifier.fillMaxWidth().wrapContentWidth().padding(vertical = 2.dp),
    )
}

private fun runLabel(run: RunProgress) = "Extracting ${run.position} of ${run.total}"

/** The card's button while files are checked: it works on those, wherever the filter is. */
@Composable
private fun CheckedAction(panel: ExtractionPanel, onAction: (ExtractionAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    val usable = panel.checkedSupported > 0
    val (label, action) = when {
        !usable -> "Extract selected ${panel.checkedFiles}" to ExtractionAction.ExtractAll
        panel.checkedRemaining > 0 -> "Extract selected ${panel.checkedSupported}" to ExtractionAction.ExtractAll
        else -> "Re-run selected ${panel.checkedSupported}" to ExtractionAction.ExtractAllAgain
    }
    ClButton(
        label,
        onClick = { onAction(action) },
        modifier = Modifier.fillMaxWidth(),
        style = ClButtonStyle.Primary,
        size = ClButtonSize.Field,
        icon = ClIcons.Sparkle,
        enabled = usable,
        contentPadding = PaddingValues(horizontal = 12.dp),
    )
    Text(checkedNote(panel), style = typography.caption.copy(lineHeight = 17.sp), color = if (usable) ClColors.TextSecondary else ClColors.Warning)
    // Some of the checked files already have text: extracting skips them, a re-run is the second step.
    if (usable && panel.checkedRemaining in 1 until panel.checkedSupported) {
        ClLink("Re-run all ${panel.checkedSupported} instead", onClick = { onAction(ExtractionAction.ExtractAllAgain) })
    }
}

private fun checkedNote(panel: ExtractionPanel): String = when {
    panel.checkedSupported == 0 ->
        "None of the ${panel.checkedFiles} checked files is a type extraction reads (${panel.supportedTypes}). Uncheck them or check others."
    panel.checkedRemaining == 0 ->
        "Replaces the extracted text of ${panel.checkedSupported} files. Other files keep theirs."
    else -> buildString {
        append("Only the ${panel.checkedFiles} checked files")
        if (panel.checkedRemaining < panel.checkedSupported) append(" · ${panel.checkedRemaining} not extracted yet, the others are skipped")
        if (panel.checkedLarge > 0) append(" · ${panel.checkedLarge} over 20 MB, their OCR takes long")
    }
}

/** About the files the filter shows: "Images: 12 of 16 files can be extracted…". */
private fun panelSummary(panel: ExtractionPanel): String {
    if (panel.checkedFiles > 0) return "${panel.checkedFiles} ${if (panel.checkedFiles == 1) "file" else "files"} checked."
    val scope = panel.filterLabel?.let { "$it: " }.orEmpty()
    return when {
        panel.totalFiles == 0 && panel.filterLabel == null -> "No files yet. Scan the folder first."
        panel.totalFiles == 0 -> "${scope}no files."
        panel.supportedFiles == 0 ->
            "${scope}none of the ${panel.totalFiles} files is a type extraction reads. It reads ${panel.supportedTypes} files."
        panel.extractedFiles == 0 ->
            "$scope${panel.supportedFiles} of ${panel.totalFiles} files can be extracted. Extraction reads the text in ${panel.supportedTypes} files."
        panel.remainingFiles > 0 ->
            "$scope${panel.extractedFiles} of ${panel.supportedFiles} files extracted, ${panel.remainingFiles} not yet."
        else -> "${scope}all ${panel.supportedFiles} files that can be extracted are done."
    }.replaceFirstChar { it.uppercase() }
}

@Composable
private fun categoryDot(filter: FileFilter): Color = when (filter) {
    FileFilter.All -> ClColors.Text
    FileFilter.Mismatches -> ClColors.Warning
    FileFilter.LeftOut -> ClColors.IconMuted
    is FileFilter.Category -> when (filter.category) {
        FileCategory.DOCUMENTS -> ClColors.Accent
        FileCategory.IMAGES -> FileKindColors.Image
        FileCategory.TEXT -> if (ClColors.isDark) FileKindColors.TextFilterDark else FileKindColors.TextFilterLight
        FileCategory.ARCHIVES -> FileKindColors.Archive
        FileCategory.AUDIO_VIDEO -> FileKindColors.Media
        FileCategory.UNKNOWN -> ClColors.TextSecondary
    }
}

// --- File table ---

@Composable
private fun FileTable(state: ExtractionState, onAction: (ExtractionAction) -> Unit, shiftHeld: Boolean, modifier: Modifier) {
    val cell = CleaningLadyTheme.typography.bodySmall.copy(color = ClColors.TextMuted)
    CheckableTable(
        rows = state.rows,
        key = { it.id },
        file = { FileCell(it.name, it.type, it.extension, it.extensionMismatch, it.leftOut) },
        selected = state.detail?.row?.id,
        checked = state.checkedIds,
        checkedTotal = state.checkedIds.size,
        checkedOutside = state.checkedOutside,
        selectMenu = state.selectMenu,
        shiftHeld = shiftHeld,
        count = { if (it == 1) "1 file" else "$it files" },
        emptyText = if (state.fileCount == 0) "No files yet. Scan the folder first." else "No files match this filter.",
        focus = remember { FocusRequester() },
        takeFocus = true,
        onCheck = { onAction(ExtractionAction.Check(it)) },
        onSelect = { onAction(ExtractionAction.SelectFile(it)) },
        onShowAll = { onAction(ExtractionAction.Open(FileFilter.All)) },
        onLeaveOutChecked = { onAction(ExtractionAction.LeaveOutChecked) },
        onToggleLeftOut = { onAction(ExtractionAction.ToggleLeftOut(it)) },
        modifier = modifier,
        pinned = state.panel.run?.let { run ->
            { jumpTo ->
                RunBanner(runLabel(run), run.currentFile, run.nextFile, onJump = run.currentId?.let { id -> { jumpTo(id) } })
            }
        },
        nameTrailing = { row ->
            if (row.extensionMismatch) {
                ClTooltip("Extension mismatch") {
                    Icon(ClIcons.Warning, contentDescription = "Extension mismatch", tint = ClColors.Warning, modifier = Modifier.size(16.dp))
                }
            }
        },
        header = { header ->
            @Composable fun sortHeader(label: String, column: ContentSortColumn, modifier: Modifier, alignEnd: Boolean = false) =
                SortHeader(label, column, state.sort, header, { onAction(ExtractionAction.SortBy(column)) }, modifier, alignEnd)
            sortHeader("Name", ContentSortColumn.Name, Modifier.weight(1f))
            sortHeader("Content", ContentSortColumn.Content, Modifier.width(ContentColumn))
            sortHeader("Detected as", ContentSortColumn.DetectedAs, Modifier.width(KindColumn))
            sortHeader("Size", ContentSortColumn.Size, Modifier.width(SizeColumn), alignEnd = true)
            sortHeader("Modified", ContentSortColumn.Modified, Modifier.width(ModifiedColumn))
        },
    ) { row, dim ->
        Box(Modifier.width(ContentColumn).then(dim)) {
            if (row.leftOut) Text("—", style = cell, color = ClColors.IconMuted) else StatusCell(row.status, row.method) { onAction(ExtractionAction.Extract(row.id)) }
        }
        Text(row.kind.label, style = cell, maxLines = 1, modifier = dim.width(KindColumn))
        Text(formatSize(row.size), style = cell.copy(fontFeatureSettings = "tnum"), textAlign = TextAlign.End, maxLines = 1, modifier = dim.width(SizeColumn))
        Text(row.modifiedLabel, style = cell, maxLines = 1, modifier = dim.width(ModifiedColumn))
    }
}

@Composable
private fun StatusCell(status: ContentStatus, method: ExtractionMethod?, onExtract: () -> Unit) {
    val caption = CleaningLadyTheme.typography.caption
    when (status) {
        ContentStatus.NotExtracted -> ClTooltip("Extract the content of this file") { ClButton("Extract", onExtract, style = ClButtonStyle.Tinted, size = ClButtonSize.Mini, icon = ClIcons.Sparkle) }
        is ContentStatus.NeedsOcr -> ClTooltip("${pagesLabel(status.pages, status.pageCount)} no readable text. Read them with GLM-OCR") {
            ClButton("Run OCR", onExtract, style = ClButtonStyle.Tinted, size = ClButtonSize.Mini, icon = ClIcons.Sparkle)
        }
        is ContentStatus.Queued -> ClTooltip(queuedNote(status.position)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("#${status.position}", style = caption.copy(fontFeatureSettings = "tnum"), color = ClColors.AccentDark)
                Text("queued", style = caption, color = ClColors.TextSecondary)
            }
        }
        ContentStatus.Extracting -> RunningPill("Extracting")
        is ContentStatus.Extracted -> if (status.chars > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(ClIcons.Check, contentDescription = null, tint = ClColors.AccentDark, modifier = Modifier.size(14.dp))
                Text("Extracted", style = caption, fontWeight = FontWeight.Medium, color = ClColors.AccentDark)
            }
        } else {
            ClTooltip(noTextNote(method)) { Text("No text found", style = caption, color = ClColors.TextSecondary) }
        }
        is ContentStatus.Unreadable -> ClTooltip(status.reason) {
            Text("Unreadable", style = caption, fontWeight = FontWeight.Medium, color = ClColors.Warning)
        }
        ContentStatus.NotSupported -> ClTooltip("Content extraction doesn’t read this file type yet") {
            Text("Not supported", style = caption, color = ClColors.IconMuted)
        }
        ContentStatus.TurnedOff -> ClTooltip("Extraction of this file type is turned off in Settings") {
            Text("Turned off", style = caption, color = ClColors.IconMuted)
        }
    }
}

// --- Detail panel ---

/** "1,240". */
internal fun groupThousands(n: Long): String = n.toString().reversed().chunked(3).joinToString(",").reversed()

// --- Previews ---

@Preview
@Composable
private fun ExtractionIdlePreview() {
    CleaningLadyTheme {
        ExtractionScreen(SampleExtractionData.idle, onAction = {})
    }
}

@Preview
@Composable
private fun ExtractionCheckedPreview() {
    CleaningLadyTheme {
        ExtractionScreen(SampleExtractionData.checked, onAction = {})
    }
}

@Preview
@Composable
private fun ExtractionOllamaDownPreview() {
    CleaningLadyTheme {
        ExtractionScreen(SampleExtractionData.ollamaDown, onAction = {})
    }
}

@Preview
@Composable
private fun ExtractionRunningPreview() {
    CleaningLadyTheme {
        ExtractionScreen(SampleExtractionData.running, onAction = {})
    }
}
