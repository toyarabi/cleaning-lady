package cleaninglady.core.designsystem.component

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes

/** 8dp thumb, radius 4, no track: black 12% / 50% on hover (light), white 16% / 45% (dark). */
@Composable
private fun clScrollbarStyle() = ScrollbarStyle(
    minimalHeight = 16.dp,
    thickness = 8.dp,
    shape = ClShapes.Small,
    hoverDurationMillis = 300,
    unhoverColor = ClColors.Scrollbar,
    hoverColor = ClColors.ScrollbarHover,
)

@Composable
actual fun ClVerticalScrollbar(scrollState: ScrollState, modifier: Modifier) {
    VerticalScrollbar(rememberScrollbarAdapter(scrollState), modifier, style = clScrollbarStyle())
}

@Composable
actual fun ClVerticalScrollbar(lazyListState: LazyListState, modifier: Modifier) {
    VerticalScrollbar(rememberScrollbarAdapter(lazyListState), modifier, style = clScrollbarStyle())
}
