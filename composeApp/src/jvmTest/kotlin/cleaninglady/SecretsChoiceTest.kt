package cleaninglady

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** `-Dcleaninglady.secrets` picks where the API key is kept; a Pi agent run (data under `.pi-app`) keeps it in a file. */
class SecretsChoiceTest {
    @Test
    fun theChoiceWins() {
        assertEquals("file", AppDirs.secretsFor("file", null).kind)
        assertNotEquals("file", AppDirs.secretsFor("keychain", "/repo/.pi-app/data").kind)
    }

    @Test
    fun withoutAChoiceOnlyAPiRunUsesTheFile() {
        assertEquals("file", AppDirs.secretsFor(null, "/repo/.pi-app/data").kind)
        assertNotEquals("file", AppDirs.secretsFor(null, "/repo/.dev-data").kind)
        assertNotEquals("file", AppDirs.secretsFor(null, null).kind)
    }
}
