package cleaninglady

import cleaninglady.core.designsystem.component.AppTab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The app's screens, one per top bar tab plus Settings behind the gear. */
enum class Screen { DASHBOARD, SCANNER, EXTRACTION, CLASSIFICATION, CLEANING, SETTINGS }

/** This screen's tab in the top bar; Settings has none. */
val Screen.tab: AppTab?
    get() = if (this == Screen.SETTINGS) null else AppTab.valueOf(name)

val AppTab.screen: Screen get() = Screen.valueOf(name)

/**
 * Which screen is shown, and leaving Settings with changes not saved: the user is asked
 * ([confirmLeaveTo]) and goes on only after Save (once it worked) or Discard.
 *
 * Two things are kept apart that one variable once held, so the question popped up the moment
 * Settings opened: where Settings returns to when closed with the gear ([returnTo]), and the
 * screen the user is leaving Settings for while being asked ([confirmLeaveTo]).
 */
class AppNavigation(start: Screen = Screen.DASHBOARD) {
    /** The screen chosen last; [shown] may differ while no folder is selected. */
    var screen by mutableStateOf(start)
        private set

    /** Asking "Save your settings?" before going here; null while not asking. */
    var confirmLeaveTo by mutableStateOf<Screen?>(null)
        private set

    /** Where the gear goes back to from Settings. */
    private var returnTo = Screen.DASHBOARD

    /** Where Save goes once the save has finished. */
    private var afterSave: Screen? = null

    /** Without a folder there is nothing to scan: only the dashboard and Settings are shown. */
    fun shown(folderSelected: Boolean): Screen = if (!folderSelected && screen != Screen.SETTINGS) Screen.DASHBOARD else screen

    /** Goes to [to] from [from], asking first when that leaves Settings with changes not saved ([settingsDirty]). */
    fun go(from: Screen, to: Screen, settingsDirty: Boolean) {
        if (from == Screen.SETTINGS && to != Screen.SETTINGS && settingsDirty) confirmLeaveTo = to else screen = to
    }

    /** Opens Settings from [from]; closing it with the gear comes back there. */
    fun openSettings(from: Screen) {
        if (from != Screen.SETTINGS) returnTo = from
        screen = Screen.SETTINGS
    }

    /** The gear: opens Settings, or leaves it for where it was opened from. */
    fun gear(from: Screen, settingsDirty: Boolean) {
        if (from == Screen.SETTINGS) go(from, returnTo, settingsDirty) else openSettings(from)
    }

    /** "Save": the save runs off the UI thread; [saveFinished] goes on when it worked. */
    fun saveAndLeave() {
        afterSave = confirmLeaveTo
        confirmLeaveTo = null
    }

    /** A save finished; after "Save" in the question it goes where the user was going, unless it failed. */
    fun saveFinished(ok: Boolean) {
        val to = afterSave ?: return
        afterSave = null
        if (ok) screen = to
    }

    /** "Discard": the changes are dropped by the caller, and the user goes on. */
    fun discardAndLeave() {
        confirmLeaveTo?.let { screen = it }
        confirmLeaveTo = null
    }

    /** "Stay", Esc or a click outside the question. */
    fun stay() {
        confirmLeaveTo = null
    }
}
