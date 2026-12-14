package cleaninglady.core.designsystem

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Density
import cleaninglady.core.designsystem.component.ClButton
import cleaninglady.core.designsystem.component.ClDialog
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The keys of every dialog: they stay in it, Esc dismisses, Enter confirms only when the dialog has a confirm. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class ClDialogTest {
    private val events = mutableListOf<String>()
    private var scene: ImageComposeScene? = null

    /** A screen with a focused button and key handler of its own, and the dialog over it. */
    private fun open(confirm: Boolean) {
        scene = ImageComposeScene(800, 600, Density(1f)) {
            CleaningLadyTheme {
                Box {
                    val screen = remember { FocusRequester() }
                    LaunchedEffect(Unit) { screen.requestFocus() }
                    Column(Modifier.focusRequester(screen).focusable().onKeyEvent { if (it.type == KeyEventType.KeyDown) events += "screen ${it.key}"; false }) {
                        ClButton("Behind", onClick = { events += "behind" })
                    }
                    ClDialog(
                        onDismiss = { events += "dismiss" },
                        onConfirm = if (confirm) ({ events += "confirm" }) else null,
                        onKey = { key -> (key == Key.DirectionDown).also { if (it) events += "down" } },
                    ) {
                        ClButton("One", onClick = { events += "one" })
                        ClButton("Two", onClick = { events += "two" })
                    }
                }
            }
        }.also { it.render() }
    }

    @AfterTest
    fun tearDown() {
        scene?.close()
    }

    private fun press(key: Key) {
        val s = scene!!
        s.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        s.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        s.render()
    }

    @Test
    fun enterConfirmsEscDismissesAndNothingReachesTheScreen() {
        open(confirm = true)
        press(Key.Enter)
        press(Key.DirectionDown)
        press(Key.Escape)
        assertEquals(listOf("confirm", "down", "dismiss"), events)
    }

    @Test
    fun withoutAConfirmEnterDoesNothingUntilAButtonHasFocus() {
        open(confirm = false)
        press(Key.Enter)
        press(Key.Tab)
        press(Key.Enter)
        assertEquals(listOf("one"), events)
    }

    @Test
    fun tabStaysInTheDialog() {
        open(confirm = false)
        repeat(5) { press(Key.Tab) }
        press(Key.Enter)
        assertEquals(listOf("two"), events)
    }
}
