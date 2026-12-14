package cleaninglady.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.times
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.icon.ClIcons
import kotlinx.datetime.LocalDate


/** A4: width / height. */
private const val PAGE_ASPECT = 0.707f

/**
 * What the quick look asks of its screen: [onClose]; [onToggleText] (T, or the Original | Text
 * switch); [onShowPage], render a PDF page as it comes into view; [onPickDate], make a found date
 * the document's date (null: the found dates aren't clickable).
 */
class QuickLookCallbacks(
    val onClose: () -> Unit,
    val onToggleText: () -> Unit,
    val onShowPage: (index: Int) -> Unit,
    val onPickDate: ((LocalDate) -> Unit)? = null,
)

/**
 * The selected file large, over the file list (design: Space). ↑/↓ keep moving through the list
 * (the screen handles the keys); Space, Esc, the close button or a click beside it closes it. A PDF
 * or an image shows itself (the design shows the text), T switches to its text.
 * [details] ("Image · 2.4 MB") stands under "No preview available".
 */
@Composable
fun QuickLookOverlay(quickLook: QuickLook, details: String, callbacks: QuickLookCallbacks, modifier: Modifier = Modifier) {
    val magnifier = LocalMagnifier.current
    Box(
        modifier
            .fillMaxSize()
            .background(ClColors.Scrim)
            // Taps, not clickable: that would take the keyboard focus and read Space as a click.
            .pointerInput(Unit) { detectTapGestures { callbacks.onClose() } }
            .padding(horizontal = 32.dp, vertical = 28.dp),
    ) {
        val shape = ClShapes.Card
        Column(
            Modifier
                .fillMaxSize()
                .shadow(20.dp, shape)
                .clip(shape)
                .background(ClColors.Background)
                // Clicks on the preview itself don't close it.
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Header(quickLook, callbacks)
            // Another document starts afresh: at its top, nothing hovered.
            key(quickLook.name, quickLook.position) {
                MagnifierStage(enabled = magnifier.active(quickLook), modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        when (val content = quickLook.content) {
                            QuickLookContent.Loading -> Spinner()
                            is QuickLookContent.Image -> ImageView(content, quickLook.name, callbacks.onPickDate)
                            is QuickLookContent.Pdf -> PdfPages(content, callbacks)
                            is QuickLookContent.Page -> Page(content, callbacks.onPickDate)
                            QuickLookContent.None -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("No preview available", style = CleaningLadyTheme.typography.title)
                                Text(details, style = CleaningLadyTheme.typography.caption, color = ClColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
    // The lens is off whenever a quick look opens.
    DisposableEffect(Unit) { onDispose { magnifier.off() } }
}

@Composable
private fun Header(quickLook: QuickLook, callbacks: QuickLookCallbacks) {
    val caption = CleaningLadyTheme.typography.caption
    val border = ClColors.Border
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(ClColors.Surface)
            .drawBehind {
                val y = size.height - 0.5.dp.toPx()
                drawLine(border, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            .padding(start = 20.dp, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            quickLook.name,
            style = CleaningLadyTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text("${quickLook.position} of ${quickLook.count}", style = caption.copy(fontFeatureSettings = "tnum"), color = ClColors.TextSecondary, maxLines = 1)
        if (quickLook.switchable) ViewSwitch(quickLook.showingText) { callbacks.onToggleText() }
        val magnifier = LocalMagnifier.current
        val magnifiable = magnifier.available(quickLook)
        Text(
            buildList {
                add("↑↓ to browse")
                if (quickLook.switchable) add("T to switch")
                if (magnifiable) add("M to magnify")
                add("Space to close")
            }.joinToString(" · "),
            style = caption,
            color = ClColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (magnifiable || quickLook.switchable) {
            MagnifierButton(on = magnifier.active(quickLook), enabled = magnifiable, disabledReason = "Switch to Original to magnify") { magnifier.toggle(quickLook) }
        }
        ClIconButton(ClIcons.Close, "Close preview", onClick = { callbacks.onClose() }, iconSize = 14.dp, tooltip = "Close (Space)")
    }
}

/** "Original | Text", the shown one raised (as the design's segmented settings). Taps only: it takes no focus. */
@Composable
private fun ViewSwitch(showingText: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.clip(ClShapes.Row).background(ClColors.NeutralTint).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Segment("Original", selected = !showingText, onToggle)
        Segment("Text", selected = showingText, onToggle)
    }
}

@Composable
private fun Segment(label: String, selected: Boolean, onToggle: () -> Unit) {
    val shape = ClShapes.Chip
    val base = Modifier.height(26.dp)
    val modifier = if (selected) {
        base.shadow(1.dp, shape).clip(shape).background(ClColors.Surface)
    } else {
        base.pointerHoverIcon(PointerIcon.Hand).pointerInput(Unit) { detectTapGestures { onToggle() } }
    }
    ClTooltip("Switch with T") {
        Box(modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                style = CleaningLadyTheme.typography.caption,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) ClColors.Text else ClColors.TextSecondary,
            )
        }
    }
}

/**
 * A PDF's pages one under another, the first as large as fits, each rendered as it comes into view,
 * with the found dates marked where they are written.
 */
@Composable
private fun PdfPages(pdf: QuickLookContent.Pdf, callbacks: QuickLookCallbacks) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = minOf(maxWidth, maxHeight * (pdf.pages.firstOrNull()?.aspect ?: PAGE_ASPECT))
        val list = rememberLazyListState()
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(pdf.pages) { index, page -> PdfPageView(index, page, width, callbacks) }
        }
        ClVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun PdfPageView(index: Int, page: QuickLookPage, width: Dp, callbacks: QuickLookCallbacks) {
    // Asked again if the page was dropped from the view model's few kept pages.
    LaunchedEffect(index, page.bitmap == null) {
        if (page.bitmap == null) callbacks.onShowPage(index)
    }
    val height = width / page.aspect
    val shape = ClShapes.Swatch
    Box(Modifier.size(width, height).lensTarget(index, page.bitmap, page.marks).shadow(6.dp, shape).clip(shape).background(ClColors.Surface), contentAlignment = Alignment.Center) {
        val bitmap = page.bitmap
        if (bitmap == null) Spinner() else Image(bitmap, contentDescription = "Page ${index + 1}", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        page.marks.forEach { DateMarkBox(it, width, height, callbacks.onPickDate) }
    }
}

/** The image as large as fits, the found dates framed on it as on a PDF page. */
@Composable
private fun ImageView(image: QuickLookContent.Image, name: String, onPickDate: ((LocalDate) -> Unit)?) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val aspect = image.bitmap.width.toFloat() / image.bitmap.height.coerceAtLeast(1)
        val width = minOf(maxWidth, maxHeight * aspect)
        val height = width / aspect
        Box(Modifier.size(width, height).lensTarget("image", image.bitmap, image.marks)) {
            Image(image.bitmap, contentDescription = name, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
            image.marks.forEach { DateMarkBox(it, width, height, onPickDate) }
        }
    }
}

/** A found date on the page: green for the document's date, grey for another, which a click makes the document's date. */
@Composable
private fun BoxScope.DateMarkBox(mark: DateMark, pageWidth: Dp, pageHeight: Dp, onPickDate: ((LocalDate) -> Unit)?) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // The text's box is the glyphs' height: a little room around it reads as a marker.
    val textHeight = (mark.bottom - mark.top) * pageHeight
    val padX = 3.dp
    val padY = textHeight * 0.45f
    val color = when {
        mark.chosen -> ClColors.Accent
        hovered -> ClColors.AccentDark
        else -> ClColors.IconMuted
    }
    val shape = ClShapes.Swatch
    // Placed through the tooltip's modifier: the tooltip wraps the mark in a box of its own.
    val place = Modifier
        .align(Alignment.TopStart)
        .offset(x = mark.left * pageWidth - padX, y = mark.top * pageHeight - padY)
        .size(width = (mark.right - mark.left) * pageWidth + padX * 2, height = textHeight + padY * 2)
    val box = Modifier
        .fillMaxSize()
        .hoverable(interaction)
        .clip(shape)
        .background(color.copy(alpha = if (mark.chosen || hovered) 0.2f else 0.14f))
        .border(1.5.dp, color, shape)
    if (mark.chosen) {
        ClTooltip("The document’s date", place) { Box(box) }
    } else if (onPickDate == null) {
        Box(place.then(box))
    } else {
        ClTooltip("Use this date", place) {
            Box(box.pointerHoverIcon(PointerIcon.Hand).pointerInput(mark.date) { detectTapGestures { onPickDate(mark.date) } })
        }
    }
}

/**
 * The text on an A4 page as large as fits; it scrolls when longer than a page. The type scales
 * with the page (the design: 2.1% of its width).
 */
@Composable
private fun Page(page: QuickLookContent.Page, onPickDate: ((LocalDate) -> Unit)?) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val width = minOf(maxWidth, maxHeight * PAGE_ASPECT)
        val fontSize = (width.value * 0.021f).coerceAtLeast(10f).sp
        val shape = ClShapes.Swatch
        val list = rememberLazyListState()
        // Each document starts at its top.
        LaunchedEffect(page) { list.scrollToItem(0) }
        Box(
            Modifier
                .size(width, width / PAGE_ASPECT)
                .shadow(6.dp, shape)
                .clip(shape)
                .background(ClColors.Surface),
        ) {
            val style = CleaningLadyTheme.typography.body.copy(fontSize = fontSize, lineHeight = fontSize * 1.6f)
            LazyColumn(Modifier.fillMaxSize().padding(width * 0.08f), state = list) {
                itemsIndexed(page.lines) { _, line -> PageLine(line, style, onPickDate) }
                if (page.truncated) {
                    item {
                        Text("…", style = style, color = ClColors.IconMuted)
                    }
                }
            }
            ClVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

/** A line with a found date is tinted: green for the document's date, grey for another, which a click makes the document's date. */
@Composable
private fun PageLine(line: QuickLookLine, style: androidx.compose.ui.text.TextStyle, onPickDate: ((LocalDate) -> Unit)?) {
    val date = line.date
    val text = @Composable { modifier: Modifier ->
        Text(
            line.text.ifEmpty { " " },
            style = style,
            color = if (line.chosen) ClColors.AccentDark else ClColors.Text,
            fontWeight = if (line.chosen) FontWeight.SemiBold else FontWeight.Normal,
            // Every line padded alike, so a tinted one doesn't shift.
            modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
    }
    val shape = ClShapes.Swatch
    when {
        date == null -> text(Modifier)
        line.chosen -> text(Modifier.clip(shape).background(ClColors.AccentTint))
        onPickDate == null -> text(Modifier.clip(shape).background(ClColors.Divider))
        else -> ClTooltip("Use this date") {
            text(
                Modifier
                    .pointerHoverIcon(PointerIcon.Hand)
                    .pointerInput(date) { detectTapGestures { onPickDate(date) } }
                    .clip(shape)
                    .background(ClColors.Divider),
            )
        }
    }
}
