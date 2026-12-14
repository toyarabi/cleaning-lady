package cleaninglady.feature.scanner

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClButtonStyle
import cleaninglady.core.designsystem.component.ClVerticalScrollbar
import cleaninglady.core.designsystem.component.FileTypeIcon
import cleaninglady.core.designsystem.component.SectionLabel
import cleaninglady.core.designsystem.component.Tag
import cleaninglady.core.designsystem.component.clCard
import cleaninglady.core.designsystem.component.clClickable
import cleaninglady.core.designsystem.component.fileTypeBadge
import cleaninglady.core.designsystem.component.keepVisible
import cleaninglady.core.designsystem.component.topLine
import cleaninglady.core.designsystem.format.plural
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.PageRotation

internal const val InstallUrl = "https://tesseract-ocr.github.io/tessdoc/Installation.html"

/** Design `ROT_L`: what a turn does, in words. */
internal fun turnLabel(degrees: Int): String = when (degrees) {
    90 -> "Turn 90° right"
    180 -> "Turn 180°"
    270 -> "Turn 90° left"
    else -> "No change"
}

/** The tab's count: "—" while nothing is checked. */
internal fun rotationCount(state: RotationState): String = when (state.status) {
    RotationStatus.NoDetector, RotationStatus.CheckOff -> "—"
    else -> state.openCount.toString()
}

/**
 * The Rotation tab of the Folder Scanner (design screen 2b, `isRotTab`): the flagged pages by
 * file with before/after thumbnails and a side panel for the selected page. ↑/↓ move, ←/→ turn,
 * Enter (or "Correct") agrees with the turn, Space shows the page full size ([RotationFullSize]),
 * where the same keys keep working.
 */
@Composable
internal fun ColumnScope.RotationTab(state: RotationState, onAction: (RotationAction) -> Unit) {
    // The tab holds the keyboard focus for its shortcuts; a clicked button hands it back.
    val focus = remember { FocusRequester() }
    // Also when the rotate question, which takes the keys while open, closes.
    LaunchedEffect(state.confirm == null) { if (state.confirm == null) focus.requestFocus() }
    val act: (RotationAction) -> Unit = { action ->
        onAction(action)
        focus.requestFocus()
    }
    val listed = state.applying == null && state.pages.isNotEmpty() &&
        state.status != RotationStatus.NoDetector && state.status != RotationStatus.CheckOff
    Row(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || event.isMetaPressed || event.isCtrlPressed || event.isAltPressed) {
                    return@onPreviewKeyEvent false
                }
                if (!listed) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Escape -> if (state.fullSize) onAction(RotationAction.CloseFullSize) else return@onPreviewKeyEvent false
                    Key.DirectionUp -> onAction(RotationAction.SelectPrevious)
                    Key.DirectionDown -> onAction(RotationAction.SelectNext)
                    Key.DirectionLeft -> onAction(RotationAction.TurnSelected(-90))
                    Key.DirectionRight -> onAction(RotationAction.TurnSelected(90))
                    Key.Enter, Key.NumPadEnter -> onAction(RotationAction.Accept)
                    Key.Spacebar -> onAction(RotationAction.ToggleFullSize)
                    else -> return@onPreviewKeyEvent false
                }
                true
            },
    ) {
        Column(Modifier.weight(1f).fillMaxHeight().background(ClColors.Background)) {
            val report = state.report
            if (report != null && state.applying == null) {
                ReportBanner(report, onClose = { act(RotationAction.DismissReport) }, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
            }
            val applying = state.applying
            when {
                applying != null -> Applying(applying)
                state.status == RotationStatus.NoDetector -> NoDetector()
                state.status == RotationStatus.CheckOff -> CheckOff(onTurnOn = { act(RotationAction.TurnOnCheck) })
                listed -> {
                    PageList(state, act)
                    Footer(state, act)
                }
                state.status is RotationStatus.Checking -> Checking(state.status)
                else -> Empty(state)
            }
        }
        if (listed) SidePanel(state, act)
    }
}

