package cleaninglady.feature.classification

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import cleaninglady.core.designsystem.CleaningLadyTheme
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The re-run question's keys are its own. Bug: the screen's key handler answered Enter with "Re-run all"
 * (dropping the user's corrections) and swallowed Tab, whatever the dialog said.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class RerunDialogKeysTest {
    private val actions = mutableListOf<ClassificationAction>()
    private val scene = ImageComposeScene(1280, 800, Density(1f)) {
        CleaningLadyTheme {
            ClassificationScreen(SampleClassificationData.classified.copy(rerunConfirmation = RerunConfirmation(corrected = 2, confirmed = 3)), onAction = { actions += it })
        }
    }

    @AfterTest
    fun tearDown() = scene.close()

    private fun press(key: Key) {
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        scene.render()
    }

    @Test
    fun enterDoesNotRerunEscCancels() {
        scene.render()
        press(Key.Enter)
        press(Key.DirectionDown)
        press(Key.Escape)
        assertEquals(listOf<ClassificationAction>(ClassificationAction.CancelRerun), actions)
    }

    @Test
    fun tabThenEnterPressesTheFocusedButton() {
        scene.render()
        // Cancel, then Re-run all.
        press(Key.Tab)
        press(Key.Tab)
        press(Key.Enter)
        assertEquals(listOf<ClassificationAction>(ClassificationAction.ConfirmRerun), actions)
    }
}
