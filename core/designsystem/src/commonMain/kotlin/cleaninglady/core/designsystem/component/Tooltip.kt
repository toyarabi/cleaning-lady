package cleaninglady.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme

// The platform seam (see Scrollbar.kt): TooltipArea is desktop-only.
/** Small dark tooltip shown after hovering [content] for a moment. */
@Composable
expect fun ClTooltip(text: String, modifier: Modifier = Modifier, content: @Composable () -> Unit)

/** [tooltip], drawn by the caller, shown after hovering [content] for a moment. */
@Composable
expect fun ClTooltip(tooltip: @Composable () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit)

/** What [ClTooltip] with a text shows: [text] small and light on dark. */
@Composable
fun ClTooltipText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = CleaningLadyTheme.typography.caption,
        color = ClColors.Surface,
        modifier = modifier.clip(ClShapes.Chip).background(ClColors.Text).padding(horizontal = 8.dp, vertical = 5.dp),
    )
}
