package cleaninglady.feature.classification

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.clScreenBackground
import cleaninglady.core.designsystem.component.CheckableTable
import cleaninglady.core.designsystem.component.RunBanner
import cleaninglady.core.designsystem.component.ClAlertDialog
import cleaninglady.core.designsystem.component.ClTooltip
import cleaninglady.core.designsystem.component.FileCell
import cleaninglady.core.designsystem.component.ListKeys
import cleaninglady.core.designsystem.component.LocalMagnifier
import cleaninglady.core.designsystem.component.PrimaryButton
import cleaninglady.core.designsystem.component.QuickLookCallbacks
import cleaninglady.core.designsystem.component.QuickLookOverlay
import cleaninglady.core.designsystem.component.SecondaryButton
import cleaninglady.core.designsystem.component.SortHeader
import cleaninglady.core.designsystem.component.Spinner
import cleaninglady.core.designsystem.component.colors
import cleaninglady.core.designsystem.component.listScreenKey
import cleaninglady.core.designsystem.format.formatSize
import cleaninglady.core.designsystem.format.plural
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.DocumentType
import kotlin.math.roundToInt
import kotlinx.datetime.LocalDate

private val SidebarWidth = 232.dp
internal val DetailWidth = 340.dp
private val TypeColumn = 136.dp
private val SizeColumn = 72.dp
private val DateColumn = 118.dp
private val ConfidenceColumn = 86.dp
private val ReviewColumn = 116.dp

// The Review column's "Confirmed" pill (the design uses the green of Insurance).

@Composable
fun ClassificationScreen(
    state: ClassificationState,
    onAction: (ClassificationAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    // While the date field has focus every key is typing, so no shortcuts fire.
    var typing by remember { mutableStateOf(false) }
    // Shift is held: a click on a checkbox checks the range, a "Select…" entry adds.
    var shiftHeld by remember { mutableStateOf(false) }
    // The document table holds focus for the shortcuts; Enter in the date field hands it back.
    val tableFocus = remember { FocusRequester() }
    val magnifier = LocalMagnifier.current
    Box(
        modifier
            .fillMaxSize()
            .clScreenBackground(glass = true)
            // The list screens' keys (listScreenKey), and number keys set the type, Enter confirms, R classifies again.
            .onPreviewKeyEvent { event ->
                shiftHeld = event.isShiftPressed
                // Typing a date takes every key; the re-run question takes its own (Esc, Tab, a focused button).
                if (event.type != KeyEventType.KeyDown || typing || state.rerunConfirmation != null) return@onPreviewKeyEvent false
                listScreenKey(
                    event,
                    state.quickLook,
                    hasChecks = state.checkedFileHashes.isNotEmpty(),
                    magnifier,
                    ListKeys(
                        onCheck = { onAction(ClassificationAction.Check(it)) },
                        onSelectPrevious = { onAction(ClassificationAction.SelectPrevious) },
                        onSelectNext = { onAction(ClassificationAction.SelectNext) },
                        onToggleLeftOut = { state.detail?.row?.fileHash?.let { onAction(ClassificationAction.ToggleLeftOut(it)) } },
                        onToggleQuickLook = { onAction(ClassificationAction.ToggleQuickLook) },
                        onCloseQuickLook = { onAction(ClassificationAction.CloseQuickLook) },
                        onToggleQuickLookText = { onAction(ClassificationAction.ToggleQuickLookText) },
                    ),
                ) || reviewKey(event.key, state, onAction)
            },
    ) {
        // A clicked button takes the keyboard focus and would keep its focus ring while ↑/↓ move to
        // other documents: after a click, the focus goes back to the table (typing a date keeps it).
        val clicked: (ClassificationAction) -> Unit = { action ->
            onAction(action)
            if (action !is ClassificationAction.EditDate) tableFocus.requestFocus()
        }
        Row(Modifier.fillMaxSize()) {
            Sidebar(state, clicked)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                DocumentTable(state, onAction, tableFocus, shiftHeld, Modifier.fillMaxSize())
                val quickLook = state.quickLook
                val row = state.detail?.row
                if (quickLook != null && row != null) {
                    QuickLookOverlay(
                        quickLook,
                        details = "${row.kind.label} · ${formatSize(row.size)}",
                        callbacks = QuickLookCallbacks(
                            onClose = { onAction(ClassificationAction.CloseQuickLook) },
                            onToggleText = { onAction(ClassificationAction.ToggleQuickLookText) },
                            onShowPage = { onAction(ClassificationAction.ShowQuickLookPage(it)) },
                            onPickDate = { onAction(ClassificationAction.PickDate(it)) },
                        ),
                    )
                }
            }
            state.detail?.let { DetailPanel(it, clicked, onTypingChange = { typing = it }, onDoneTyping = { tableFocus.requestFocus() }) }
        }
        state.rerunConfirmation?.let { RerunConfirmDialog(it, onAction) }
    }
}

