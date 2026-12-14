package cleaninglady.core.designsystem.component

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

// The platform seam, kept on purpose: the whole UI is common code, and only what Compose has no common
// API for is expect/actual here (the scrollbar, the tooltip, a plain-text clipboard entry). Another
// target adds actuals; nothing else moves. Desktop APIs (java.awt, files) stay in jvmMain modules.

/** Design scrollbar: 8dp thumb, radius 4, black 12% (50% on hover), no track or arrows. */
@Composable
expect fun ClVerticalScrollbar(scrollState: ScrollState, modifier: Modifier = Modifier)

/** [ClVerticalScrollbar] for a `LazyColumn`. */
@Composable
expect fun ClVerticalScrollbar(lazyListState: LazyListState, modifier: Modifier = Modifier)
