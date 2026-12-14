package cleaninglady.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme

/** A key in a small box: the key that does the same as a button ("R"), or one of a [KeyHint]. */
@Composable
fun KeyCap(key: String, modifier: Modifier = Modifier) {
    // Compact: it sits in 38dp buttons beside a label that must not be cut.
    val shape = ClShapes.Small
    Box(
        modifier.height(17.dp).widthIn(min = 17.dp).clip(shape).background(ClColors.SurfaceSubtle).border(1.dp, ClColors.Border, shape).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) { Text(key, fontSize = 11.sp, lineHeight = 14.sp, color = ClColors.TextMuted, maxLines = 1) }
}

/** What [keys] do, for a footer of shortcuts: "[↑] [↓] move". */
@Composable
fun KeyHint(keys: List<String>, label: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { keys.forEach { KeyCap(it) } }
        Text(label, style = CleaningLadyTheme.typography.captionSmall, color = ClColors.TextMuted)
    }
}
