package cleaninglady.core.testing

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import cleaninglady.core.designsystem.ClAppearance
import cleaninglady.core.designsystem.CleaningLadyTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Renders [content] headless at 1280×800 in each look (light, dark, terminal) to
 * build/[prefix]-[name]-light.png, -dark.png and -terminal.png, to compare with the design by eye; fails
 * when a render is almost empty or, with [themesDiffer], when two looks render the same. Effects are
 * queued and never run: run inline (the default) they can scroll or remeasure during measure and fail
 * the render.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun renderInAllThemes(prefix: String, name: String, themesDiffer: Boolean = true, content: @Composable () -> Unit) {
    val pngs = ClAppearance.entries.map { appearance ->
        val scene = ImageComposeScene(1280, 800, Density(1f), coroutineContext = StandardTestDispatcher()) {
            CleaningLadyTheme(appearance) { content() }
        }
        val png = try {
            scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
        } finally {
            scene.close()
        }
        File("build/$prefix-$name-${appearance.name.lowercase()}.png").writeBytes(png)
        png
    }
    assertTrue(pngs.all { it.size > 10_000 }, "$name rendered almost nothing")
    if (themesDiffer) {
        for (i in pngs.indices) for (j in i + 1 until pngs.size) {
            assertFalse(pngs[i].contentEquals(pngs[j]), "$name looks the same in two looks")
        }
    }
}
