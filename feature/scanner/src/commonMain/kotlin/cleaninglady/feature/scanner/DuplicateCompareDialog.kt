package cleaninglady.feature.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClDialog
import cleaninglady.core.designsystem.component.ClDivider
import cleaninglady.core.designsystem.component.ClIconButton
import cleaninglady.core.designsystem.component.ClTooltip
import cleaninglady.core.designsystem.component.ClVerticalScrollbar
import cleaninglady.core.designsystem.component.KeyHint
import cleaninglady.core.designsystem.component.Tag
import cleaninglady.core.designsystem.component.TagPadding
import cleaninglady.core.designsystem.component.shortHash
import cleaninglady.core.designsystem.format.formatSize
import cleaninglady.core.designsystem.icon.ClIcons

private val MinCardWidth = 260.dp
private val CardGap = 16.dp

/**
 * "Compare identical files" (design, Duplicates tab): every copy of a group side by side, with its
 * folder, date and size and the same Keep / Delete as the list, which it changes too. The kept copy is
 * outlined; ← / → move the outline and Enter keeps the outlined copy and shows the next group, while a
 * click on Keep keeps at once. ↑ / ↓ go through the groups. A green tick by the group number says the
 * user decided which copy stays. Esc, the close button or a click outside closes it.
 */
@Composable
internal fun DuplicateCompareDialog(compare: DuplicateCompareState, onAction: (ScannerAction) -> Unit) {
    val focus = remember { FocusRequester() }
    ClDialog(
        onDismiss = { onAction(ScannerAction.CloseCompare) },
        modifier = Modifier.widthIn(max = 1180.dp).fillMaxWidth().fillMaxHeight(),
        onConfirm = { onAction(ScannerAction.CompareKeepFocused) },
        onKey = { key ->
            val action = when (key) {
                Key.DirectionLeft -> ScannerAction.CompareFocusPrevious
                Key.DirectionRight -> ScannerAction.CompareFocusNext
                Key.DirectionUp -> ScannerAction.ComparePreviousGroup
                Key.DirectionDown -> ScannerAction.CompareNextGroup
                else -> null
            }
            action?.let(onAction) != null
        },
        focusRequester = focus,
        shape = ClShapes.Dialog,
        background = ClColors.Background,
        alignment = Alignment.TopCenter,
        outerPadding = 32.dp,
    ) {
        Header(compare.group, compare.groupCount, onClose = { onAction(ScannerAction.CloseCompare) })
        // A new group starts at the top.
        key(compare.group.fileHash.value) {
            Cards(
                compare,
                onKeep = { id ->
                    onAction(ScannerAction.KeepCopy(compare.group.fileHash, id))
                    // The clicked Keep stops being a button; the keys must go on working.
                    focus.requestFocus()
                },
                modifier = Modifier.weight(1f),
            )
        }
        Footer(compare)
    }
}

@Composable
private fun Header(group: DuplicateGroupRow, groupCount: Int, onClose: () -> Unit) {
    val typography = CleaningLadyTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(ClColors.Surface)
            .padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The number is the place in the list, so the first group is 1/N and the last N/N.
        Text(
            "Group ${group.number}/$groupCount",
            style = typography.caption,
            fontWeight = FontWeight.SemiBold,
            color = ClColors.OnAccent,
            modifier = Modifier.clip(ClShapes.Chip).background(ClColors.DuplicatePill).padding(horizontal = 9.dp, vertical = 3.dp),
        )
        if (group.decided) DecidedTick()
        Text("${group.copies.size} identical files", style = typography.title)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ClIcons.Check, contentDescription = null, tint = ClColors.SuccessText, modifier = Modifier.size(14.dp))
            Text(
                "Byte-for-byte identical · SHA-256 ${shortHash(group.fileHash.value)}",
                style = typography.caption,
                fontWeight = FontWeight.Medium,
                color = ClColors.SuccessText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text("Esc to close", style = typography.caption, color = ClColors.TextSecondary)
        ClIconButton(ClIcons.Close, "Close", onClick = onClose, size = 36.dp, iconSize = 16.dp, tooltip = "Close (Esc)")
    }
    ClDivider()
}

