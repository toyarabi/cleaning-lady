package cleaninglady.feature.scanner

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClOnDark
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClButtonStyle
import cleaninglady.core.designsystem.component.ClLink
import cleaninglady.core.designsystem.component.KeyHint
import cleaninglady.core.designsystem.component.startLine
import cleaninglady.core.designsystem.component.topLine
import cleaninglady.core.designsystem.icon.ClIcons

// The Rotation tab's side panel and full-size view of the selected page.

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SidePanel(state: RotationState, onAction: (RotationAction) -> Unit) {
    val page = state.selected ?: return
    val file = state.selectedFile ?: return
    val large = state.largePreview
    val width by animateDpAsState(if (large) 540.dp else 380.dp, tween(200), label = "panel")
    val boxHeight by animateDpAsState(if (large) 512.dp else 352.dp, tween(200), label = "box")
    val typography = CleaningLadyTheme.typography
    Column(
        Modifier
            .width(width)
            .fillMaxHeight()
            .background(ClColors.Surface)
            .startLine(ClColors.Border),
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(file.name, style = typography.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (if (file.isImage) "" else "Page ${page.page} of ${page.pageCount} · ") + file.copies.first().folder,
                    style = typography.monoCaption,
                    color = ClColors.TextSecondary,
                )
            }
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .height(boxHeight)
                    .clip(ClShapes.Row)
                    .background(if (file.isImage) ClColors.ImageBackdrop else ClColors.NeutralPill),
                contentAlignment = Alignment.Center,
            ) {
                val side = minOf(maxWidth, maxHeight) - 16.dp
                val picture = state.preview?.bitmap ?: state.thumbnails[page.key]
                TurnedPicture(picture, page.turn, Modifier.size(side))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (page.turn == 0) "As scanned" else "With “${turnLabel(page.turn).lowercase()}” applied",
                    style = typography.caption,
                    color = ClColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                ClLink(if (large) "Smaller preview" else "Larger preview", onClick = { onAction(RotationAction.ToggleLargePreview) })
                ClButton("Full size", { onAction(RotationAction.ToggleFullSize) }, style = ClButtonStyle.Quiet, size = ClButtonSize.Mini, icon = ClIcons.Expand, tooltip = "Full size (Space)")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PageTag(page)
                Text(pageSubline(page), style = typography.caption, color = ClColors.TextSecondary)
            }
            TurnButtons(page, onAction)
        }
        FlowRow(
            Modifier.fillMaxWidth().topLine(ClColors.Divider).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KeyHint(listOf("↑", "↓"), "move")
            KeyHint(listOf("←", "→"), "rotate")
            KeyHint(listOf("Enter"), "correct")
            KeyHint(listOf("Space"), "full size")
        }
    }
}

/**
 * The selected page over the whole screen, dark around it (design `rotFullOn`), with its turn
 * applied. The tab keeps the keyboard: ↑/↓ move to another page, ←/→ turn it, Enter marks it
 * correct, Space or Esc close. Clicking beside the page closes it. The buttons react to taps only,
 * so the keyboard focus stays with the tab.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RotationFullSize(state: RotationState, onAction: (RotationAction) -> Unit) {
    val page = state.selected ?: return
    val file = state.selectedFile ?: return
    val typography = CleaningLadyTheme.typography
    val noTaps = Modifier.pointerInput(Unit) { detectTapGestures { } }
    Column(
        Modifier
            .fillMaxSize()
            .background(ClOnDark.Panel)
            .pointerInput(Unit) { detectTapGestures { onAction(RotationAction.CloseFullSize) } },
    ) {
        Row(
            noTaps.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(file.name, style = typography.titleLarge, color = ClOnDark.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (if (file.isImage) "" else "Page ${page.page} of ${page.pageCount} · ") + file.copies.first().folder,
                    style = typography.monoCaption,
                    color = ClOnDark.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val pages = state.pages
            Text(
                "${pages.indexOfFirst { it.key == page.key } + 1} of ${pages.size}",
                style = typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = ClOnDark.TextSecondary,
            )
            ClButton(null, icon = ClIcons.Close, tooltip = "Close (Esc)", onClick = { onAction(RotationAction.CloseFullSize) }, style = ClButtonStyle.OnDark, size = ClButtonSize.Small, fontWeight = FontWeight.SemiBold, takesFocus = false)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val picture = state.preview?.bitmap ?: state.thumbnails[page.key]
            TurnedPicture(picture, page.turn, noTaps.size(minOf(maxWidth, maxHeight)))
        }
        FlowRow(
            noTaps.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PageTag(page)
                Text(
                    if (page.turn == 0) "As scanned" else "With “${turnLabel(page.turn).lowercase()}” applied",
                    style = typography.caption,
                    color = ClOnDark.TextSecondary,
                )
            }
            if (page.looksRight) {
                ClButton("Undo", onClick = { onAction(RotationAction.LooksRight(page.key, false)) }, style = ClButtonStyle.OnDark, size = ClButtonSize.Small, fontWeight = FontWeight.SemiBold, takesFocus = false)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ClButton(null, icon = ClIcons.RotateLeft, tooltip = "Rotate left (←)", onClick = { onAction(RotationAction.Turn(page.key, -90)) }, style = ClButtonStyle.OnDark, size = ClButtonSize.Small, fontWeight = FontWeight.SemiBold, takesFocus = false)
                    ClButton(null, icon = ClIcons.RotateRight, tooltip = "Rotate right (→)", onClick = { onAction(RotationAction.Turn(page.key, 90)) }, style = ClButtonStyle.OnDark, size = ClButtonSize.Small, fontWeight = FontWeight.SemiBold, takesFocus = false)
                    ClButton("180°", tooltip = "Rotate 180°", onClick = { onAction(RotationAction.Turn(page.key, 180)) }, style = ClButtonStyle.OnDark, size = ClButtonSize.Small, fontWeight = FontWeight.SemiBold, takesFocus = false)
                    ClButton(
                        "Correct",
                        tooltip = "The turn shown is right: mark it checked (Enter)",
                        onClick = { onAction(RotationAction.AcceptPage(page.key)) },
                        modifier = Modifier.padding(start = 4.dp), style = ClButtonStyle.OnDark, size = ClButtonSize.Small, fontWeight = FontWeight.SemiBold, takesFocus = false,
                    )
                    ClButton(
                        "Keep original",
                        tooltip = "Don’t rotate: the page is fine as it is in the file",
                        onClick = { onAction(RotationAction.LooksRight(page.key, true)) }, style = ClButtonStyle.OnDark, size = ClButtonSize.Small, fontWeight = FontWeight.SemiBold, takesFocus = false,
                    )
                }
            }
            Text("↑ ↓ next page · ← → rotate · Enter correct · Esc close", style = typography.captionSmall, color = ClOnDark.TextSecondary)
        }
    }
}
