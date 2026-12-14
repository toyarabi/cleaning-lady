package cleaninglady.core.designsystem.component

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.CheckAction
import cleaninglady.core.model.FileType
import kotlinx.coroutines.launch

// The parts Content Extraction and Classification share: a sidebar with a run card and filters, a
// table of files to check, and a detail panel for the selected one, all driven from the keyboard.

/** The list screens' left column: the run card, then the filters. */
@Composable
fun ListSidebar(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .width(232.dp)
            .fillMaxHeight()
            .endLine(ClColors.Border)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

/**
 * A filter of the sidebar with its count. [color] other than the text color (a flag) tints the label
 * and the count, [selectedBackground] and [hoverBackground] the row; [leading] is its dot or icon.
 */
@Composable
fun SidebarFilterRow(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    color: Color = ClColors.Text,
    selectedBackground: Color = ClColors.AccentTint,
    hoverBackground: Color = ClColors.HoverStrong,
    modifier: Modifier = Modifier,
    leading: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val plain = color == ClColors.Text
    Row(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .clClickable(interaction, cornerRadius = 8.dp, selected = selected, onClick = onClick)
            .clip(ClShapes.Row)
            .background(if (selected) selectedBackground else if (hovered) hoverBackground else Color.Transparent)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Text(
            label,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected && plain) ClColors.AccentDark else color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(count.toString(), style = CleaningLadyTheme.typography.caption.copy(fontFeatureSettings = "tnum"), color = if (plain) ClColors.TextSecondary else color)
    }
}

/** A filter's colored square. */
@Composable
fun FilterDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(10.dp).clip(ClShapes.Swatch).background(color))
}

/** A flag filter's icon. */
@Composable
fun FilterIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, modifier: Modifier = Modifier) {
    Icon(icon, contentDescription = null, tint = tint, modifier = modifier.size(16.dp))
}

/** The run card's title and what the run would do. */
@Composable
fun RunCardHeader(title: String, summary: String, modifier: Modifier = Modifier) {
    val typography = CleaningLadyTheme.typography
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = typography.title)
        Text(summary, style = typography.caption.copy(lineHeight = 18.sp), color = ClColors.TextSecondary)
    }
}

/**
 * A run in progress: "[label]" and the percentage, the bar, the file being worked on, and Stop. Without
 * [showFile] the file line is left out (a [RunBanner] over the list names it).
 */
@Composable
fun RunProgress(label: String, fraction: Float, currentFile: String?, modifier: Modifier = Modifier, showFile: Boolean = true, onStop: () -> Unit) {
    val typography = CleaningLadyTheme.typography
    // One element: the gap between the progress and Stop is the side card's (12dp).
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(label, style = typography.caption, fontWeight = FontWeight.SemiBold, color = ClColors.AccentDark, modifier = Modifier.weight(1f))
                Text("${(fraction * 100).toInt()}%", style = typography.caption.copy(fontFeatureSettings = "tnum"), color = ClColors.TextSecondary)
            }
            ClProgressBar(fraction)
            if (showFile) Text(currentFile.orEmpty(), style = typography.monoTiny, color = ClColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SecondaryButton("Stop", onClick = onStop, modifier = Modifier.fillMaxWidth(), size = ClButtonSize.Field)
    }
}

/**
 * The bar pinned over a list while a run works through it: spinner, "[label]", the [currentFile], "next: [nextFile]"
 * and "Jump to current" ([onJump] null: the file being read isn't in the list).
 */
