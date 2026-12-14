package cleaninglady.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import cleaninglady.core.testing.renderInAllThemes
import kotlin.test.Test

/** Renders the screen headless in both themes to build/settings-*.png, to compare with the design by eye. */
class ThemeRenderTest {
    private fun render(name: String, content: @Composable () -> Unit) = renderInAllThemes("settings", name, content = content)

    @Test
    fun screens() {
        render("ollama") { SettingsScreen(SettingsState(), onAction = {}) }
        render("extraction") { SettingsScreen(SettingsState(tab = SettingsTab.EXTRACTION), onAction = {}) }
        render("classification") { SettingsScreen(SettingsState(tab = SettingsTab.CLASSIFICATION), onAction = {}) }
        render("unsaved") {
            Box {
                SettingsScreen(SettingsState(), onAction = {})
                UnsavedChangesDialog(canSave = true, onSave = {}, onDiscard = {}, onStay = {})
            }
        }
    }
}