// --- The list ---

@Composable
private fun ColumnScope.PageList(state: RotationState, onAction: (RotationAction) -> Unit) {
    val listState = rememberLazyListState()
    val selected = state.selected
    // The selected page's card stays in view as ↑/↓ move. Items: the summary, then per section its header and cards.
    LaunchedEffect(selected?.key) {
        var index = 1
        var target = -1
        for (section in state.sections) {
            index++
            for (file in section.files) {
                if (selected != null && section.sure == selected.sure && file.fileHash == selected.fileHash) target = index
                index++
            }
        }
        if (target >= 0) listState.keepVisible(target)
    }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "summary") { Summary(state) }
            for (section in state.sections) {
                item(key = "section-${section.sure}") { SectionHeader(section, Modifier.padding(top = 8.dp)) }
                items(section.files, key = { "${section.sure}-${it.fileHash.value}" }) { file ->
                    FileCard(file, state.thumbnails, state.selected?.key, onAction)
                }
            }
        }
        ClVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun Summary(state: RotationState) {
    val sure = state.sections.find { it.sure }?.pageCount ?: 0
    val unsure = state.sections.find { !it.sure }?.pageCount ?: 0
    val parts = listOfNotNull(
        sure.takeIf { it > 0 }?.let { "${plural(it.toLong(), "page", "pages")} ${if (it == 1) "looks" else "look"} rotated" },
        unsure.takeIf { it > 0 }?.let { "$it not sure" },
        (state.status as? RotationStatus.Checking)?.let { "checking ${it.done + 1} of ${it.total} files…" },
    )
    Text(parts.joinToString(" · "), style = CleaningLadyTheme.typography.bodySmall, color = ClColors.TextMuted)
}

@Composable
private fun SectionHeader(section: RotationSection, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
        SectionLabel(if (section.sure) "Rotated · ${section.pageCount}" else "Not sure · ${section.pageCount}")
        Text(
            if (section.sure) "The suggested turn is shown on the right" else "No suggestion — rotate by hand if it’s wrong",
            style = CleaningLadyTheme.typography.caption,
            color = ClColors.TextSecondary,
        )
    }
}

@Composable
private fun FileCard(file: RotationFile, thumbnails: Map<String, ImageBitmap>, selectedKey: String?, onAction: (RotationAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    val shape = ClShapes.Card
    val badge = fileTypeBadge(file.type, file.extension, mismatch = false)
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(2.dp, shape, ambientColor = Color.Black.copy(alpha = 0.2f), spotColor = Color.Black.copy(alpha = 0.2f))
            .clCard(),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).background(ClColors.SurfaceSubtle).padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileTypeIcon(badge.label, badge.color)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(file.name, style = typography.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(file.copies.first().folder, style = typography.monoCaption, color = ClColors.TextSecondary, maxLines = 1)
            }
            val pages = if (file.isImage) "Image" else "${file.pages.size} of ${plural((file.pageCount ?: 0).toLong(), "page", "pages")}"
            val copies = if (file.copies.size > 1) " · ${file.copies.size} copies" else ""
            Text(pages + copies, style = typography.caption, color = ClColors.TextSecondary, maxLines = 1)
        }
        file.pages.forEach { page ->
            PageRow(
                page = page,
                image = file.isImage,
                thumbnail = thumbnails[page.key],
                selected = page.key == selectedKey,
                onAction = onAction,
            )
        }
    }
}

