package cleaninglady.feature.classification

import cleaninglady.core.testing.renderInAllThemes
import cleaninglady.core.designsystem.component.AppTab
import cleaninglady.core.testing.readmeScreenshot
import kotlin.test.Test

/**
 * Renders the screen headless with the sample data the previews use, in both themes, to
 * build/classification-*.png. Bug: the sample rows' hashes were file names, so building the data threw
 * and every preview was broken without a test noticing.
 */
class ClassificationRenderTest {
    @Test
    fun theSampleStatesRender() {
        val states = mapOf(
            "not-run" to SampleClassificationData.notRun,
            "classified" to SampleClassificationData.classified,
            "running" to SampleClassificationData.running,
            "ollama-down" to SampleClassificationData.ollamaDown,
            "quick-look" to SampleClassificationData.quickLook,
            "rerun-confirm" to SampleClassificationData.classified.copy(rerunConfirmation = RerunConfirmation(corrected = 2, confirmed = 3)),
        )
        for ((name, state) in states) {
            renderInAllThemes("classification", name) { ClassificationScreen(state, onAction = {}) }
            if (name == "classified") readmeScreenshot("classification", AppTab.CLASSIFICATION) { ClassificationScreen(state, onAction = {}) }
        }
    }
}
