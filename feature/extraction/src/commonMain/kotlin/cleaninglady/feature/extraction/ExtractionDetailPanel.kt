package cleaninglady.feature.extraction

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClButtonStyle
import cleaninglady.core.designsystem.component.ClLink
import cleaninglady.core.designsystem.component.ClVerticalScrollbar
import cleaninglady.core.designsystem.component.CopyButton
import cleaninglady.core.designsystem.component.DetailPanelFrame
import cleaninglady.core.designsystem.component.PreviewThumbnail
import cleaninglady.core.designsystem.component.PrimaryButton
import cleaninglady.core.designsystem.component.SecondaryButton
import cleaninglady.core.designsystem.component.SideCard
import cleaninglady.core.designsystem.component.Spinner
import cleaninglady.core.designsystem.component.fileTypeBadge
import cleaninglady.core.designsystem.format.formatSize
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.ExtractionMethod

// The Content Extraction screen's detail panel: the selected file, what was read from it, and its buttons.

@Composable
internal fun DetailPanel(detail: ContentDetail, supportedTypes: String, onAction: (ExtractionAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    val row = detail.row
    DetailPanelFrame(
        DetailWidth,
        footer = {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(
                        "Show in folder",
                        onClick = { onAction(ExtractionAction.ShowInFolder) },
                        modifier = Modifier.weight(1.5f),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    )
                    PrimaryButton(
                        "Open",
                        onClick = { onAction(ExtractionAction.OpenFile) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    )
                }
                ClButton(
                    if (row.leftOut) "Include again" else "Leave out",
                    onClick = { onAction(ExtractionAction.ToggleLeftOut(row.id)) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = ClIcons.LeftOut, style = ClButtonStyle.Bar, size = ClButtonSize.Mini,
                )
                detail.openError?.let { Text(it, style = typography.caption, color = ClColors.DangerText) }
            }
        },
    ) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp)) {
            PreviewThumbnail(detail.preview, fileTypeBadge(detail.row.type, detail.row.extension, detail.row.extensionMismatch))
            Text(row.name, style = typography.title, modifier = Modifier.padding(top = 18.dp))
            Text(
                "${row.kind.label} · ${formatSize(row.size)}",
                style = typography.caption,
                color = ClColors.TextSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
            ContentCard(detail, supportedTypes, onAction, Modifier.padding(top = 18.dp))
            Column(Modifier.padding(top = 18.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("Path", detail.path)
                Field("MIME type", detail.mimeType)
                Field("Detected by", detail.detectedBy)
                Field("Modified", detail.modifiedLabel)
                Field("SHA-256", row.fileHash.value) { CopyButton("Copy", row.fileHash.value, tooltip = "Copy full SHA-256") }
            }
        }
    }
}

@Composable
private fun ContentCard(detail: ContentDetail, supportedTypes: String, onAction: (ExtractionAction) -> Unit, modifier: Modifier) {
    val typography = CleaningLadyTheme.typography
    val status = detail.row.status
    SideCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Extracted content", style = typography.caption, fontWeight = FontWeight.SemiBold, color = ClColors.TextMuted, modifier = Modifier.weight(1f))
            if (status.done) ClLink("Re-run", { onAction(ExtractionAction.ExtractAgain(detail.row.id)) }, small = true)
        }
        val note = typography.caption.copy(lineHeight = 18.sp, color = ClColors.TextSecondary)
        if (detail.row.leftOut) {
            Text("Left out. Extraction, Classification and Cleaning skip this file until you include it again.", style = note)
            return@SideCard
        }
        when (status) {
            ContentStatus.NotSupported -> Text("Content extraction doesn’t read this file type yet. For now it reads $supportedTypes files.", style = note)
            ContentStatus.TurnedOff -> Text("Extraction of this file type is turned off in Settings → Extraction.", style = note)
            ContentStatus.NotExtracted -> {
                Text("Not extracted yet.", style = note)
                ClButton("Extract content", { onAction(ExtractionAction.Extract(detail.row.id)) }, Modifier.fillMaxWidth(), ClButtonStyle.Accent, ClButtonSize.Medium, ClIcons.Sparkle)
            }
            is ContentStatus.NeedsOcr -> {
                Text(
                    "${pagesLabel(status.pages, status.pageCount)} no readable text layer: a scan, or fonts the text can’t be read from. " +
                        "OCR reads them with GLM-OCR in Ollama, about half a minute per page.",
                    style = note,
                )
                ClButton("Read pages with OCR", { onAction(ExtractionAction.Extract(detail.row.id)) }, Modifier.fillMaxWidth(), ClButtonStyle.Accent, ClButtonSize.Medium, ClIcons.Sparkle)
                if (status.chars > 0) ExtractedText(status.chars, status.pageCount, detail.text)
            }
            is ContentStatus.Queued -> Text(queuedNote(status.position), style = note)
            ContentStatus.Extracting -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Spinner(periodMillis = 800)
                Text(
                    when (detail.row.method) {
                        ExtractionMethod.GLM_OCR -> "Recognising the text with GLM-OCR… this can take a minute."
                        ExtractionMethod.PDF_OCR -> "Reading the scanned pages with GLM-OCR… about half a minute per page."
                        else -> "Reading the file…"
                    },
                    style = typography.caption,
                    color = ClColors.AccentDark,
                )
            }
            is ContentStatus.Unreadable -> Text("Couldn’t read the text: ${status.reason}.", style = note)
            is ContentStatus.Extracted -> if (status.chars == 0L) {
                Text(
                    when (detail.row.method) {
                        ExtractionMethod.GLM_OCR -> "No text found in the image."
                        ExtractionMethod.PDF_OCR -> "No text found: GLM-OCR found none on the scanned pages."
                        ExtractionMethod.PLAIN_TEXT -> "No text found. The file holds only blank lines."
                        ExtractionMethod.OFFICE_DOCUMENT -> "No text found. The document is empty or holds only pictures."
                        else -> "No text found. The pages are blank or hold only drawings."
                    },
                    style = note,
                )
            } else {
                ExtractedText(status.chars, status.pageCount, detail.text)
            }
        }
    }
}

