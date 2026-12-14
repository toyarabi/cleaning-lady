package cleaninglady.feature.scanner

import cleaninglady.core.designsystem.component.KeyHint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClDialog
import cleaninglady.core.designsystem.component.ClIconButton
import cleaninglady.core.designsystem.component.ClVerticalScrollbar
import cleaninglady.core.designsystem.component.FileTypeIcon
import cleaninglady.core.designsystem.component.fileTypeBadge
import cleaninglady.core.designsystem.component.ScanSpinner
import cleaninglady.core.designsystem.format.formatSize
import cleaninglady.core.designsystem.icon.ClIcons
import kotlinx.coroutines.delay


/**
 * Quick look at the file selected in the list, over a dimmed screen. ↑ / ↓ show the file above /
 * below, ← / → the first / last one; Esc, the close button or a click outside closes it.
 * Extracted text is shown on the Content Extraction screen, not here.
 */
@Composable
internal fun FilePreviewDialog(preview: FilePreviewState, onAction: (ScannerAction) -> Unit) {
    ClDialog(
        onDismiss = { onAction(ScannerAction.ClosePreview) },
        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(0.8f).fillMaxHeight(0.82f),
        onKey = { key ->
            val action = when (key) {
                Key.DirectionUp -> ScannerAction.PreviewPrevious
                Key.DirectionDown -> ScannerAction.PreviewNext
                Key.DirectionLeft -> ScannerAction.PreviewFirst
                Key.DirectionRight -> ScannerAction.PreviewLast
                else -> null
            }
            action?.let(onAction) != null
        },
    ) {
        PreviewHeader(preview, onAction)
        Box(Modifier.weight(1f).fillMaxWidth().background(ClColors.Background)) {
            // A new file starts at the top of its text.
            key(preview.file.id) { PreviewBody(preview) }
        }
        PreviewFooter(preview)
    }
}

@Composable
private fun PreviewHeader(preview: FilePreviewState, onAction: (ScannerAction) -> Unit) {
    val typography = CleaningLadyTheme.typography
    val file = preview.file
    val badge = fileTypeBadge(file.type, file.extension, file.extensionMismatch)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileTypeIcon(badge.label, badge.color)
        Column(Modifier.weight(1f)) {
            Text(file.name, style = typography.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${preview.path} · ${formatSize(file.size)}",
                style = typography.monoCaption,
                color = ClColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text("${preview.position} of ${preview.total}", style = typography.caption, color = ClColors.TextSecondary)
        ClIconButton(ClIcons.Close, "Close preview", onClick = { onAction(ScannerAction.ClosePreview) }, size = 32.dp, iconSize = 16.dp, tint = ClColors.TextSecondary)
    }
}

@Composable
private fun PreviewBody(preview: FilePreviewState) = PreviewContentView(preview.content, preview.file.name)

/** A file's image, first page or text, filling its box; also the compare window's cards. */
@Composable
internal fun PreviewContentView(content: PreviewContent, name: String, unavailable: @Composable (String) -> Unit = { Message(it) }) {
    val typography = CleaningLadyTheme.typography
    when (content) {
        PreviewContent.Loading -> DelayedSpinner()
        is PreviewContent.Image -> Image(
            bitmap = content.bitmap,
            contentDescription = name,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.High,
            modifier = Modifier.fillMaxSize().padding(16.dp),
        )
        is PreviewContent.Page -> Image(
            bitmap = content.bitmap,
            contentDescription = "First page of $name",
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.High,
            modifier = Modifier.fillMaxSize().padding(16.dp),
        )
        is PreviewContent.Text -> if (content.text.isEmpty()) {
            Message("Empty file")
        } else {
            val scroll = rememberScrollState()
            Box(Modifier.fillMaxSize()) {
                SelectionContainer {
                    Text(
                        content.text,
                        style = typography.monoSmall,
                        modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
                    )
                }
                ClVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
        is PreviewContent.Unavailable -> unavailable(content.message)
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = CleaningLadyTheme.typography.bodySmall, color = ClColors.TextSecondary)
    }
}

/** Most files load at once; the spinner only shows for the slow ones, so moving through the list doesn't flicker. */
@Composable
private fun DelayedSpinner() {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(250)
        show = true
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { if (show) ScanSpinner() }
}

@Composable
private fun PreviewFooter(preview: FilePreviewState) {
    val typography = CleaningLadyTheme.typography
    val content = preview.content
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            when {
                content is PreviewContent.Page -> "Page 1 of ${content.pageCount}"
                content is PreviewContent.Text -> if (content.truncated) "Start of the file only" else ""
                else -> ""
            },
            style = typography.caption,
            color = ClColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        KeyHint(listOf("↑", "↓"), "previous / next")
        KeyHint(listOf("←", "→"), "first / last")
        KeyHint(listOf("Esc"), "close")
    }
}

@Preview
@Composable
private fun TextPreviewPreview() {
    CleaningLadyTheme {
        val file = SampleScannerData.files.first { it.name == "notes.txt" }
        ScannerScreen(
            SampleScannerData.complete.copy(
                preview = FilePreviewState(
                    file = file,
                    path = "Inbox/${file.relPath}",
                    position = SampleScannerData.files.indexOf(file) + 1,
                    total = SampleScannerData.files.size,
                    content = PreviewContent.Text("Call the landlord about the deposit.\nScan the March invoice.", truncated = false),
                ),
            ),
            onAction = {},
        )
    }
}
