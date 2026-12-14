package cleaninglady.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.icon.ClIcons

/** How a file row's (or the header's) checkbox looks. */
enum class CheckState { Off, On, Mixed, Disabled }

/** 18dp checkbox of a file list row; the header's shows [CheckState.Mixed] with a dash. */
@Composable
fun RowCheckbox(state: CheckState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    CheckBox(
        state,
        modifier
            .clToggleable(
                when (state) {
                    CheckState.On -> ToggleableState.On
                    CheckState.Mixed -> ToggleableState.Indeterminate
                    else -> ToggleableState.Off
                },
                interaction,
                cornerRadius = 4.dp,
                enabled = state != CheckState.Disabled,
                onClick = onClick,
            ),
    )
}

/** The app's checkbox, drawn only: whoever holds it takes the clicks (a row, a list entry). */
@Composable
fun CheckBox(state: CheckState, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    val shape = ClShapes.Small
    val filled = state == CheckState.On || state == CheckState.Mixed
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(
                when {
                    filled -> ClColors.AccentFill
                    state == CheckState.Disabled -> ClColors.Background
                    else -> ClColors.Surface
                },
            )
            .border(1.5.dp, if (filled) ClColors.AccentFill else if (state == CheckState.Disabled) ClColors.Border else ClColors.BorderStrong, shape)
            .alpha(if (state == CheckState.Disabled) 0.6f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            CheckState.On -> Icon(ClIcons.Check, contentDescription = null, tint = ClColors.OnAccent, modifier = Modifier.size(size * 2 / 3))
            CheckState.Mixed -> Box(Modifier.width(size / 2).height(2.dp).clip(RoundedCornerShape(1.dp)).background(ClColors.OnAccent))
            else -> Unit
        }
    }
}

data class SelectMenuItem(val id: String, val label: String, val count: Int)

data class SelectMenuGroup(val head: String, val items: List<SelectMenuItem>)

/** Files above this are "large" in a "Select…" menu: their OCR takes long. */
const val LARGE_FILE_BYTES: Long = 20L * 1024 * 1024

/** One entry of a "Select…" menu, under [head]: the rows of the list that [matches]. */
class SelectRule<R>(val id: String, val head: String, val label: String, val matches: (R) -> Boolean)

/**
 * The menu of these rules for [rows], grouped by head; the groups in [hideEmpty] (types, kinds) leave
 * out entries no row matches, the others show 0 and are disabled.
 */
fun <R> List<SelectRule<R>>.menu(rows: List<R>, hideEmpty: Set<String>): List<SelectMenuGroup> =
    groupBy { it.head }.map { (head, rules) ->
        SelectMenuGroup(head, rules.map { SelectMenuItem(it.id, it.label, rows.count(it.matches)) }.filter { head !in hideEmpty || it.count > 0 })
    }.filter { it.items.isNotEmpty() }

/** The [rows] that the rule [ruleId] picks; none for an unknown rule. */
fun <R> List<SelectRule<R>>.pick(ruleId: String, rows: List<R>): List<R> = find { it.id == ruleId }?.let { rows.filter(it.matches) }.orEmpty()

/** A text link of the selection bar ("Invert", "Clear"). */
data class SelectionLink(val label: String, val onClick: () -> Unit)

/**
 * The bar above a file list's column header: how many files are checked, links to change that,
 * and the "Select…" menu. Light teal while anything is checked. A menu item replaces the checks
 * with its files, or, with [addToSelection] (Shift held), adds them.
 */
@Composable
fun SelectionBar(
    count: String,
    active: Boolean,
    links: List<SelectionLink>,
    menu: List<SelectMenuGroup>,
    onPick: (itemId: String, add: Boolean) -> Unit,
    addToSelection: Boolean,
    modifier: Modifier = Modifier,
    outside: String? = null,
    onShowOutside: () -> Unit = {},
    trailing: @Composable () -> Unit = {},
) {
    val typography = CleaningLadyTheme.typography
    Row(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(if (active) ClColors.AccentTintLight else ClColors.Surface)
            .padding(start = 20.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            Text(
                count,
                style = typography.bodySmall,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) ClColors.AccentDark else ClColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (outside != null) {
                Text(outside, style = typography.caption, color = ClColors.Warning, maxLines = 1)
                ClLink("Show", onShowOutside, BarLinkPadding, small = true, underline = false)
            }
        }
        links.forEach { ClLink(it.label, it.onClick, BarLinkPadding, small = true, underline = false) }
        trailing()
        SelectMenuButton(menu, onPick, addToSelection)
    }
}

@Composable
private fun SelectMenuButton(menu: List<SelectMenuGroup>, onPick: (String, Boolean) -> Unit, addToSelection: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = ClShapes.Segment
    Box {
        Row(
            Modifier
                .height(30.dp)
                .clClickable(interaction, cornerRadius = 7.dp) { expanded = true }
                .clip(shape)
                .background(if (hovered || expanded) ClColors.Background else ClColors.Surface)
                .border(1.dp, if (expanded) ClColors.Accent else ClColors.BorderStrong, shape)
                .padding(start = 10.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Select…", style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.SemiBold)
            Icon(ClIcons.ChevronDown, contentDescription = null, tint = ClColors.TextSecondary, modifier = Modifier.size(12.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.width(316.dp).background(ClColors.Surface)) {
            menu.forEach { group ->
                Text(
                    group.head.uppercase(),
                    style = CleaningLadyTheme.typography.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = ClColors.TextSecondary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
                )
                group.items.forEach { item ->
                    DropdownMenuItem(
                        text = {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(item.label, style = CleaningLadyTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Text(
                                    item.count.toString(),
                                    style = CleaningLadyTheme.typography.caption.copy(fontFeatureSettings = "tnum"),
                                    color = ClColors.TextSecondary,
                                )
                            }
                        },
                        enabled = item.count > 0,
                        onClick = {
                            expanded = false
                            onPick(item.id, addToSelection)
                        },
                    )
                }
            }
            Text(
                "Click selects only these · Shift-click adds to the selection",
                style = CleaningLadyTheme.typography.caption,
                color = ClColors.TextSecondary,
                modifier = Modifier.fillMaxWidth().background(ClColors.SurfaceSubtle).padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}

/** The small grey "Left out" tag beside a file's name. */
@Composable
fun LeftOutChip(modifier: Modifier = Modifier) {
    ClTooltip("Skipped by Extraction, Classification and Cleaning") {
        Row(
            modifier.height(22.dp).clip(ClShapes.Chip).background(ClColors.Divider).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ClIcons.LeftOut, contentDescription = null, tint = ClColors.TextMuted, modifier = Modifier.size(11.dp))
            Text("Left out", style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.SemiBold, color = ClColors.TextMuted)
        }
    }
}

private val BarLinkPadding = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