@Composable
fun RunBanner(label: String, currentFile: String?, nextFile: String?, onJump: (() -> Unit)?, modifier: Modifier = Modifier) {
    val typography = CleaningLadyTheme.typography
    TableRow(
        modifier
            .height(40.dp)
            .zIndex(1f)
            .shadow(6.dp, clip = false)
            .background(if (ClColors.isTerminal) ClColors.Surface.copy(alpha = 0.96f) else ClColors.Surface)
            .bottomLine(ClColors.BorderStrong),
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Spinner(periodMillis = 800)
            Text(label, style = typography.caption, fontWeight = FontWeight.Medium, color = ClColors.AccentDark, maxLines = 1)
            Text(currentFile.orEmpty(), style = typography.monoTiny, color = ClColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (nextFile != null) {
                Text("next: $nextFile", style = typography.captionTiny, color = ClColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 210.dp))
            }
        }
        // Uppercase in the terminal look, as the design's terminal page writes it.
        if (onJump != null) ClButton(if (ClColors.isTerminal) "JUMP TO CURRENT" else "Jump to current", onJump, style = ClButtonStyle.Quiet, size = ClButtonSize.Mini, takesFocus = false)
    }
}

/** An amber note in a card: a failed run, files that were skipped. */
@Composable
fun WarningNote(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(ClShapes.Row).background(ClColors.WarningTint).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(ClIcons.Warning, contentDescription = null, tint = ClColors.Warning, modifier = Modifier.padding(top = 1.dp).size(16.dp))
        Text(text, style = CleaningLadyTheme.typography.caption.copy(lineHeight = 18.sp), color = ClColors.Text)
    }
}

/** A table row's cells: 20dp in from the sides, 16dp apart. */
@Composable
fun TableRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** What a row of a [CheckableTable] shows in its name cell. */
class FileCell(val name: String, val type: FileType, val extension: String, val extensionMismatch: Boolean, val leftOut: Boolean)

/**
 * The list of a list screen: the selection bar ("Select…", Invert, Clear, Leave out), a header with the
 * all-shown checkbox and the screen's sort headers ([header], given the header text style), then one
 * 48dp row per item with its checkbox, file icon and name (dimmed, with "Include again", when left out)
 * and the screen's [cells] (given the dimming modifier of a left-out row).
 *
 * Rows are keyed by [key]; [checked] holds the checked keys, also those the filter hides ([checkedOutside]
 * of them, [checkedTotal] in all). The selected row stays in view. The table holds [focus] for the
 * screen's keys and asks for it while [takeFocus] (not while a quick look or a question is open).
 * [pinned] sits between the header and the rows (a [RunBanner]); its jumpTo scrolls a row to the middle.
 */
