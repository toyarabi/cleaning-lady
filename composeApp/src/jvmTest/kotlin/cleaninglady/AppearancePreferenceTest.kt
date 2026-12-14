package cleaninglady

import cleaninglady.core.designsystem.ClAppearance
import kotlin.test.Test
import kotlin.test.assertEquals

class AppearancePreferenceTest {
    private val prefs = MemoryPreferences()

    @Test
    fun terminalUntilSomethingIsSaved() {
        assertEquals(ClAppearance.TERMINAL, AppearancePreference(prefs, switchable = true).load())
    }

    @Test
    fun eachLookIsThereAfterARestart() {
        for (look in ClAppearance.entries) {
            AppearancePreference(prefs, switchable = true).save(look)
            assertEquals(look, AppearancePreference(prefs, switchable = true).load())
        }
    }

    @Test
    fun aValueFromAnotherVersionReadsAsTerminal() {
        prefs.put("appearance", "sepia")
        assertEquals(ClAppearance.TERMINAL, AppearancePreference(prefs, switchable = true).load())
    }

    @Test
    fun whileTheLooksCantBeSwitchedItIsAlwaysTerminal() {
        AppearancePreference(prefs, switchable = true).save(ClAppearance.LIGHT)
        assertEquals(ClAppearance.TERMINAL, AppearancePreference(prefs, switchable = false).load())
    }

    @Test
    fun theButtonGoesLightDarkTerminalAndRoundAgain() {
        assertEquals(ClAppearance.DARK, ClAppearance.LIGHT.next())
        assertEquals(ClAppearance.TERMINAL, ClAppearance.DARK.next())
        assertEquals(ClAppearance.LIGHT, ClAppearance.TERMINAL.next())
    }
}
