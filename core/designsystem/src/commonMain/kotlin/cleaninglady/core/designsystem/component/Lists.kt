package cleaninglady.core.designsystem.component

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState

/**
 * Scrolls as little as needed to show item [index] whole, for a list moved through with the keys:
 * nothing when it is in view, one step past an edge shows it at that edge.
 */
suspend fun LazyListState.keepVisible(index: Int) {
    val info = layoutInfo
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return scrollToItem(index)
    val item = visible.find { it.index == index }
    val viewport = info.viewportEndOffset - info.viewportStartOffset
    when {
        item == null && index > visible.last().index -> {
            // Out of view below: put it at the bottom edge rather than the top.
            scrollToItem(index)
            scrollBy(-(viewport - visible.last().size).toFloat().coerceAtLeast(0f))
        }
        item == null -> scrollToItem(index)
        item.offset < info.viewportStartOffset -> scrollBy((item.offset - info.viewportStartOffset).toFloat())
        item.offset + item.size > info.viewportEndOffset -> scrollBy((item.offset + item.size - info.viewportEndOffset).toFloat())
    }
}

/** Scrolls item [index] to the middle of the list: smoothly when it is in view, at once from further away. */
suspend fun LazyListState.centre(index: Int) {
    val info = layoutInfo
    val viewport = info.viewportEndOffset - info.viewportStartOffset
    val item = info.visibleItemsInfo.find { it.index == index }
    if (item != null) {
        animateScrollBy((item.offset - info.viewportStartOffset - (viewport - item.size) / 2).toFloat())
    } else {
        scrollToItem(index)
        val size = layoutInfo.visibleItemsInfo.find { it.index == index }?.size ?: 0
        scrollBy(-((viewport - size) / 2).toFloat())
    }
}
