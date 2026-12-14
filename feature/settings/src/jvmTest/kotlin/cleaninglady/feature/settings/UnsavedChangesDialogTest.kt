package cleaninglady.feature.settings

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

// KeyEvent(key, type): internal, but the test and the app use the same Compose version.
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class UnsavedChangesDialogTest {
    private val pressed = mutableListOf<String>()
    private val scene = ImageComposeScene(1280, 800, Density(1f)) {
        CleaningLadyTheme {
            UnsavedChangesDialog(canSave = true, onSave = { pressed += "save" }, onDiscard = { pressed += "discard" }, onStay = { pressed += "stay" })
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
    fun enterSavesWhenNoButtonIsFocused() {
        scene.render()

        press(Key.Enter)

        assertEquals(listOf("save"), pressed)
    }

    @Test
    fun enterOnTheFocusedDiscardButtonDiscards() {
        scene.render()

        // Stay, then Discard.
        press(Key.Tab)
        press(Key.Tab)
        press(Key.Enter)

        assertEquals(listOf("discard"), pressed)
    }

    @Test
    fun escapeStaysEvenFromAButton() {
        scene.render()

        press(Key.Tab)
        press(Key.Escape)

        assertEquals(listOf("stay"), pressed)
    }
}
