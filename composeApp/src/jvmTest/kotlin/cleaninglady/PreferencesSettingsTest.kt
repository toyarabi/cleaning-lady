package cleaninglady

import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractionSettings
import cleaninglady.core.model.OcrImageQuality
import cleaninglady.core.model.OllamaSettings
import cleaninglady.core.model.SecretStore
import cleaninglady.core.model.SortMode
import java.nio.file.Files
import java.util.prefs.AbstractPreferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** On a preferences node in memory, so the user's own settings are never touched. */
class PreferencesSettingsTest {
    private val prefs = MemoryPreferences()
    private val dir = Files.createTempDirectory("settings")
    private val secrets: SecretStore = FileSecrets(dir.resolve("api-key").toFile())

    @AfterTest
    fun tearDown() {
        dir.toFile().deleteRecursively()
    }

    @Test
    fun withNothingStoredTheDefaultsApply() {
        val settings = PreferencesSettings(secrets, prefs)

        assertEquals(OllamaSettings(), settings.ollama.value)
        assertEquals(ExtractionSettings(), settings.extraction.value)
        assertEquals(ClassificationSettings(), settings.classification.value)
    }

    @Test
    fun savedSettingsAreThereAfterARestart() {
        val ollama = OllamaSettings(url = "http://nas:11434", ocrModel = "glm-ocr:bf16", classificationModel = "qwen3:14b", apiKey = "secret")
        val extraction = ExtractionSettings(pdfOcr = false, imageQuality = OcrImageQuality.FAST)
        val classification = ClassificationSettings(destination = "~/Archive", mode = SortMode.COPY).let { c ->
            c.copy(rules = c.rules + (DocumentType("MEDICAL") to c.rule(DocumentType("MEDICAL")).copy(sort = false, folder = "Zdrowie/{YYYY}", description = "Lekarz")))
        }
        PreferencesSettings(secrets, prefs).apply {
            saveOllama(ollama)
            saveExtraction(extraction)
            saveClassification(classification)
        }

        val again = PreferencesSettings(secrets, prefs)

        assertEquals(ollama, again.ollama.value)
        assertEquals(extraction, again.extraction.value)
        assertEquals(classification, again.classification.value)
        // The key is with the secrets, never in the preferences.
        assertNull(prefs.keys().firstOrNull { prefs.get(it, null) == "secret" })
    }

    @Test
    fun theKeyFollowsTheUrlAndAnEmptyKeyRemovesIt() {
        val settings = PreferencesSettings(secrets, prefs)
        settings.saveOllama(OllamaSettings(url = "http://old:11434", apiKey = "old-key"))

        // A new URL with a new key: the new one kept, the old URL's dropped (bug: the file store lost both).
        settings.saveOllama(OllamaSettings(url = "http://new:11434/", apiKey = "new-key"))
        assertEquals("new-key", secrets.read("http://new:11434"))
        assertNull(secrets.read("http://old:11434"))
        assertEquals("new-key", PreferencesSettings(secrets, prefs).ollama.value.apiKey)

        settings.saveOllama(OllamaSettings(url = "http://new:11434/", apiKey = ""))
        assertNull(secrets.read("http://new:11434"))
        assertEquals("", PreferencesSettings(secrets, prefs).ollama.value.apiKey)
    }
}

/** A [java.util.prefs.Preferences] node kept in memory. */
internal class MemoryPreferences(parent: MemoryPreferences? = null, name: String = "") : AbstractPreferences(parent, name) {
    private val values = mutableMapOf<String, String>()
    private val children = mutableMapOf<String, MemoryPreferences>()

    override fun putSpi(key: String, value: String) {
        values[key] = value
    }

    override fun getSpi(key: String): String? = values[key]

    override fun removeSpi(key: String) {
        values.remove(key)
    }

    override fun removeNodeSpi() = Unit

    override fun keysSpi(): Array<String> = values.keys.toTypedArray()

    override fun childrenNamesSpi(): Array<String> = children.keys.toTypedArray()

    override fun childSpi(name: String): AbstractPreferences = children.getOrPut(name) { MemoryPreferences(this, name) }

    override fun syncSpi() = Unit

    override fun flushSpi() = Unit
}
