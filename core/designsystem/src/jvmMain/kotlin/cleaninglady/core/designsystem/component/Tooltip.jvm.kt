package cleaninglady.core.designsystem.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

@Composable
actual fun ClTooltip(text: String, modifier: Modifier, content: @Composable () -> Unit) {
    ClTooltip(tooltip = { ClTooltipText(text) }, modifier = modifier, content = content)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
actual fun ClTooltip(tooltip: @Composable () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    TooltipArea(
        tooltip = tooltip,
        modifier = modifier,
        delayMillis = 500,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 16.dp)),
        content = content,
    )
}
