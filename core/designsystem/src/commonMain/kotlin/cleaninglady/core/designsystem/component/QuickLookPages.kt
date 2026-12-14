package cleaninglady.core.designsystem.component

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * The rendered PDF pages of the file a [QuickLook] shows: each page rendered once, when the quick look asks
 * for it, and at most [maxPages] kept (one is about 11 MB at [WIDTH_PX] wide), the oldest dropped first.
 * One file at a time, by its [key][Rendered.key]: another file's pages are dropped. Call from the main thread.
 */
class QuickLookPages(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val maxPages: Int = MAX_PAGES,
) {
    /** The pages rendered for [key], by index. */
    class Rendered(val key: String?, val images: Map<Int, ImageBitmap>) {
        fun of(key: String): Map<Int, ImageBitmap> = if (key == this.key) images else emptyMap()
    }

    private val _pages = MutableStateFlow(Rendered(null, emptyMap()))
    val pages: StateFlow<Rendered> = _pages.asStateFlow()

    private val rendering = mutableSetOf<Pair<String, Int>>()

    /**
     * Renders page [index] of the file [key] with [render] (its PNG, [WIDTH_PX] wide, on the IO dispatcher), unless
     * it is rendered or being rendered; [then] gets the PNG once it is shown. A failure is passed to [onError].
     */
    fun render(
        key: String,
        index: Int,
        render: suspend () -> ByteArray,
        onError: (Exception) -> Unit = {},
        then: (ByteArray) -> Unit = {},
    ) {
        if (_pages.value.of(key)[index] != null || !rendering.add(key to index)) return
        scope.launch {
            try {
                val (png, bitmap) = withContext(ioDispatcher) { render().let { it to it.decodeToImageBitmap() } }
                _pages.update { r ->
                    val kept = (r.of(key) - index + (index to bitmap)).entries.toList().takeLast(maxPages)
                    Rendered(key, kept.associate { it.key to it.value })
                }
                then(png)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
            } finally {
                rendering.remove(key to index)
            }
        }
    }

    /** Drops every rendered page, when the quick look closes. */
    fun clear() {
        _pages.value = Rendered(null, emptyMap())
    }

    companion object {
        /** How wide pages are rendered: sharp on a large Retina window. */
        const val WIDTH_PX = 1400

        /** Rendered pages kept. */
        const val MAX_PAGES = 6
    }
}
