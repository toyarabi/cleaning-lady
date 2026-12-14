package cleaninglady.feature.classification

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClButtonStyle
import cleaninglady.core.designsystem.component.ClLink
import cleaninglady.core.designsystem.component.ClTextField
import cleaninglady.core.designsystem.component.ClTooltip
import cleaninglady.core.designsystem.component.DetailPanelFrame
import cleaninglady.core.designsystem.component.KeyCap
import cleaninglady.core.designsystem.component.PreviewThumbnail
import cleaninglady.core.designsystem.component.PrimaryButton
import cleaninglady.core.designsystem.component.SideCard
import cleaninglady.core.designsystem.component.Spinner
import cleaninglady.core.designsystem.component.bottomLine
import cleaninglady.core.designsystem.component.clClickable
import cleaninglady.core.designsystem.component.colors
import cleaninglady.core.designsystem.component.fileTypeBadge
import cleaninglady.core.designsystem.format.formatSize
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.DocumentType
import kotlinx.datetime.LocalDate

// The Classification screen's detail panel: the selected document's type, date and review.

@Composable
internal fun DetailPanel(
    detail: DocumentDetail,
    onAction: (ClassificationAction) -> Unit,
    onTypingChange: (Boolean) -> Unit,
    onDoneTyping: () -> Unit,
) {
    val typography = CleaningLadyTheme.typography
    val row = detail.row
    val classified = row.status as? DocumentStatus.Classified
    DetailPanelFrame(DetailWidth, footer = classified?.let { { ReviewFooter(detail, it, onAction) } }) {
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            PreviewThumbnail(detail.thumbnail, fileTypeBadge(row.fileType, row.extension, row.extensionMismatch))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(row.name, style = typography.title)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${row.kind.label} · ${formatSize(row.size)}", style = typography.caption, color = ClColors.TextSecondary, modifier = Modifier.weight(1f))
                    ClLink("View extracted text", { onAction(ClassificationAction.ViewText) }, small = true)
                }
            }
            if (row.leftOut) {
                SideCard {
                    Text(
                        "Left out. Extraction, Classification and Cleaning skip this document until you include it again.",
                        style = typography.caption.copy(lineHeight = 18.sp),
                        color = ClColors.TextSecondary,
                    )
                    ClButton("Include again", { onAction(ClassificationAction.ToggleLeftOut(row.fileHash)) }, icon = ClIcons.LeftOut, style = ClButtonStyle.Bar, size = ClButtonSize.Mini)
                }
            }
            when (val status = row.status) {
                is DocumentStatus.Classified -> {
                    if (status.needsReview) ReviewNote(status)
                    TypeCard(status, detail.reason, detail.destination, onAction)
                    // Its type's folder has no date in it (e.g. Unclassified): the date isn't used, so it isn't asked for.
                    if (status.dateRequired) DateCard(detail, status, onAction, onTypingChange, onDoneTyping)
                }
                DocumentStatus.NoText -> NoTextCard(row.leftOut, onAction)
                DocumentStatus.NotClassified -> SideCard {
                    Text("Not classified yet.", style = typography.caption, color = ClColors.TextSecondary)
                    if (!row.leftOut) ClButton("Classify document", { onAction(ClassificationAction.Classify(row.fileHash)) }, Modifier.fillMaxWidth(), ClButtonStyle.Accent, ClButtonSize.Medium, ClIcons.Sparkle)
                }
                DocumentStatus.Classifying -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spinner(periodMillis = 800)
                    Text("Classifying…", style = typography.caption, color = ClColors.AccentDark)
                }
                is DocumentStatus.Queued -> Text(queuedNote(status.position), style = typography.caption, color = ClColors.TextSecondary)
            }
            if (!row.leftOut) {
                ClButton("Leave out", { onAction(ClassificationAction.ToggleLeftOut(row.fileHash)) }, icon = ClIcons.LeftOut, style = ClButtonStyle.Bar, size = ClButtonSize.Mini)
            }
        }
    }
}

