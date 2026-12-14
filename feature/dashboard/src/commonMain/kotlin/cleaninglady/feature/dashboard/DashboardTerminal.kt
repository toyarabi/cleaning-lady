package cleaninglady.feature.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClGlow
import cleaninglady.core.designsystem.component.ClTerminalBackdrop
import cleaninglady.core.designsystem.component.ClTerminalBar
import cleaninglady.core.designsystem.component.ClTerminalBarLabel
import cleaninglady.core.designsystem.component.ClVerticalScrollbar
import cleaninglady.core.designsystem.component.Spinner
import cleaninglady.core.designsystem.component.clClickable
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

// The terminal Dashboard ("Dashboard — terminal", screen 1b): a glass panel over the cleaning lady photo.
// Its colours are the page's own, a brighter cyan than the rest of the terminal look.

private val Bright = Color(0xFFD6F3FA)
private val Mid = Color(0xFF8FD3E0)
private val Dim = Color(0xFF6FA3AE)
private val Cyan = Color(0xFF96DCEB)
private val PanelFill = Color(0xFF080D0F).copy(alpha = 0.88f)

/**
 * The panel's share of the width, at most its width in the design's 1280 × 800 page (a wider window
 * shows more of the photo, not a wider panel), and how far right of centre it sits (clear of the
 * figure in the photo).
 */
private const val PanelWidthFraction = 0.8064f
private val PanelMaxWidth = 994.dp
private val PanelShift = 135.dp

@Composable
internal fun TerminalDashboard(folder: SelectedFolder, onAction: (DashboardAction) -> Unit, modifier: Modifier = Modifier) {
    val scrollState = rememberScrollState()
    BoxWithConstraints(modifier.fillMaxSize()) {
        val available = maxWidth - 48.dp
        val panelWidth = min(available * PanelWidthFraction, PanelMaxWidth)
        // Shifted right, but never past the edge on a narrow window.
        val shift = min(PanelShift, (available - panelWidth) / 2)
        ClTerminalBackdrop()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .heightIn(min = maxHeight)
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Panel(folder, onAction, Modifier.width(panelWidth).offset(x = shift))
        }
        ClVerticalScrollbar(scrollState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/** The glass panel: near-black at 88% with a faint cyan edge, so text reads over the photo. */
private fun Modifier.terminalPanel(): Modifier = background(PanelFill).border(1.dp, Cyan.copy(alpha = 0.3f))

@Composable
private fun Panel(folder: SelectedFolder, onAction: (DashboardAction) -> Unit, modifier: Modifier) {
    val mono = CleaningLadyTheme.typography.mono
    val label = mono.copy(fontSize = 11.sp, letterSpacing = 0.18.em, color = Dim)
    Column(
        modifier
            .terminalPanel()
            .padding(start = 30.dp, end = 30.dp, top = 24.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("LOCAL ONLY", style = label)
            Spacer(Modifier.weight(1f))
            Text("— · — ${today()}", style = label)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("[ FOLDER ]", style = label, modifier = Modifier.alignByBaseline())
            Text(
                folder.path,
                style = mono.copy(fontSize = 20.sp, letterSpacing = 0.01.em, color = Bright, shadow = ClGlow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
            )
            BracketButton("Change", onClick = { onAction(DashboardAction.ChangeFolder) }, Modifier.alignByBaseline())
        }

        FadeLine()

        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            Column(Modifier.width(184.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                StatBox("Files", fileCount(folder.scan).toString(), "Indexed")
                if (folder.attention.isNotEmpty()) {
                    StatBox("Flagged", folder.attention.size.toString(), "Needs review")
                } else {
                    Box(
                        Modifier.fillMaxWidth().dashedFrame(Cyan.copy(alpha = 0.5f)).padding(horizontal = 16.dp, vertical = 22.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("no data", style = mono.copy(fontSize = 13.sp, color = Mid)) }
                }
            }
            FadeLine(vertical = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                StatusLines(folder.scan)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("NEEDS ATTENTION,", style = label)
                    folder.attention.forEach { item ->
                        AttentionLine(item, onClick = { onAction(DashboardAction.ReviewAttention(item)) })
                    }
                    if (folder.attention.isEmpty() && folder.scan is ScanInfo.Finished) {
                        Text(".. nothing flagged — every file unique and readable", style = mono.copy(fontSize = 13.sp, color = Dim))
                    }
                }
            }
        }

        FadeLine()

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    "${fileCount(folder.scan)} FILES",
                    style = mono.copy(fontSize = 26.sp, letterSpacing = 0.3.em, color = Bright, shadow = ClGlow),
                    modifier = Modifier.alignByBaseline(),
                )
                Text(
                    "· ${folder.attention.size} FLAGGED · ${if (folder.scan is ScanInfo.Running) "SCANNING" else "READY"}",
                    style = mono.copy(fontSize = 12.sp, letterSpacing = 0.2.em, color = Dim),
                    modifier = Modifier.alignByBaseline(),
                )
            }
            ScanBar(running = folder.scan is ScanInfo.Running, onClick = { onAction(DashboardAction.ScanNow) })
        }
    }
}

