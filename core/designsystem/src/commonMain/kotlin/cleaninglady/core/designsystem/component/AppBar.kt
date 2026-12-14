package cleaninglady.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClAppearance
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.icon.ClIcons

/** The app's five screens, as tabs in its top bar. Settings has none: it opens from the gear. */
enum class AppTab { DASHBOARD, SCANNER, EXTRACTION, CLASSIFICATION, CLEANING }

/**
 * The app's top bar: the tabs, the folder path and the Settings gear. The path sits at the right on the
 * dashboard and next to the tabs on the other screens (at the right on every screen in the terminal look).
 * The gear is last; [current] is null while Settings is open, and then no tab is selected.
 */
@Composable
fun ClAppBar(
    current: AppTab?,
    folderPath: String?,
    scanRunning: Boolean,
    /** The Content Extraction tab's count, shown while that tab is. */
    fileCount: @Composable () -> Unit,
    /** Classified documents that need review: shown on the Classification tab when there are any. */
    reviewCount: Int,
    /** Files ready to file: shown on the Cleaning tab when there are any. */
    readyCount: Int,
    onSelect: (AppTab) -> Unit,
    appearance: ClAppearance,
    /** The look switch; left out when null. */
    onNextAppearance: (() -> Unit)?,
    onGear: () -> Unit,
) {
    val pathStyle = CleaningLadyTheme.typography.monoSmall
    val terminal = ClColors.isTerminal
    ClTopBar(
        tabs = {
            ClBarTab("Dashboard", selected = current == AppTab.DASHBOARD, onClick = { onSelect(AppTab.DASHBOARD) })
            ClBarTab(
                "Folder Scanner",
                selected = current == AppTab.SCANNER,
                onClick = { onSelect(AppTab.SCANNER) },
                icon = ClIcons.FolderSearch,
                trailing = { if (scanRunning) ScanSpinner() },
            )
            ClBarTab(
                "Content Extraction",
                selected = current == AppTab.EXTRACTION,
                onClick = { onSelect(AppTab.EXTRACTION) },
                trailing = {
                    if (current == AppTab.EXTRACTION) fileCount()
                },
            )
            ClBarTab(
                "Classification",
                selected = current == AppTab.CLASSIFICATION,
                onClick = { onSelect(AppTab.CLASSIFICATION) },
                trailing = {
                    if (reviewCount > 0) {
                        ClTooltip("Documents that need review") {
                            ClTabCount(reviewCount, ClColors.WarningTint, ClColors.Warning)
                        }
                    }
                },
            )
            ClBarTab(
                "Cleaning",
                selected = current == AppTab.CLEANING,
                onClick = { onSelect(AppTab.CLEANING) },
                trailing = {
                    if (readyCount > 0) {
                        ClTooltip("Files ready to file") {
                            ClTabCount(readyCount)
                        }
                    }
                },
            )
            if (!terminal && current != AppTab.DASHBOARD && folderPath != null) {
                Row(
                    Modifier.fillMaxHeight().padding(start = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TopBarDivider()
                    Text(folderPath, style = pathStyle, color = ClColors.TextSecondary, maxLines = 1)
                }
            }
        },
        trailing = {
            when {
                terminal -> ClBarPath(folderPath ?: "No folder selected", Modifier.padding(end = 14.dp))
                current == null -> Unit
                folderPath == null -> Text("No folder selected", style = CleaningLadyTheme.typography.caption, color = ClColors.TextSecondary)
                current == AppTab.DASHBOARD -> Text(folderPath, style = pathStyle, color = ClColors.TextSecondary)
            }
            // Shows the look it switches to: light → dark → terminal → light. Left out while the looks can't be switched.
            if (onNextAppearance != null) {
                val (nextIcon, nextName) = when (appearance.next()) {
                    ClAppearance.LIGHT -> ClIcons.Sun to "light"
                    ClAppearance.DARK -> ClIcons.Moon to "dark"
                    ClAppearance.TERMINAL -> ClIcons.Terminal to "terminal"
                }
                ClTooltip("${nextName.replaceFirstChar { it.uppercase() }} mode") {
                    ClBarIconButton(
                        nextIcon,
                        contentDescription = "Switch to $nextName mode",
                        onClick = onNextAppearance,
                        modifier = Modifier.padding(start = if (terminal) 0.dp else 14.dp),
                    )
                }
            }
            ClBarIconButton(
                ClIcons.Gear,
                contentDescription = "Settings",
                onClick = onGear,
                modifier = Modifier.padding(start = if (terminal) (if (onNextAppearance == null) 0.dp else 8.dp) else (if (onNextAppearance == null) 14.dp else 4.dp)),
                active = current == null,
            )
        },
    )
}

/** A tab's count: a [Tag], or in the terminal look a framed number. */
@Composable
fun ClTabCount(n: Int, background: Color = ClColors.NeutralPill, color: Color = ClColors.TextMuted) {
    if (ClColors.isTerminal) ClBarCount(n.toString())
    else Tag(n.toString(), background, color, padding = PaddingValues(horizontal = 7.dp, vertical = 1.dp))
}
