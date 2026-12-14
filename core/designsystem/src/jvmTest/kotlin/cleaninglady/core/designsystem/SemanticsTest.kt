package cleaninglady.core.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Density
import cleaninglady.core.designsystem.component.CheckState
import cleaninglady.core.designsystem.component.CheckboxRow
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.FilterDot
import cleaninglady.core.designsystem.component.RowCheckbox
import cleaninglady.core.designsystem.component.SidebarFilterRow
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What a screen reader is told: checkboxes are toggles with their state, a selected row says so, an off button is off. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class SemanticsTest {
    private var scene: ImageComposeScene? = null

    @AfterTest
    fun close() {
        scene?.close()
    }

    private fun nodes(): List<SemanticsNode> {
        val all = mutableListOf<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            all += n
            n.children.forEach(::walk)
        }
        scene!!.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        return all
    }

    private fun List<SemanticsNode>.withRole(role: Role) = filter { it.config.getOrNull(SemanticsProperties.Role) == role }

    @Test
    fun checkboxesAreTogglesWithTheirState() {
        scene = ImageComposeScene(400, 300, Density(1f)) {
            CleaningLadyTheme {
                Column {
                    RowCheckbox(CheckState.On, onClick = {})
                    RowCheckbox(CheckState.Mixed, onClick = {})
                    CheckboxRow("Hidden files", checked = false, onToggle = {})
                }
            }
        }
        scene!!.render()
        val states = nodes().withRole(Role.Checkbox).map { it.config.getOrNull(SemanticsProperties.ToggleableState) }
        assertEquals(listOf(ToggleableState.On, ToggleableState.Indeterminate, ToggleableState.Off), states)
    }

    @Test
    fun aSelectedFilterSaysSoAndTheOthersSayNot() {
        scene = ImageComposeScene(400, 300, Density(1f)) {
            CleaningLadyTheme {
                Column {
                    SidebarFilterRow("All", 3, selected = true, onClick = {}, leading = { FilterDot(Color.Red) })
                    SidebarFilterRow("Images", 1, selected = false, onClick = {}, leading = { FilterDot(Color.Red) })
                }
            }
        }
        scene!!.render()
        val selected = nodes().mapNotNull { it.config.getOrNull(SemanticsProperties.Selected) }
        assertEquals(listOf(true, false), selected)
    }

    @Test
    fun aDisabledButtonIsAnOffButtonNotAFocusableOne() {
        scene = ImageComposeScene(400, 300, Density(1f)) {
            CleaningLadyTheme { ClButton("Start", onClick = {}, enabled = false) }
        }
        scene!!.render()
        val button = assertNotNull(nodes().withRole(Role.Button).singleOrNull())
        assertTrue(SemanticsProperties.Disabled in button.config)
        assertTrue(button.config.getOrNull(SemanticsProperties.Focused) == null)
    }
}
