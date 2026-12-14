package cleaninglady.feature.classification

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClButtonStyle
import cleaninglady.core.designsystem.component.ClDivider
import cleaninglady.core.designsystem.component.ClLink
import cleaninglady.core.designsystem.component.FilterDot
import cleaninglady.core.designsystem.component.FilterIcon
import cleaninglady.core.designsystem.component.ListSidebar
import cleaninglady.core.designsystem.component.RunCardHeader
import cleaninglady.core.designsystem.component.ProgressRing
import cleaninglady.core.designsystem.component.RunProgress
import cleaninglady.core.designsystem.component.SectionLabel
import cleaninglady.core.designsystem.component.SideCard
import cleaninglady.core.designsystem.component.SidebarFilterRow
import cleaninglady.core.designsystem.component.WarningNote
import cleaninglady.core.designsystem.component.colors
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.DocumentType
import kotlin.math.roundToInt

// The Classification screen's sidebar: the run card and the type and review filters.

@Composable
internal fun Sidebar(state: ClassificationState, onAction: (ClassificationAction) -> Unit) {
    ListSidebar {
        ClassificationCard(state, onAction)
        SectionLabel("Document types", Modifier.padding(start = 10.dp, end = 10.dp, top = 18.dp, bottom = 8.dp))
        FilterRow("All documents", state.documentCount, state.filter == DocumentFilter.All, ClColors.Text, { onAction(ClassificationAction.Open(DocumentFilter.All)) })
        DocumentType.entries.forEach { type ->
            val filter = DocumentFilter.Type(type)
            FilterRow(type.label, state.typeCounts[type] ?: 0, state.filter == filter, type.colors.dot, { onAction(ClassificationAction.Open(filter)) })
        }
        ClDivider(Modifier.padding(horizontal = 10.dp, vertical = 14.dp))
        SectionLabel("Review", Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp))
        // Amber while some document isn't classified: Cleaning won't file it.
        val unclassified = state.remainingCount > 0
        FlagRow(
            "Not classified", state.remainingCount, state.filter == DocumentFilter.NotClassified,
            ClIcons.Sparkle, if (unclassified) ClColors.Warning else ClColors.TextSecondary, if (unclassified) ClColors.WarningTint else ClColors.Background,
        ) { onAction(ClassificationAction.Open(DocumentFilter.NotClassified)) }
        // Amber too: without a type Cleaning won't file them; the user types them by hand.
        if (state.noTextCount > 0 || state.filter == DocumentFilter.NoText) {
            FlagRow(
                "No text", state.noTextCount, state.filter == DocumentFilter.NoText,
                ClIcons.Warning, if (state.noTextCount > 0) ClColors.Warning else ClColors.TextSecondary,
                if (state.noTextCount > 0) ClColors.WarningTint else ClColors.Background,
            ) { onAction(ClassificationAction.Open(DocumentFilter.NoText)) }
        }
        FlagRow(
            "Needs review", state.reviewCount, state.filter == DocumentFilter.NeedsReview,
            ClIcons.Warning, ClColors.Warning, ClColors.WarningTint,
        ) { onAction(ClassificationAction.Open(DocumentFilter.NeedsReview)) }
        FlagRow(
            "To confirm", state.toConfirmCount, state.filter == DocumentFilter.ToConfirm,
            ClIcons.Check, ClColors.TextSecondary, ClColors.Background,
        ) { onAction(ClassificationAction.Open(DocumentFilter.ToConfirm)) }
        FlagRow(
            "Corrected", state.correctedCount, state.filter == DocumentFilter.Corrected,
            ClIcons.Pencil, ClColors.AccentDark, ClColors.AccentTint, iconTint = ClColors.Accent,
        ) { onAction(ClassificationAction.Open(DocumentFilter.Corrected)) }
        FlagRow(
            "Left out", state.leftOutCount, state.filter == DocumentFilter.LeftOut,
            ClIcons.LeftOut, ClColors.TextSecondary, ClColors.Background,
        ) { onAction(ClassificationAction.Open(DocumentFilter.LeftOut)) }
        Text(
            "Keys: ↑/↓ move · $typeKeyRange set type · Enter confirm · R re-run · Space preview",
            style = CleaningLadyTheme.typography.captionSmall.copy(lineHeight = 18.sp),
            color = ClColors.IconMuted,
            modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 16.dp),
        )
    }
}