/** Number keys pick the type, Enter confirms, R has the model classify the document again; true when used. */
private fun reviewKey(key: Key, state: ClassificationState, onAction: (ClassificationAction) -> Unit): Boolean {
    val type = typeOfKey(key)
    val detail = state.detail
    when {
        type != null -> onAction(ClassificationAction.PickType(type))
        key == Key.Enter || key == Key.NumPadEnter -> onAction(ClassificationAction.Confirm)
        key == Key.R && detail != null && (detail.row.status as? DocumentStatus.Classified)?.byHand == false ->
            onAction(ClassificationAction.Classify(detail.row.fileHash))
        else -> return false
    }
    return true
}

/** "Re-run classification" when it would drop the user's work: what goes, Cancel / Re-run. */
@Composable
private fun RerunConfirmDialog(confirm: RerunConfirmation, onAction: (ClassificationAction) -> Unit) {
    val drops = listOfNotNull(
        confirm.corrected.takeIf { it > 0 }?.let { plural(it.toLong(), "correction", "corrections") },
        confirm.confirmed.takeIf { it > 0 }?.let { plural(it.toLong(), "confirmed document", "confirmed documents") },
    ).joinToString(" and ")
    // No Enter: the user's work is dropped for good.
    ClAlertDialog(
        title = "Re-run classification from scratch?",
        message = "Every document gets the model's new answer. This drops $drops: " +
            "they go back to what the model finds and need confirming again.",
        onDismiss = { onAction(ClassificationAction.CancelRerun) },
    ) {
        SecondaryButton("Cancel", onClick = { onAction(ClassificationAction.CancelRerun) })
        PrimaryButton("Re-run all", onClick = { onAction(ClassificationAction.ConfirmRerun) })
    }
}

// --- Sidebar: classification card, type filters, review filters ---

internal fun documents(n: Int) =if (n == 1) "1 document" else "$n documents"

@Composable
private fun DocumentTable(state: ClassificationState, onAction: (ClassificationAction) -> Unit, focus: FocusRequester, shiftHeld: Boolean, modifier: Modifier) {
    val caption = CleaningLadyTheme.typography.caption
    val cell = CleaningLadyTheme.typography.bodySmall
    CheckableTable(
        rows = state.rows,
        key = { it.fileHash },
        file = { FileCell(it.name, it.fileType, it.extension, it.extensionMismatch, it.leftOut) },
        selected = state.detail?.row?.fileHash,
        checked = state.checkedFileHashes,
        checkedTotal = state.checkedFileHashes.size,
        checkedOutside = state.checkedOutside,
        selectMenu = state.selectMenu,
        shiftHeld = shiftHeld,
        count = ::documents,
        emptyText = emptyText(state),
        focus = focus,
        // Back to the table when the quick look or the re-run question closes.
        takeFocus = state.quickLook == null && state.rerunConfirmation == null,
        onCheck = { onAction(ClassificationAction.Check(it)) },
        onSelect = { onAction(ClassificationAction.SelectDocument(it)) },
        onShowAll = { onAction(ClassificationAction.Open(DocumentFilter.All)) },
        onLeaveOutChecked = { onAction(ClassificationAction.LeaveOutChecked) },
        onToggleLeftOut = { onAction(ClassificationAction.ToggleLeftOut(it)) },
        modifier = modifier,
        pinned = state.run?.let { run ->
            { jumpTo ->
                RunBanner(runLabel(run), run.currentFile, run.nextFile, onJump = run.current?.let { sha -> { jumpTo(sha) } })
            }
        },
        header = { header ->
            @Composable
            fun sortHeader(label: String, column: DocumentColumn, modifier: Modifier, alignEnd: Boolean = false) =
                SortHeader(label, column, state.sort, header, { onAction(ClassificationAction.SortBy(column)) }, modifier, alignEnd)
            sortHeader("Name", DocumentColumn.Name, Modifier.weight(1f))
            sortHeader("Type", DocumentColumn.Type, Modifier.width(TypeColumn))
            sortHeader("Size", DocumentColumn.Size, Modifier.width(SizeColumn), alignEnd = true)
            sortHeader("Document date", DocumentColumn.Date, Modifier.width(DateColumn))
            sortHeader("Confidence", DocumentColumn.Confidence, Modifier.width(ConfidenceColumn), alignEnd = true)
            sortHeader("Review", DocumentColumn.Review, Modifier.width(ReviewColumn))
        },
    ) { row, dim ->
        val status = row.status
        val classified = status as? DocumentStatus.Classified
        Row(dim.width(TypeColumn), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            when (status) {
                is DocumentStatus.Classified -> {
                    TypePill(status.type)
                    if (status.typeCorrected) CorrectedMark("Corrected from ${status.modelType.label}")
                }
                DocumentStatus.NotClassified -> Text("Not classified", style = caption, color = ClColors.IconMuted)
                DocumentStatus.NoText -> Text("No text", style = caption, color = ClColors.Warning)
                is DocumentStatus.Queued -> ClTooltip(queuedNote(status.position)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("#${status.position}", style = caption.copy(fontFeatureSettings = "tnum"), color = ClColors.AccentDark)
                        Text("queued", style = caption, color = ClColors.TextSecondary)
                    }
                }
                DocumentStatus.Classifying -> Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spinner(periodMillis = 800)
                    Text("Classifying", style = caption, fontWeight = FontWeight.Medium, color = ClColors.AccentDark)
                }
            }
        }
        Text(
            formatSize(row.size),
            style = cell.copy(fontFeatureSettings = "tnum"),
            color = ClColors.TextMuted,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = dim.width(SizeColumn),
        )
        Row(dim.width(DateColumn), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (classified != null) {
                Text(formatDate(classified.date), style = cell, color = if (classified.date == null && classified.dateRequired) ClColors.DangerText else ClColors.TextMuted, maxLines = 1)
                if (classified.dateCorrected) CorrectedMark("Corrected from ${formatDate(classified.modelDate)}")
            }
        }
        Text(
            classified?.let { confidenceText(it.confidence) }.orEmpty(),
            style = cell.copy(fontFeatureSettings = "tnum"),
            color = if (classified?.lowConfidence == true) ClColors.Warning else ClColors.TextMuted,
            fontWeight = if (classified?.lowConfidence == true) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.End,
            modifier = dim.width(ConfidenceColumn),
        )
        Box(dim.width(ReviewColumn)) {
            if (classified != null) ReviewCell(classified)
        }
    }
}

