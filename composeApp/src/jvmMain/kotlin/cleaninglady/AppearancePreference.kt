package cleaninglady

import cleaninglady.core.designsystem.ClAppearance
import java.util.prefs.Preferences
import javax.swing.JRootPane

/**
 * Light, dark or terminal look, kept between launches next to [LastFolder]. Terminal unless the user
 * picked another with the top bar's appearance button; a value it doesn't know reads as terminal.
 * While the looks aren't [switchable] (the button is hidden), always terminal, whatever was saved.
 */
class AppearancePreference(
    private val prefs: Preferences = AppDirs.prefs,
    val switchable: Boolean = SWITCHABLE,
) {

    fun load(): ClAppearance = when {
        !switchable -> ClAppearance.TERMINAL
        else -> when (prefs.get(KEY, TERMINAL)) {
            LIGHT -> ClAppearance.LIGHT
            DARK -> ClAppearance.DARK
            else -> ClAppearance.TERMINAL
        }
    }

    fun save(appearance: ClAppearance) {
        val value = when (appearance) {
            ClAppearance.LIGHT -> LIGHT
            ClAppearance.DARK -> DARK
            ClAppearance.TERMINAL -> TERMINAL
        }
        prefs.put(KEY, value)
        prefs.flush()
    }

    companion object {
        /**
         * Off for now: the app is terminal only and the top bar has no appearance button. The light and
         * dark looks stay in the code; true brings the button and the saved choice back.
         */
        const val SWITCHABLE = false

        private const val KEY = "appearance"
        private const val DARK = "dark"
        private const val LIGHT = "light"
        private const val TERMINAL = "terminal"

        /** macOS: the window title bar's appearance for the whole app. Call before the first window. */
        fun applyToApp(dark: Boolean) {
            System.setProperty("apple.awt.application.appearance", macAppearance(dark))
        }

        /** macOS: the title bar of an open window follows a switch (ignored where unsupported). */
        fun applyToWindow(rootPane: JRootPane, dark: Boolean) {
            rootPane.putClientProperty("apple.awt.windowAppearance", macAppearance(dark))
        }

        private fun macAppearance(dark: Boolean) = if (dark) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua"
    }
}
