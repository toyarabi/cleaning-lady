package cleaninglady.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The platform seam (see Scrollbar.kt): ClipEntry has no common plain-text constructor.
/** A clipboard entry with plain [text]: the platform's own kind of entry. */
expect fun plainTextClipEntry(text: String): ClipEntry

/**
 * Outline button that copies [text]; for a moment it turns accent ([content] gets `copied = true`, e.g. to show a
 * check or "Copied" in the same width).
 */
@Composable
fun CopyButton(
    text: String,
    tooltip: String,
    modifier: Modifier = Modifier,
    height: Dp = 24.dp,
    content: @Composable RowScope.(copied: Boolean) -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = ClShapes.Chip
    ClTooltip(tooltip, modifier) {
        Row(
            Modifier
                .height(height)
                .clClickable(interaction, cornerRadius = 6.dp) {
                    scope.launch { clipboard.setClipEntry(plainTextClipEntry(text)) }
                    copied = true
                }
                .clip(shape)
                .background(if (copied) ClColors.AccentTint else ClColors.Surface)
                .border(1.dp, if (copied) ClColors.Accent else if (hovered) ClColors.BorderStrong else ClColors.Border, shape)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content(copied)
        }
    }
}