@Composable
fun <K : Any, R> CheckableTable(
    rows: List<R>,
    key: (R) -> K,
    file: (R) -> FileCell,
    selected: K?,
    checked: Set<K>,
    checkedTotal: Int,
    checkedOutside: Int,
    selectMenu: List<SelectMenuGroup>,
    shiftHeld: Boolean,
    /** "3 files", "1 document". */
    count: (Int) -> String,
    emptyText: String,
    focus: FocusRequester,
    takeFocus: Boolean,
    onCheck: (CheckAction<K>) -> Unit,
    onSelect: (K) -> Unit,
    onShowAll: () -> Unit,
    onLeaveOutChecked: () -> Unit,
    onToggleLeftOut: (K) -> Unit,
    modifier: Modifier = Modifier,
    /** After the name cell, e.g. a mismatch warning. */
    nameTrailing: @Composable RowScope.(R) -> Unit = {},
    pinned: (@Composable (jumpTo: (K) -> Unit) -> Unit)? = null,
    header: @Composable RowScope.(TextStyle) -> Unit,
    cells: @Composable RowScope.(row: R, dim: Modifier) -> Unit,
) {
    // In the terminal look the rows lie on the screen's glass: no fill between and under them.
    val tableFill = if (ClColors.isTerminal) Color.Transparent else ClColors.Surface
    Column(modifier.fillMaxHeight().background(tableFill).focusRequester(focus).focusable()) {
        val checkedShown = rows.count { key(it) in checked }
        val selectable = rows.count { !file(it).leftOut }
        SelectionBar(
            count = selectionCount(rows.size, checkedTotal, checkedOutside, checkedShown, selectable, count),
            active = checkedTotal > 0,
            outside = checkedOutside.takeIf { it > 0 }?.let { "· $it more outside this filter" },
            onShowOutside = onShowAll,
            links = buildList {
                if (checkedTotal > 0) {
                    if (checkedShown < selectable) add(SelectionLink("Select all shown") { onCheck(CheckAction.ToggleAllShown) })
                    add(SelectionLink("Invert") { onCheck(CheckAction.Invert) })
                    add(SelectionLink(if (checkedOutside > 0) "Clear all $checkedTotal" else "Clear") { onCheck(CheckAction.Clear) })
                }
            },
            menu = selectMenu,
            onPick = { id, add -> onCheck(CheckAction.Where(id, add)) },
            addToSelection = shiftHeld,
            modifier = Modifier.bottomLine(ClColors.Border),
            trailing = {
                if (checkedTotal > 0) ClButton("Leave out", onLeaveOutChecked, style = ClButtonStyle.Bar, size = ClButtonSize.Mini, icon = ClIcons.LeftOut)
            },
        )
        TableRow(Modifier.height(40.dp).bottomLine(ClColors.Border)) {
            RowCheckbox(
                state = when {
                    checkedShown == 0 -> CheckState.Off
                    checkedShown == selectable -> CheckState.On
                    else -> CheckState.Mixed
                },
                onClick = {
                    focus.requestFocus()
                    onCheck(CheckAction.ToggleAllShown)
                },
            )
            header(CleaningLadyTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold, color = ClColors.TextSecondary))
        }
        // Keys work once the screen is shown, without clicking a row first, and again when an overlay closes.
        LaunchedEffect(takeFocus) { if (takeFocus) focus.requestFocus() }
        val listState = rememberLazyListState()
        val scope = rememberCoroutineScope()
        pinned?.invoke { k ->
            val index = rows.indexOfFirst { key(it) == k }
            if (index >= 0) scope.launch { listState.centre(index) }
        }
        if (rows.isEmpty()) {
            Text(emptyText, style = CleaningLadyTheme.typography.bodySmall, color = ClColors.TextSecondary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 32.dp))
            return@Column
        }
        LaunchedEffect(selected) {
            val index = rows.indexOfFirst { key(it) == selected }
            if (index >= 0) listState.keepVisible(index)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                items(rows, key = key) { row ->
                    val k = key(row)
                    CheckableRow(
                        file(row),
                        selected = k == selected,
                        checked = k in checked,
                        onCheck = {
                            focus.requestFocus()
                            onCheck(CheckAction.Toggle(k, range = shiftHeld))
                        },
                        onClick = {
                            focus.requestFocus()
                            onSelect(k)
                        },
                        onToggleLeftOut = { onToggleLeftOut(k) },
                        nameTrailing = { nameTrailing(row) },
                        cells = { dim -> cells(row, dim) },
                    )
                }
            }
            ClVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
private fun CheckableRow(
    file: FileCell,
    selected: Boolean,
    checked: Boolean,
    onCheck: () -> Unit,
    onClick: () -> Unit,
    onToggleLeftOut: () -> Unit,
    nameTrailing: @Composable RowScope.() -> Unit,
    cells: @Composable RowScope.(dim: Modifier) -> Unit,
) {
    val badge = fileTypeBadge(file.type, file.extension, file.extensionMismatch)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    TableRow(
        Modifier
            .height(48.dp)
            // The list clips a focus ring; the selection shows as the accent tint instead.
            .clClickable(interaction, focusRing = false, selected = selected, onClick = onClick)
            .background(if (selected) ClColors.AccentTint else if (hovered) ClColors.SurfaceSubtle else ClColors.Surface)
            .then(if (selected) Modifier.clSelectedPulse() else Modifier)
            .bottomLine(ClColors.Divider),
    ) {
        RowCheckbox(if (file.leftOut) CheckState.Disabled else if (checked) CheckState.On else CheckState.Off, onCheck)
        // A file left out is dimmed to half; its chip and "Include again" are not.
        val dim = if (file.leftOut) Modifier.alpha(0.5f) else Modifier
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(dim.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FileTypeIcon(badge.label, badge.color)
                Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                nameTrailing()
            }
            if (file.leftOut) {
                LeftOutChip()
                if (hovered || selected) ClButton("Include again", onToggleLeftOut, style = ClButtonStyle.Bar, size = ClButtonSize.Mini)
            }
        }
        cells(dim)
    }
}