/** A green oval with a white tick, as tall as the group pill beside it: the user chose the copy that stays. */
@Composable
private fun DecidedTick() {
    ClTooltip("Decided: you chose the copy to keep") {
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(ClColors.AccentFill).padding(horizontal = 9.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(ClIcons.Check, contentDescription = "Decided", tint = ClColors.OnAccent, modifier = Modifier.size(14.dp))
        }
    }
}

/** What Enter would keep when an arrow moved the outline off the kept copy, and the keys. */
@Composable
private fun Footer(compare: DuplicateCompareState) {
    val picked = compare.group.copies.find { it.fileId == compare.focusId }?.takeUnless { it.keep }
    ClDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .background(ClColors.Surface)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            picked?.let { "Enter to keep: ${it.name}" }.orEmpty(),
            style = CleaningLadyTheme.typography.caption,
            fontWeight = FontWeight.SemiBold,
            color = ClColors.AccentDark,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        KeyHint(listOf("←", "→"), "choose")
        KeyHint(listOf("Enter"), "keep, next group")
        KeyHint(listOf("↑", "↓"), "previous / next group")
    }
}

/** The design's grid: as many columns of at least 260dp as fit, never more than there are copies. */
@Composable
private fun Cards(compare: DuplicateCompareState, onKeep: (Long) -> Unit, modifier: Modifier) {
    val scroll = rememberScrollState()
    Box(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxSize().verticalScroll(scroll).padding(20.dp)) {
            val copies = compare.group.copies
            val fit = ((maxWidth + CardGap) / (MinCardWidth + CardGap)).toInt().coerceAtLeast(1)
            val columns = minOf(fit, copies.size)
            Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
                copies.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(CardGap)) {
                        row.forEach { copy ->
                            CopyCard(compare, copy, Modifier.weight(1f)) { onKeep(copy.fileId) }
                        }
                        // A short last row keeps the column width.
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        ClVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun CopyCard(compare: DuplicateCompareState, copy: DuplicateCopy, modifier: Modifier, onKeep: () -> Unit) {
    val typography = CleaningLadyTheme.typography
    val marked = !copy.keep
    val shape = ClShapes.Card
    val focused = copy.fileId == compare.focusId
    // Copies past the first row are scrolled to when the arrows reach them.
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(focused) { if (focused) bring.bringIntoView() }
    Column(
        modifier
            .bringIntoViewRequester(bring)
            .clip(shape)
            .background(ClColors.Surface)
            .border(if (focused) 2.dp else 1.dp, if (focused) ClColors.Accent else ClColors.Border, shape),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(if (marked) ClColors.DangerTint else ClColors.Background)
                .alpha(if (marked) 0.6f else 1f),
            contentAlignment = Alignment.Center,
        ) {
            PreviewContentView(compare.content, copy.name) { reason ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(16.dp)) {
                    Text("No preview available", style = typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Text(reason, style = typography.caption, color = ClColors.TextSecondary)
                }
            }
        }
        ClDivider(color = ClColors.Divider)
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ClTooltip(copy.name, modifier = Modifier.weight(1f)) {
                    Text(
                        copy.name,
                        style = typography.body,
                        fontWeight = FontWeight.SemiBold,
                        color = if (marked) ClColors.DangerText else ClColors.Text,
                        textDecoration = if (marked) TextDecoration.LineThrough else null,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (copy.isOldest) Tag("Oldest", ClColors.NeutralPill, ClColors.TextMuted, padding = TagPadding.Row)
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Detail("Folder") { Text(copy.folder, style = typography.monoCaption, color = ClColors.TextMuted) }
                Detail("Modified") { Text(copy.modifiedFull, style = typography.caption, color = ClColors.TextMuted) }
                Detail("Size") { Text(formatSize(compare.group.size), style = typography.caption, color = ClColors.TextMuted) }
            }
            KeepDeleteControl(keep = copy.keep, onKeep = onKeep)
        }
    }
}

@Composable
private fun Detail(label: String, value: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = CleaningLadyTheme.typography.caption, color = ClColors.IconMuted, modifier = Modifier.width(72.dp))
        Box(Modifier.weight(1f)) { value() }
    }
}