@Composable
private fun StatBox(title: String, value: String, caption: String) {
    val mono = CleaningLadyTheme.typography.mono
    val label = mono.copy(fontSize = 11.sp, letterSpacing = 0.18.em, color = Dim)
    Column(
        Modifier.fillMaxWidth().border(1.dp, Cyan.copy(alpha = 0.5f)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title.uppercase(), style = label)
        Text(value, style = mono.copy(fontSize = 42.sp, lineHeight = 44.sp, color = Bright, shadow = ClGlow))
        Text(caption.uppercase(), style = label)
    }
}

/** "Status," then what the folder's last scan did, as log lines. */
@Composable
private fun StatusLines(scan: ScanInfo) {
    val style = CleaningLadyTheme.typography.mono.copy(fontSize = 13.sp, lineHeight = 20.sp, color = Mid)
    val (state, result) = when (scan) {
        ScanInfo.Never -> "folder not indexed" to "—"
        is ScanInfo.Running -> "folder indexing" to "busy"
        is ScanInfo.Finished -> when (scan.outcome) {
            ScanOutcome.COMPLETED -> "folder indexed" to "ok"
            ScanOutcome.STOPPED -> "folder indexed" to "partial"
            ScanOutcome.FAILED -> "folder indexed" to "failed"
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Status,", style = style.copy(color = Dim))
        Text(".. $state ____ $result", style = style)
        Text(".. ${scanText(scan)}", style = style)
    }
}

@Composable
private fun AttentionLine(item: AttentionItem, onClick: () -> Unit) {
    val (title, detail, action) = attentionText(item)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val style = CleaningLadyTheme.typography.mono.copy(fontSize = 13.sp, color = Bright)
    Row(
        Modifier
            .fillMaxWidth()
            .clClickable(interaction, onClick = onClick)
            .background(Cyan.copy(alpha = if (hovered) 0.11f else 0.04f))
            .border(1.dp, Cyan.copy(alpha = if (hovered) 0.5f else 0.22f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("[!]", style = style.copy(color = Mid))
        Text(title, style = style)
        Text(detail, style = style.copy(color = Dim), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text("[ ${action.uppercase()} ]", style = style.copy(fontSize = 12.sp, letterSpacing = 0.14.em, color = Mid))
    }
}

/** "[ CHANGE ]": a text button, brighter on hover. */
@Composable
private fun BracketButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Text(
        "[ ${text.uppercase()} ]",
        style = CleaningLadyTheme.typography.mono.copy(fontSize = 12.sp, letterSpacing = 0.16.em, color = if (hovered) Bright else Mid),
        modifier = modifier.clClickable(interaction, cornerRadius = 2.dp, onClick = onClick),
    )
}

/** The full-width "INITIATE SCAN" bar; while a scan runs it opens the scanner. */
@Composable
private fun ScanBar(running: Boolean, onClick: () -> Unit) {
    ClTerminalBar(onClick = onClick) {
        ClTerminalBarLabel(if (running) "Scanning" else "Initiate scan")
        if (running) Spinner()
    }
}

/** A 1dp line that fades out at both ends (5% in from each, 8% when [vertical]). */
@Composable
private fun FadeLine(vertical: Boolean = false) {
    val line = Cyan.copy(alpha = if (vertical) 0.3f else 0.32f)
    val edge = if (vertical) 0.08f else 0.05f
    val stops = arrayOf(0f to Color.Transparent, edge to line, 1 - edge to line, 1f to Color.Transparent)
    if (vertical) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(Brush.verticalGradient(*stops)))
    } else {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(*stops)))
    }
}

private fun Modifier.dashedFrame(color: Color) = drawBehind {
    val stroke = 1.dp.toPx()
    drawRect(
        color = color,
        topLeft = Offset(stroke / 2, stroke / 2),
        size = Size(size.width - stroke, size.height - stroke),
        style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * stroke, 3 * stroke))),
    )
}

private fun fileCount(scan: ScanInfo): Long = when (scan) {
    ScanInfo.Never -> 0
    is ScanInfo.Running -> scan.filesFound.toLong()
    is ScanInfo.Finished -> scan.fileCount
}

/** The design's date stamp, "12./12": day, then month. */
private fun today(): String {
    val date = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    return "${date.day}./${date.month.ordinal + 1}"
}