/** Confirm (or Confirmed · Next), the keys hint and Re-run, under a classified document's details. */
@Composable
private fun ReviewFooter(detail: DocumentDetail, status: DocumentStatus.Classified, onAction: (ClassificationAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    val row = detail.row
    val blocked = detail.dateInvalid || (status.date == null && status.dateRequired)
    Column(
        Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val confirmed = status.reviewed && !blocked
        if (confirmed) {
            ClButton("Confirmed · Next", { onAction(ClassificationAction.Confirm) }, Modifier.fillMaxWidth(), ClButtonStyle.Success, icon = ClIcons.Check)
        } else {
            PrimaryButton(
                "Confirm & next",
                onClick = { onAction(ClassificationAction.Confirm) },
                enabled = !blocked,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            when {
                blocked -> "Add a date to confirm"
                confirmed -> "Already confirmed · Enter moves to the next file"
                else -> "Enter to confirm · $typeKeyRange to change type"
            },
            style = typography.captionSmall,
            color = ClColors.IconMuted,
        )
        // Typed by hand: no text for the model to read again.
        if (!status.byHand) {
            ClButton(
                "Re-run this file",
                { onAction(ClassificationAction.Classify(row.fileHash)) },
                Modifier.padding(top = 6.dp).fillMaxWidth(),
                size = ClButtonSize.Medium,
                icon = ClIcons.Rescan,
                fontWeight = FontWeight.SemiBold,
            ) { KeyCap("R") }
        }
    }
}

@Composable
private fun ReviewNote(status: DocumentStatus.Classified) {
    val shape = ClShapes.Panel
    Row(
        Modifier.fillMaxWidth().clip(shape).background(ClColors.WarningTint).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(ClIcons.Warning, contentDescription = null, tint = ClColors.Warning, modifier = Modifier.padding(top = 1.dp).size(16.dp))
        Text(
            when {
                status.overflow -> "The text was too long for the model; it may have missed the start. Check the type and date, then confirm."
                status.noText -> "No text was found in this image, so it was taken for a photo without asking the model. Check it, then confirm."
                status.byHand -> "No text was extracted from this file, so you picked its type by hand. Check it, then confirm."
                status.confidence == null -> "The model gave no confidence. Check the type and date, then confirm."
                else -> "Low confidence (${confidenceText(status.confidence)}). Check the type and date, then confirm."
            },
            style = CleaningLadyTheme.typography.caption.copy(lineHeight = 18.sp),
            color = ClColors.WarningDark,
        )
    }
}

/** A document without extracted text: the model can't classify it, so its type is picked here by hand. */
@Composable
private fun NoTextCard(leftOut: Boolean, onAction: (ClassificationAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    SideCard {
        CardHeader("Document type", reset = null) {}
        Text(
            "No text was extracted from this file (not extracted yet, or it couldn’t be read), so the model can’t classify it. " +
                if (leftOut) "Include it again to pick its type." else "Pick its type by hand ($typeKeyRange), then confirm.",
            style = typography.caption.copy(lineHeight = 18.sp),
            color = ClColors.TextSecondary,
        )
        if (!leftOut) TypeButtons(selected = null, onAction)
    }
}

/** One button per type, two per row, with its key. */
@Composable
private fun TypeButtons(selected: DocumentType?, onAction: (ClassificationAction) -> Unit) {
    DocumentType.entries.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { type ->
                TypeButton(type, key = typeKeyLabel(type), on = type == selected, Modifier.weight(1f)) {
                    onAction(ClassificationAction.PickType(type))
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun TypeCard(status: DocumentStatus.Classified, reason: String?, destination: String?, onAction: (ClassificationAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    SideCard {
        CardHeader("Document type", reset = "Reset".takeIf { status.typeCorrected }) { onAction(ClassificationAction.ResetType) }
        TypeButtons(selected = status.type, onAction)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ClIcons.Folder, contentDescription = null, tint = ClColors.IconMuted, modifier = Modifier.size(14.dp))
            if (destination != null) {
                Text("Goes to", style = typography.captionSmall, color = ClColors.TextSecondary)
                Text(destination, style = typography.monoTiny, color = ClColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text("Not sorted: turned off in Settings", style = typography.captionSmall, color = ClColors.TextSecondary)
            }
        }
        Text(
            if (status.noText) "No text in the image: suggested ${status.modelType.label}"
            else if (status.byHand) "No text extracted: type picked by hand"
            else if (status.byFormat) "An ebook file: ${status.modelType.label} without asking the model"
            else "Model suggested ${status.modelType.label}" + (status.confidence?.let { " · ${confidenceText(it)} confidence" } ?: ""),
            style = typography.captionSmall,
            color = ClColors.TextSecondary,
        )
        reason?.let { Text("“$it”", style = typography.captionSmall.copy(lineHeight = 17.sp), color = ClColors.IconMuted) }
    }
}

@Composable
private fun TypeButton(type: DocumentType, key: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = type.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = ClShapes.IconTile
    Row(
        modifier
            .height(42.dp)
            .clClickable(interaction, cornerRadius = 9.dp, selected = on, onClick = onClick)
            .clip(shape)
            .background(if (on) colors.tint else ClColors.Surface)
            .border(if (on) 2.dp else 1.dp, if (on) colors.dot else if (hovered) ClColors.IconMuted else ClColors.Border, shape)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).clip(ClShapes.Swatch).background(colors.dot))
        Text(
            type.label,
            style = CleaningLadyTheme.typography.bodySmall,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
            color = if (on) colors.text else ClColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (key.isNotEmpty()) KeyCap(key)
    }
}

@Composable
private fun DateCard(
    detail: DocumentDetail,
    status: DocumentStatus.Classified,
    onAction: (ClassificationAction) -> Unit,
    onTypingChange: (Boolean) -> Unit,
    onDoneTyping: () -> Unit,
) {
    val typography = CleaningLadyTheme.typography
    SideCard {
        CardHeader("Document date", reset = "Reset to detected".takeIf { status.dateCorrected }) { onAction(ClassificationAction.ResetDate) }
        ClTextField(
            detail.dateText,
            onValueChange = { onAction(ClassificationAction.EditDate(it)) },
            modifier = Modifier
                .onFocusChanged { onTypingChange(it.hasFocus) }
                // Enter or Escape leaves the field, so the next Enter confirms.
                .onPreviewKeyEvent { event ->
                    val done = event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Escape
                    if (done && event.type == KeyEventType.KeyDown) {
                        onAction(ClassificationAction.DateTypingDone)
                        onDoneTyping()
                    }
                    done
                },
            isError = detail.dateInvalid,
        )
        // The field leaves the composition (another document, a non-classified one) without a focus change.
        DisposableEffect(Unit) { onDispose { onTypingChange(false) } }
        if (detail.dateInvalid) {
            Text(
                if (detail.dateText.isBlank()) "Enter a date — it’s used to sort and file this document." else "Enter the date as YYYY-MM-DD or DD-MM-YYYY, e.g. 2026-09-18.",
                style = typography.captionSmall,
                color = ClColors.DangerText,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (detail.foundDates.isEmpty()) "No dates found in the text." else "Dates found in the text",
                style = typography.captionSmall,
                color = ClColors.TextSecondary,
            )
            detail.foundDates.forEach { option -> FoundDateButton(option) { onAction(ClassificationAction.PickDate(option.date)) } }
        }
    }
}

@Composable
private fun FoundDateButton(option: FoundDateOption, onClick: () -> Unit) {
    val typography = CleaningLadyTheme.typography
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = ClShapes.Row
    val excerpt = option.excerpt
    val button = @Composable {
        Column(
            Modifier
                .fillMaxWidth()
                .clClickable(interaction, cornerRadius = 8.dp, onClick = onClick)
                .clip(shape)
                .background(if (option.chosen) ClColors.AccentTint else ClColors.Surface)
                .border(1.dp, if (option.chosen) ClColors.Accent else if (hovered) ClColors.IconMuted else ClColors.Border, shape)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatDate(option.date),
                    style = typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (option.chosen) ClColors.AccentDark else ClColors.Text,
                )
                if (option.modelPick) {
                    Text(
                        "Model pick",
                        style = typography.pill.copy(fontSize = 11.5.sp),
                        color = ClColors.TextSecondary,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(ClColors.NeutralTint).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (option.chosen) Icon(ClIcons.Check, contentDescription = "Chosen", tint = ClColors.Accent, modifier = Modifier.size(14.dp))
            }
            Text(option.context, style = typography.monoTiny, color = ClColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (excerpt == null) {
        ClTooltip("Use this date") { button() }
    } else {
        // As in the design: the card shows at once, to the left of the button, while it is hovered.
        Box {
            button()
            if (hovered) ExcerptCard(option.date, excerpt)
        }
    }
}

/**
 * The lines around a found date, its line marked, so the date can be told apart in a long document
 * (design: 380 wide, 12 left of the button, 20 above its top, kept 12 inside the window).
 */
@Composable
private fun ExcerptCard(date: LocalDate, excerpt: DateExcerpt) {
    val typography = CleaningLadyTheme.typography
    val density = LocalDensity.current
    val position = remember(density) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val margin = with(density) { 12.dp.roundToPx() }
                val above = with(density) { 20.dp.roundToPx() }
                val x = maxOf(margin, anchorBounds.left - margin - popupContentSize.width)
                val y = (anchorBounds.top - above).coerceAtMost(windowSize.height - margin - popupContentSize.height).coerceAtLeast(margin)
                return IntOffset(x, y)
            }
        }
    }
    val shape = ClShapes.Panel
    val lineStyle = typography.monoTiny.copy(lineHeight = 19.sp)
    Popup(popupPositionProvider = position) {
        Column(
            Modifier
                .width(380.dp)
                .shadow(12.dp, shape)
                .clip(shape)
                .background(ClColors.Surface)
                .border(1.dp, ClColors.Border, shape),
        ) {
            Row(
                Modifier.fillMaxWidth().bottomLine(ClColors.Divider).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val header = typography.captionSmall
                Text(formatDate(date), style = header, fontWeight = FontWeight.SemiBold, color = ClColors.Text)
                Text("Line ${excerpt.lineNumber} of ${excerpt.lineCount}", style = header, color = ClColors.TextSecondary)
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                @Composable
                fun line(text: String, color: Color = ClColors.TextMuted) =
                    Text(text.ifEmpty { " " }, style = lineStyle, color = color, modifier = Modifier.padding(horizontal = 4.dp))
                if (excerpt.moreBefore) line("…", ClColors.IconMuted)
                excerpt.before.forEach { line(it) }
                Text(
                    excerpt.line,
                    style = lineStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = ClColors.AccentDark,
                    modifier = Modifier.fillMaxWidth().clip(ClShapes.Small).background(ClColors.AccentTint).padding(horizontal = 4.dp),
                )
                excerpt.after.forEach { line(it) }
                if (excerpt.moreAfter) line("…", ClColors.IconMuted)
            }
        }
    }
}

@Composable
private fun CardHeader(title: String, reset: String?, onReset: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.SemiBold, color = ClColors.TextMuted, modifier = Modifier.weight(1f))
        reset?.let { ClLink(it, onReset, small = true) }
    }
}

/** The number keys, in the order they pick types: 1 … 9, then 0. */
private val digitKeys = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine, Key.Zero)

/** The types number keys pick, in [DocumentType.entries] order: all but Photo and Ebook, which have P and E. */
private fun digitTypes(): List<DocumentType> = DocumentType.entries - DocumentType.PHOTO - DocumentType.EBOOK

/** The key that picks [type]: 1 … 9, then 0 (a type after the tenth has none), P for Photo, E for Ebook. */
internal fun typeKey(type: DocumentType): Key? = when (type) {
    DocumentType.PHOTO -> Key.P
    DocumentType.EBOOK -> Key.E
    else -> digitKeys.getOrNull(digitTypes().indexOf(type))
}

/** The type [key] picks, null when it picks none. */
internal fun typeOfKey(key: Key): DocumentType? = DocumentType.entries.firstOrNull { typeKey(it) == key }

/** The label of [type]'s key: "1" … "9", "0", "P", "E", or "" without one. */
private fun typeKeyLabel(type: DocumentType): String = when (val key = typeKey(type)) {
    null -> ""
    Key.P -> "P"
    Key.E -> "E"
    else -> ((digitKeys.indexOf(key) + 1) % 10).toString()
}

/** "1–9, 0, P, E", or "1–6, P, E" for fewer types. */
internal val typeKeyRange: String
    get() {
        val digits = minOf(digitTypes().size, digitKeys.size)
        return when (digits) {
            10 -> "1–9, 0"
            1 -> "1"
            else -> "1–$digits"
        } + ", P, E"
    }

/** A queued document's note, in its row's tooltip and the detail panel: "#3 in the queue. …". */
internal fun queuedNote(position: Int): String =
    if (position == 1) "#1 in the queue. It’s classified next." else "#$position in the queue. It’s classified once the documents ahead of it are done."