@Composable
private fun PageRow(page: RotationPage, image: Boolean, thumbnail: ImageBitmap?, selected: Boolean, onAction: (RotationAction) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clClickable(interaction, focusRing = false, selected = selected) { onAction(RotationAction.Select(page.key)) }
            .background(if (selected) ClColors.AccentTint else if (hovered) ClColors.SurfaceSubtle else ClColors.Surface)
            .topLine(ClColors.Divider)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val box = if (image) ClColors.ImageBackdrop else ClColors.NeutralPill
            Thumbnail(thumbnail, degrees = 0, ring = ClColors.Border, background = box)
            Icon(ClIcons.ArrowRight, contentDescription = "becomes", tint = ClColors.IconMuted, modifier = Modifier.size(14.dp))
            Thumbnail(thumbnail, degrees = page.turn, ring = if (page.turn == 0) ClColors.Border else ClColors.Accent, background = box)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (image) "Image" else "Page ${page.page} of ${page.pageCount}",
                    style = CleaningLadyTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                PageTag(page)
            }
            // On the second line: beside the tag it was squeezed to a letter column when the row was narrow.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(pageSubline(page), style = CleaningLadyTheme.typography.caption, color = ClColors.TextSecondary, maxLines = 1)
                if (page.checked) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(ClIcons.Check, contentDescription = null, tint = ClColors.AccentDark, modifier = Modifier.size(12.dp))
                        Text("Checked", style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.SemiBold, color = ClColors.AccentDark, maxLines = 1)
                    }
                }
            }
        }
        TurnButtons(page, onAction)
    }
}

@Composable
internal fun PageTag(page: RotationPage) {
    val (text, background, color) = when {
        page.looksRight -> Triple("Original kept", ClColors.NeutralPill, ClColors.TextMuted)
        page.turn == 0 -> Triple(if (page.sure) "No change" else "No suggestion", ClColors.NeutralPill, ClColors.TextMuted)
        page.changed || !page.sure -> Triple(turnLabel(page.turn), ClColors.AccentTint, ClColors.AccentDark)
        else -> Triple(turnLabel(page.turn), ClColors.InfoTint, ClColors.InfoDark)
    }
    Tag(text, background, color, padding = PaddingValues(horizontal = 8.dp, vertical = 2.dp))
}

/**
 * Tesseract's orientation confidence isn't a percentage, so the design's "96% sure" is words
 * here: 5 and above counts as sure (all right in the tests), from 10 very sure.
 */
internal fun pageSubline(page: RotationPage): String = when {
    page.looksRight -> "Won’t be rotated"
    !page.sure && page.turn == 0 -> "Couldn’t tell which way is up — rotate it if it’s wrong"
    page.changed && page.sure -> "Changed by you · suggested ${turnLabel(page.suggested ?: 0).lowercase()}"
    !page.sure -> "Rotated by you"
    else -> "Suggested · ${if (page.confidence >= PageRotation.VERY_SURE) "very sure" else "sure"}"
}