@Composable
private fun ClassificationCard(state: ClassificationState, onAction: (ClassificationAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    SideCard {
        RunCardHeader("Classification", summary(state))
        if (state.overall.total > 0) OverallRing(state.overall)
        state.problem?.let { problem ->
            WarningNote(
                if (problem.runFailed) "Classification stopped: ${problem.message}."
                else "Some documents were skipped: ${problem.message}. They’ll be tried again next time.",
            )
        }
        val run = state.run
        when {
            // The document being classified is named in the bar over the list.
            run != null -> RunProgress(runLabel(run), run.fraction, run.currentFile, showFile = false) { onAction(ClassificationAction.Stop) }
            state.checkedFileHashes.isNotEmpty() -> CheckedAction(state, onAction)
            state.documentCount - state.noTextCount > state.leftOutCount -> {
                val remaining = state.remainingCount
                val (label, action) = when {
                    state.classifiedCount == 0 -> "Classify documents" to ClassificationAction.ClassifyAll
                    remaining > 0 -> "Classify remaining $remaining" to ClassificationAction.ClassifyAll
                    else -> "Re-run classification" to ClassificationAction.ClassifyAllAgain
                }
                ClButton(
                    label,
                    onClick = { onAction(action) },
                    modifier = Modifier.fillMaxWidth(),
                    style = ClButtonStyle.Primary,
                    size = ClButtonSize.Field,
                    icon = ClIcons.Sparkle,
                    // "Re-run classification" needs nearly the whole width.
                    contentPadding = PaddingValues(horizontal = 4.dp),
                )
            }
        }
    }
}

/** How far the folder's documents are: classified, then being classified or queued. */
@Composable
private fun OverallRing(overall: OverallProgress) {
    val total = overall.total.toFloat()
    val done = overall.done / total
    ProgressRing(
        done = done,
        pending = (overall.done + overall.pending) / total,
        percent = "${(done * 100).roundToInt()}%",
        count = "${overall.done}/${overall.total}",
        description = buildString {
            append("Overall progress: ${overall.done} of ${overall.total} documents classified")
            if (overall.pending > 0) append(" · ${overall.pending} in the queue")
        },
        modifier = Modifier.fillMaxWidth().wrapContentWidth().padding(vertical = 2.dp),
    )
}

internal fun runLabel(run: RunProgress) = "Classifying ${run.position} of ${run.total}"

/** The card's button while documents are checked: it works on those, wherever the filter is. */
@Composable
private fun CheckedAction(state: ClassificationState, onAction: (ClassificationAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    val checked = state.checkedFileHashes.size
    val unclassified = checked - state.checkedClassified
    val (label, action) = if (unclassified > 0) {
        "Classify selected $checked" to ClassificationAction.ClassifyAll
    } else {
        "Re-run selected $checked" to ClassificationAction.ClassifyAllAgain
    }
    ClButton(
        label,
        onClick = { onAction(action) },
        modifier = Modifier.fillMaxWidth(),
        style = ClButtonStyle.Primary,
        size = ClButtonSize.Field,
        icon = ClIcons.Sparkle,
        contentPadding = PaddingValues(horizontal = 4.dp),
    )
    Text(
        checkedNote(checked, unclassified),
        style = typography.caption.copy(lineHeight = 17.sp),
        color = ClColors.TextSecondary,
    )
    // Some of the checked documents are classified already: classifying skips them, a re-run is the second step.
    if (unclassified > 0 && state.checkedClassified > 0) {
        ClLink("Re-run all $checked instead", onClick = { onAction(ClassificationAction.ClassifyAllAgain) })
    }
}

private fun checkedNote(checked: Int, unclassified: Int): String = when {
    unclassified == 0 -> "Asks the model again for ${documents(checked)}; corrections and confirmations on them are dropped. Other documents keep theirs."
    unclassified == checked -> "Only the ${documents(checked)} checked."
    else -> "Only the ${documents(checked)} checked · $unclassified not classified yet, the others are skipped."
}

private fun summary(state: ClassificationState): String = when {
    state.checkedFileHashes.isNotEmpty() -> "${documents(state.checkedFileHashes.size)} checked."
    state.documentCount == 0 -> "No documents with text yet. Extract their content on the Content Extraction screen first."
    state.classifiedCount == 0 ->
        "${documents(state.documentCount - state.noTextCount)} with text. The model sorts each into ${typeList()} and finds its date." +
            (if (state.noTextCount > 0) " ${state.noTextCount} without text: pick their type by hand." else "")
    else -> "${state.classifiedCount} of ${documents(state.documentCount)} classified" +
        (if (state.reviewCount > 0) " · ${state.reviewCount} need${if (state.reviewCount == 1) "s" else ""} review" else "") +
        (if (state.toConfirmCount > 0) " · ${state.toConfirmCount} to confirm" else "") +
        (if (state.noTextCount > 0) " · ${state.noTextCount} without text" else "") + "."
}

/** "Medical, Official, … or Unclassified", from [DocumentType] so a new type shows up here too. */
private fun typeList(): String {
    val labels = DocumentType.entries.map { it.label }
    return labels.dropLast(1).joinToString(", ") + " or " + labels.last()
}

@Composable
private fun FilterRow(label: String, count: Int, selected: Boolean, dot: Color, onClick: () -> Unit) =
    SidebarFilterRow(label, count, selected, onClick) { FilterDot(dot) }

/** A review flag: [color] for its label and count, [tint] behind it when selected or hovered. */
@Composable
private fun FlagRow(
    label: String,
    count: Int,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    tint: Color,
    iconTint: Color = color,
    onClick: () -> Unit,
) = SidebarFilterRow(label, count, selected, onClick, color = color, selectedBackground = tint, hoverBackground = tint) { FilterIcon(icon, iconTint) }
