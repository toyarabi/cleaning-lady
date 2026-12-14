package cleaninglady.feature.extraction

import androidx.compose.runtime.Composable
import cleaninglady.core.testing.renderInAllThemes
import kotlin.test.Test

/** Renders the screen headless in both themes to build/extraction-*.png, to compare with the design by eye. */
class ThemeRenderTest {
    private fun render(name: String, content: @Composable () -> Unit) = renderInAllThemes("extraction", name, content = content)

    @Test
    fun screens() {
        render("idle") { ExtractionScreen(SampleExtractionData.idle, onAction = {}) }
        render("checked") { ExtractionScreen(SampleExtractionData.checked, onAction = {}) }
        render("running") { ExtractionScreen(SampleExtractionData.running, onAction = {}) }
    }
}