@Composable
internal fun TurnButtons(page: RotationPage, onAction: (RotationAction) -> Unit) {
    if (page.looksRight) {
        ClButton("Undo", onClick = { onAction(RotationAction.LooksRight(page.key, false)) }, style = ClButtonStyle.Quiet, size = ClButtonSize.Compact, fontWeight = FontWeight.SemiBold)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        ClButton(null, icon = ClIcons.RotateLeft, tooltip = "Rotate left (←)", onClick = { onAction(RotationAction.Turn(page.key, -90)) }, style = ClButtonStyle.Quiet, size = ClButtonSize.Compact, fontWeight = FontWeight.SemiBold)
        ClButton(null, icon = ClIcons.RotateRight, tooltip = "Rotate right (→)", onClick = { onAction(RotationAction.Turn(page.key, 90)) }, style = ClButtonStyle.Quiet, size = ClButtonSize.Compact, fontWeight = FontWeight.SemiBold)
        ClButton("180°", tooltip = "Rotate 180°", onClick = { onAction(RotationAction.Turn(page.key, 180)) }, style = ClButtonStyle.Quiet, size = ClButtonSize.Compact, fontWeight = FontWeight.SemiBold)
        ClButton(
            "Correct",
            tooltip = "The turn shown is right: mark it checked (Enter)",
            onClick = { onAction(RotationAction.AcceptPage(page.key)) },
            modifier = Modifier.padding(start = 4.dp), style = ClButtonStyle.Quiet, size = ClButtonSize.Compact, fontWeight = FontWeight.SemiBold,
        )
        ClButton(
            "Keep original",
            tooltip = "Don’t rotate: the page is fine as it is in the file",
            onClick = { onAction(RotationAction.LooksRight(page.key, true)) }, style = ClButtonStyle.Quiet, size = ClButtonSize.Compact, fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * [bitmap] turned [degrees] clockwise in a 56dp box (design: before/after). Fitted into a square
 * first, so a quarter turn still fits. Without a picture yet, the design's drawn page stands in.
 */
@Composable
private fun Thumbnail(bitmap: ImageBitmap?, degrees: Int, ring: Color, background: Color, size: Dp = 56.dp) {
    val shape = ClShapes.Chip
    Box(
        Modifier.size(size).clip(shape).background(background).border(1.5.dp, ring, shape),
        contentAlignment = Alignment.Center,
    ) {
        TurnedPicture(bitmap, degrees, Modifier.size(size - 8.dp))
    }
}

/** The picture fitted into a square [modifier] and turned [degrees] clockwise, animated. */
@Composable
internal fun TurnedPicture(bitmap: ImageBitmap?, degrees: Int, modifier: Modifier) {
    val angle by animateFloatAsState(degrees.toFloat(), tween(200), label = "turn")
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier.graphicsLayer { rotationZ = angle })
    } else {
        Box(modifier.graphicsLayer { rotationZ = angle }, contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    // The design's 32×42 page, scaled with the box.
                    .fillMaxHeight(0.86f)
                    .aspectRatio(32f / 42f)
                    .shadow(1.dp, ClShapes.Dot)
                    .background(ClColors.Surface)
                    .padding(horizontal = 4.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                PageLine(0.7f, 3.dp, ClColors.TextMuted)
                PageLine(0.4f, 2.dp, ClColors.IconMuted)
                repeat(2) { PageLine(1f, 2.dp, ClColors.BorderStrong) }
                PageLine(0.8f, 2.dp, ClColors.BorderStrong)
                PageLine(0.6f, 2.dp, ClColors.BorderStrong)
            }
        }
    }
}

@Composable
private fun PageLine(width: Float, height: Dp, color: Color) {
    Box(Modifier.fillMaxWidth(width).height(height).clip(RoundedCornerShape(1.dp)).background(color))
}

// --- Bottom bar ---

@Composable
private fun Footer(state: RotationState, onAction: (RotationAction) -> Unit) {
    val pages = state.toTurn
    val files = state.filesToRotate
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(ClColors.Surface)
            .topLine(ClColors.Border)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            when {
                pages.isNotEmpty() -> "${plural(pages.size.toLong(), "page", "pages")} in ${plural(files.toLong(), "file", "files")} will be turned"
                state.pages.all { it.looksRight } -> "Nothing to rotate — every page is marked as right"
                else -> "Nothing to rotate yet"
            },
            style = CleaningLadyTheme.typography.bodySmall,
            color = ClColors.TextSecondary,
            modifier = Modifier.weight(1f),
        )
        ClButton(
            "Dismiss all",
            onClick = { onAction(RotationAction.DismissAll) },
            size = ClButtonSize.Small,
            tooltip = "Mark every page as right — nothing is changed on disk",
        )
        ClButton(
            "Rotate ${plural(files.toLong(), "file", "files")}",
            onClick = { onAction(RotationAction.Rotate) },
            style = ClButtonStyle.Primary,
            size = ClButtonSize.Small,
            icon = ClIcons.RotateRight,
            enabled = files > 0,
        )
    }
}

// --- Side panel ---

// --- Full size ---

// --- Other states ---

// --- Confirmation ---