/** "260 files", "37 of 260 files selected", "All 12 shown selected", "25 of 41 shown" (the rest is outside the filter). */
fun selectionCount(shown: Int, checkedTotal: Int, checkedOutside: Int, checkedShown: Int, selectable: Int, count: (Int) -> String): String = when {
    checkedTotal == 0 -> count(shown)
    checkedOutside > 0 -> "$checkedShown of $shown shown"
    checkedShown == selectable -> "All $selectable shown selected"
    else -> "$checkedShown of ${count(shown)} selected"
}

/**
 * The detail panel of the selected file, [width] wide on the right: [content] scrolls, [footer]
 * (the file's buttons) stays at the bottom.
 */
@Composable
fun DetailPanelFrame(
    width: Dp,
    scroll: ScrollState = rememberScrollState(),
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val fill = if (ClColors.isTerminal) Color.Transparent else ClColors.SurfaceSubtleAlt
    Column(modifier.width(width).fillMaxHeight().background(fill).startLine(ClColors.Border)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll), content = content)
            ClVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
        footer?.invoke(this)
    }
}

/** What the keys of a list screen do; see [listScreenKey]. */
class ListKeys(
    val onCheck: (CheckAction<Nothing>) -> Unit,
    val onSelectPrevious: () -> Unit,
    val onSelectNext: () -> Unit,
    val onToggleLeftOut: () -> Unit,
    val onToggleQuickLook: () -> Unit,
    val onCloseQuickLook: () -> Unit,
    val onToggleQuickLookText: () -> Unit,
)

/**
 * The keys both list screens share, for their `onPreviewKeyEvent` (before a clicked button, which keeps
 * the focus, would take Space as a click): ↑/↓ move (with Shift they check too), X checks the row, ⌘A
 * checks all shown, L leaves the file out, Space previews, M the magnifier, Esc turns the lens off,
 * closes the preview or else clears the checks, T switches the preview to the text. A key down only;
 * true when it was used.
 */
fun listScreenKey(event: KeyEvent, quickLook: QuickLook?, hasChecks: Boolean, magnifier: MagnifierState, keys: ListKeys): Boolean {
    val command = event.isMetaPressed || event.isCtrlPressed
    when {
        event.key == Key.DirectionUp && event.isShiftPressed -> keys.onCheck(CheckAction.Extend(-1))
        event.key == Key.DirectionDown && event.isShiftPressed -> keys.onCheck(CheckAction.Extend(1))
        event.key == Key.DirectionUp -> keys.onSelectPrevious()
        event.key == Key.DirectionDown -> keys.onSelectNext()
        event.key == Key.A && command && quickLook == null -> keys.onCheck(CheckAction.ToggleAllShown)
        event.key == Key.X && !command && quickLook == null -> keys.onCheck(CheckAction.ToggleSelected)
        event.key == Key.L && !command && quickLook == null -> keys.onToggleLeftOut()
        event.key == Key.Escape && quickLook == null && hasChecks -> keys.onCheck(CheckAction.Clear)
        event.key == Key.Spacebar -> keys.onToggleQuickLook()
        event.key == Key.M && !command && quickLook != null -> magnifier.toggle(quickLook)
        // The first Esc turns the lens off, the second closes the preview.
        event.key == Key.Escape && quickLook != null && magnifier.active(quickLook) -> magnifier.off()
        event.key == Key.Escape && quickLook != null -> keys.onCloseQuickLook()
        event.key == Key.T && quickLook?.switchable == true -> keys.onToggleQuickLookText()
        else -> return false
    }
    return true
}
