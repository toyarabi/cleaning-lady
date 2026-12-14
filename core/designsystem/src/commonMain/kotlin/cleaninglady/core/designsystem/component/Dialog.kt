package cleaninglady.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme

/**
 * A modal dialog over the dimmed screen, the one keyboard contract of the app's dialogs:
 * - the keys are the dialog's from the moment it opens: nothing reaches the screen behind, and Tab
 *   stays among the dialog's buttons;
 * - Esc and a click outside call [onDismiss];
 * - Enter calls [onConfirm] unless a focused button takes it; no [onConfirm] (a step that can't be
 *   undone from the app): Enter only presses a focused button;
 * - [onKey] sees the other keys first (the arrows of a quick look) and returns true for those it used.
 *
 * Focus goes back where the screen puts it: a screen with keys of its own asks for it when the dialog
 * closes. [focusRequester] lets content take the keys back after a click (a button that disappears).
 * [modifier] sizes the panel; [alignment] and [outerPadding] place it on the screen.
 */
@Composable
fun ClDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onConfirm: (() -> Unit)? = null,
    onKey: ((Key) -> Boolean)? = null,
    focusRequester: FocusRequester = remember { FocusRequester() },
    shape: Shape = ClShapes.Card,
    background: Color = ClColors.Surface,
    alignment: Alignment = Alignment.Center,
    outerPadding: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ClColors.DialogScrim)
            .onPreviewKeyEvent { event -> event.type == KeyEventType.KeyDown && onKey?.invoke(event.key) == true }
            // Bubbling: a focused button gets Enter first (bug: Enter on "Discard" saved).
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.Escape -> onDismiss()
                    Key.Enter, Key.NumPadEnter -> onConfirm?.invoke() ?: return@onKeyEvent false
                    else -> return@onKeyEvent false
                }
                true
            }
            .focusRequester(focusRequester)
            // Tab past the last button stays in the dialog.
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusable()
            // Clicks don't reach the screen behind; not a second Tab stop.
            .focusProperties { canFocus = false }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .padding(outerPadding),
        contentAlignment = alignment,
    ) {
        Column(
            modifier = modifier
                .shadow(16.dp, shape)
                .clip(shape)
                .background(background)
                // Only keeps clicks from the scrim; not a Tab stop that would swallow Enter.
                .focusProperties { canFocus = false }
                .clickable(remember { MutableInteractionSource() }, indication = null) {},
            content = content,
        )
    }
}

/**
 * The app's question dialog, 440dp wide: [title], [message], then [buttons] at the end. Keys and
 * clicks as [ClDialog].
 */
@Composable
fun ClAlertDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: (() -> Unit)? = null,
    buttons: @Composable RowScope.() -> Unit,
) {
    val typography = CleaningLadyTheme.typography
    ClDialog(onDismiss, Modifier.width(440.dp), onConfirm = onConfirm) {
        Column(Modifier.padding(PaddingValues(24.dp)), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = typography.title)
            Text(message, style = typography.bodySmall, color = ClColors.TextSecondary)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End), content = buttons)
        }
    }
}
