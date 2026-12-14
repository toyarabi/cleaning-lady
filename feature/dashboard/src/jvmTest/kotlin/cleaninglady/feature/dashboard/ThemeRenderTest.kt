package cleaninglady.feature.dashboard

import androidx.compose.runtime.Composable
import cleaninglady.core.testing.renderInAllThemes
import cleaninglady.core.designsystem.component.AppTab
import cleaninglady.core.testing.readmeScreenshot
import kotlin.test.Test

/** Renders the screen headless in both themes to build/dashboard-*.png, to compare with the design by eye. */
class ThemeRenderTest {
    private fun render(name: String, content: @Composable () -> Unit) = renderInAllThemes("dashboard", name, content = content)

    @Test
    fun screens() {
        render("choose") { DashboardScreen(DashboardState(recentFolders = SampleDashboardData.recentFolders), onAction = {}) }
        render("selected") { DashboardScreen(DashboardState(folder = SampleDashboardData.inbox, recentFolders = SampleDashboardData.recentFolders), onAction = {}) }
        readmeScreenshot("dashboard", AppTab.DASHBOARD) {
            DashboardScreen(DashboardState(folder = SampleDashboardData.inbox, recentFolders = SampleDashboardData.recentFolders), onAction = {})
        }
    }
}