@Composable
private fun ColumnScope.ExtractedText(chars: Long, pageCount: Int?, text: DetailText?) {
    val typography = CleaningLadyTheme.typography
    val meta = listOfNotNull(
        pageCount?.let { if (it == 1) "1 page" else "$it pages" },
        "${groupThousands(chars)} characters",
    ).joinToString(" · ")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(meta, style = typography.captionSmall, color = ClColors.TextSecondary, modifier = Modifier.weight(1f))
        (text as? DetailText.Loaded)?.let { CopyButton("Copy text", it.fullText, tooltip = "Copy extracted text") }
    }
    val boxShape = ClShapes.Row
    val scroll = rememberScrollState()
    Box(
        Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(boxShape).background(ClColors.SurfaceSubtle).border(1.dp, ClColors.Divider, boxShape),
    ) {
        Box(Modifier.verticalScroll(scroll).padding(horizontal = 12.dp, vertical = 10.dp)) {
            when (text) {
                is DetailText.Loaded -> Text(text.text, style = typography.monoTiny.copy(lineHeight = 18.sp))
                is DetailText.Failed -> Text(text.message, style = typography.caption, color = ClColors.TextSecondary)
                DetailText.Loading, null -> Spinner()
            }
        }
        ClVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
    (text as? DetailText.Loaded)?.let { loaded ->
        val notes = listOfNotNull(
            when (loaded.method) {
                ExtractionMethod.PDF_TEXT_LAYER -> "Read from the PDF text layer."
                ExtractionMethod.GLM_OCR -> "Recognised by GLM-OCR in Ollama; it can misread characters."
                ExtractionMethod.PDF_OCR -> "Pages without a readable text layer were recognised by GLM-OCR in Ollama (it can misread characters); the rest is the PDF text layer."
                ExtractionMethod.PLAIN_TEXT -> "Read from the text file as it is."
                ExtractionMethod.OFFICE_DOCUMENT -> "Read from the document by Apache Tika; spreadsheet cells are separated by tabs."
            },
            when {
                !loaded.truncated -> null
                loaded.method == ExtractionMethod.PDF_OCR -> "Some pages weren’t read completely (only the first 5 and last 2 pages are read by OCR, or a page hit the reply limit)."
                else -> "The text was cut at the extraction limit."
            },
            "Showing the start; Copy text copies all of it.".takeIf { loaded.cutForDisplay },
        )
        Text(notes.joinToString(" "), style = typography.captionTiny, color = ClColors.TextSecondary)
    }
}

@Composable
private fun Field(label: String, value: String, action: (@Composable () -> Unit)? = null) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = CleaningLadyTheme.typography.caption, color = ClColors.TextSecondary, modifier = Modifier.weight(1f))
            action?.invoke()
        }
        Text(value, style = CleaningLadyTheme.typography.monoCaption, modifier = Modifier.padding(top = 3.dp))
    }
}

/** 24dp outline button that copies [text]; for a moment it turns accent and shows "Copied". */
@Composable
private fun CopyButton(label: String, text: String, tooltip: String) {
    CopyButton(text, tooltip) { copied ->
        Icon(
            if (copied) ClIcons.Check else ClIcons.Copy,
            contentDescription = null,
            tint = if (copied) ClColors.Accent else ClColors.IconMuted,
            modifier = Modifier.size(12.dp),
        )
        Text(
            if (copied) "Copied" else label,
            style = CleaningLadyTheme.typography.pill.copy(fontWeight = FontWeight.Medium),
            color = if (copied) ClColors.AccentDark else ClColors.TextMuted,
        )
    }
}

internal fun noTextNote(method: ExtractionMethod?): String = when (method) {
    ExtractionMethod.GLM_OCR -> "Extracted, but GLM-OCR found no text in the image"
    ExtractionMethod.PDF_OCR -> "Extracted, but GLM-OCR found no text on the scanned pages"
    ExtractionMethod.PLAIN_TEXT -> "Extracted, but the file holds only blank lines"
    ExtractionMethod.OFFICE_DOCUMENT -> "Extracted, but the document holds no text"
    else -> "Extracted, but the pages are blank or hold only drawings"
}

/** "2 of 3 pages have", "The page has". */
internal fun pagesLabel(pages: Int, pageCount: Int?): String = when {
    pageCount == 1 -> "The page has"
    pageCount != null && pages == pageCount -> "All $pageCount pages have"
    pageCount != null -> "$pages of $pageCount pages have"
    pages == 1 -> "1 page has"
    else -> "$pages pages have"
}

/** The detail panel's note on a queued file: "#3 in the queue. …". */
internal fun queuedNote(position: Int): String =
    if (position == 1) "#1 in the queue. It’s read next." else "#$position in the queue. It’s read once the files ahead of it are done."
