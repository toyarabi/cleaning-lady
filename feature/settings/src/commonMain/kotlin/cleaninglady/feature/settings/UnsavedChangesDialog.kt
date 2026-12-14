package cleaninglady.feature.settings

import androidx.compose.runtime.Composable
import cleaninglady.core.designsystem.component.ClAlertDialog
import cleaninglady.core.designsystem.component.PrimaryButton
import cleaninglady.core.designsystem.component.SecondaryButton

/**
 * Leaving Settings with changes not saved, so a change (e.g. Move → Copy) is never lost without a
 * word: Save / Discard / Stay. Enter saves (when it can), Esc or a click outside stays. Enter on a
 * button Tab moved to presses that button: the keys are handled after the focused button, not before.
 */
@Composable
fun UnsavedChangesDialog(canSave: Boolean, onSave: () -> Unit, onDiscard: () -> Unit, onStay: () -> Unit) {
    ClAlertDialog(
        title = "Save your settings?",
        message = if (canSave) "You changed settings but didn't save them. Unsaved changes don't apply anywhere in the app."
        else "You changed settings but didn't save them, and some fields need fixing before they can be saved.",
        onDismiss = onStay,
        onConfirm = onSave.takeIf { canSave },
    ) {
        SecondaryButton("Stay", onClick = onStay)
        SecondaryButton("Discard", onClick = onDiscard)
        PrimaryButton("Save", onClick = onSave, enabled = canSave)
    }
}