private fun emptyText(state: ClassificationState): String = when {
    state.documentCount == 0 -> "No documents with text yet."
    state.filter == DocumentFilter.NeedsReview -> "Nothing left to review."
    state.filter == DocumentFilter.NotClassified -> "Every document is classified."
    state.filter == DocumentFilter.NoText -> "Every document without text has a type."
    state.filter == DocumentFilter.Corrected -> "No corrections yet."
    state.filter == DocumentFilter.ToConfirm -> "Everything is confirmed."
    state.classifiedCount > 0 -> "No documents of this type."
    else -> "Run classification to sort documents by type."
}

/** Needs review, To confirm (classified, not confirmed yet) or Confirmed; corrections show as pencils beside type and date. */
@Composable
private fun ReviewCell(status: DocumentStatus.Classified) {
    val caption = CleaningLadyTheme.typography.caption
    val shape = ClShapes.Chip
    val pill = Modifier.height(24.dp).clip(shape)
    when {
        status.needsReview -> Box(pill.background(ClColors.WarningTint).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text("Needs review", style = caption, fontWeight = FontWeight.SemiBold, color = ClColors.Warning, maxLines = 1)
        }
        status.reviewed -> Row(
            pill.background(ClColors.SuccessTint).border(1.dp, ClColors.Success, shape).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ClIcons.Check, contentDescription = null, tint = ClColors.SuccessText, modifier = Modifier.size(14.dp))
            Text("Confirmed", style = caption, fontWeight = FontWeight.SemiBold, color = ClColors.SuccessText, maxLines = 1)
        }
        else -> Box(pill.border(1.dp, ClColors.BorderStrong, shape).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text("To confirm", style = caption, fontWeight = FontWeight.Medium, color = ClColors.TextMuted, maxLines = 1)
        }
    }
}

@Composable
private fun TypePill(type: DocumentType) {
    val colors = type.colors
    Row(
        Modifier.height(24.dp).clip(ClShapes.Chip).background(colors.tint).padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(ClShapes.Dot).background(colors.dot))
        Text(type.label, style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.SemiBold, color = colors.text, maxLines = 1)
    }
}

@Composable
private fun CorrectedMark(tooltip: String) {
    ClTooltip(tooltip) {
        Icon(ClIcons.Pencil, contentDescription = tooltip, tint = ClColors.Accent, modifier = Modifier.size(13.dp))
    }
}

// --- Detail panel ---


/** "2026-09-18"; "—" without a date. */
internal fun formatDate(date: LocalDate?): String = date?.toString() ?: "—"

/** "91%". */
internal fun confidenceText(confidence: Double?): String = confidence?.let { "${(it * 100).roundToInt()}%" } ?: "—"

// --- Previews ---

@Preview
@Composable
private fun ClassificationNotRunPreview() {
    CleaningLadyTheme { ClassificationScreen(SampleClassificationData.notRun, onAction = {}) }
}

@Preview
@Composable
private fun ClassificationClassifiedPreview() {
    CleaningLadyTheme { ClassificationScreen(SampleClassificationData.classified, onAction = {}) }
}

@Preview
@Composable
private fun ClassificationQuickLookPreview() {
    CleaningLadyTheme { ClassificationScreen(SampleClassificationData.quickLook, onAction = {}) }
}

@Preview
@Composable
private fun ClassificationRunningPreview() {
    CleaningLadyTheme { ClassificationScreen(SampleClassificationData.running, onAction = {}) }
}
