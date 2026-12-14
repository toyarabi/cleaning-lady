package cleaninglady

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppNavigationTest {
    private val nav = AppNavigation()

    /** Bug: opening Settings set the variable that shows the question, so it popped up at once. */
    @Test
    fun openingSettingsDoesNotAsk() {
        nav.gear(Screen.CLEANING, settingsDirty = false)
        assertEquals(Screen.SETTINGS, nav.screen)
        assertNull(nav.confirmLeaveTo)
        nav.openSettings(Screen.EXTRACTION)
        assertNull(nav.confirmLeaveTo)
    }

    @Test
    fun theGearGoesBackWhereSettingsWasOpenedFrom() {
        nav.gear(Screen.CLASSIFICATION, settingsDirty = false)
        nav.gear(Screen.SETTINGS, settingsDirty = false)
        assertEquals(Screen.CLASSIFICATION, nav.screen)
    }

    @Test
    fun leavingWithChangesAsksAndStayKeepsSettings() {
        nav.openSettings(Screen.DASHBOARD)
        nav.go(Screen.SETTINGS, Screen.CLEANING, settingsDirty = true)
        assertEquals(Screen.CLEANING, nav.confirmLeaveTo)
        assertEquals(Screen.SETTINGS, nav.screen)
        nav.stay()
        assertNull(nav.confirmLeaveTo)
        assertEquals(Screen.SETTINGS, nav.screen)
    }

    @Test
    fun saveGoesOnOnlyOnceTheSaveWorked() {
        nav.openSettings(Screen.DASHBOARD)
        nav.go(Screen.SETTINGS, Screen.SCANNER, settingsDirty = true)
        nav.saveAndLeave()
        assertNull(nav.confirmLeaveTo)
        assertEquals(Screen.SETTINGS, nav.screen)
        nav.saveFinished(ok = false)
        assertEquals(Screen.SETTINGS, nav.screen)

        nav.go(Screen.SETTINGS, Screen.SCANNER, settingsDirty = true)
        nav.saveAndLeave()
        nav.saveFinished(ok = true)
        assertEquals(Screen.SCANNER, nav.screen)
        // A later save (Save button on Settings) doesn't navigate.
        nav.openSettings(Screen.SCANNER)
        nav.saveFinished(ok = true)
        assertEquals(Screen.SETTINGS, nav.screen)
    }

    @Test
    fun discardGoesOn() {
        nav.openSettings(Screen.DASHBOARD)
        nav.go(Screen.SETTINGS, Screen.EXTRACTION, settingsDirty = true)
        nav.discardAndLeave()
        assertEquals(Screen.EXTRACTION, nav.screen)
    }

    @Test
    fun withoutAFolderOnlyTheDashboardAndSettingsAreShown() {
        nav.go(Screen.DASHBOARD, Screen.CLEANING, settingsDirty = false)
        assertEquals(Screen.DASHBOARD, nav.shown(folderSelected = false))
        assertEquals(Screen.CLEANING, nav.shown(folderSelected = true))
        nav.openSettings(Screen.CLEANING)
        assertEquals(Screen.SETTINGS, nav.shown(folderSelected = false))
    }
}
