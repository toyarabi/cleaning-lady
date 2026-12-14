package cleaninglady

import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractionSettings
import cleaninglady.core.model.OcrImageQuality
import cleaninglady.core.model.OllamaSettings
import cleaninglady.core.model.SecretStore
import cleaninglady.core.model.SettingsStore
import cleaninglady.core.model.SortMode
import cleaninglady.core.model.TypeRule
import cleaninglady.core.model.defaultDescription
import cleaninglady.core.model.defaultRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import io.github.oshai.kotlinlogging.KotlinLogging
import java.util.prefs.Preferences

private val log = KotlinLogging.logger {}

/**
 * [SettingsStore] in the platform's preference store, next to [LastFolder] (macOS
 * `~/Library/Preferences`, Windows registry). Not in the database, so no schema change.
 *
 * API key storage (in order of priority):
 * 1. Dev mode: file in app data directory (`.pi-app/api-key`), no Keychain calls
 * 2. Prod mode: macOS Keychain (Security framework)
 *
 * In dev mode (.pi-app/data), Keychain is not accessible (sandboxed), so file storage is used.
 * In prod mode, Keychain is used for security (never stored as plain text in Preferences).
 * The API key is NEVER logged (only the source: file|keychain|none).
 */
class PreferencesSettings(
    private val secrets: SecretStore,
    private val prefs: Preferences = AppDirs.prefs,
) : SettingsStore {

    /** Where the API key is kept, for the log (never the key itself): file, keychain or memory. */
    val keySource: String get() = secrets.kind

    private val _ollama = MutableStateFlow(
        prefs.get(OLLAMA_URL, OllamaSettings.DEFAULT_URL).let { url ->
            // Read API key from secrets (Keychain or file)
            val apiKey = readKey(url)
            OllamaSettings(
                url = url,
                ocrModel = prefs.get(OCR_MODEL, OllamaSettings.DEFAULT_OCR_MODEL),
                classificationModel = prefs.get(CLASSIFICATION_MODEL, OllamaSettings.DEFAULT_CLASSIFICATION_MODEL),
                apiKey = apiKey,
            )
        },
    )
    override val ollama: StateFlow<OllamaSettings> = _ollama.asStateFlow()

    private val _extraction = MutableStateFlow(
        ExtractionSettings().let { d ->
            ExtractionSettings(
                pdfTextLayer = prefs.getBoolean(PDF_TEXT_LAYER, d.pdfTextLayer),
                pdfOcr = prefs.getBoolean(PDF_OCR, d.pdfOcr),
                officeDocuments = prefs.getBoolean(OFFICE_DOCUMENTS, d.officeDocuments),
                plainText = prefs.getBoolean(PLAIN_TEXT, d.plainText),
                imageOcr = prefs.getBoolean(IMAGE_OCR, d.imageOcr),
                imageQuality = OcrImageQuality.entries.firstOrNull { it.name == prefs.get(IMAGE_QUALITY, null) } ?: d.imageQuality,
            )
        },
    )
    override val extraction: StateFlow<ExtractionSettings> = _extraction.asStateFlow()

    private val _classification = MutableStateFlow(
        ClassificationSettings().let { d ->
            ClassificationSettings(
                destination = prefs.get(SORT_DESTINATION, d.destination),
                mode = SortMode.entries.firstOrNull { it.name == prefs.get(SORT_MODE, null) } ?: d.mode,
                rules = DocumentType.entries.associateWith { type ->
                    val default = type.defaultRule
                    TypeRule(
                        sort = prefs.getBoolean(SORT_TYPE + type.name, default.sort),
                        description = prefs.get(DESCRIPTION + type.name, default.description),
                        folder = prefs.get(FOLDER + type.name, default.folder),
                    )
                },
            )
        },
    )
    override val classification: StateFlow<ClassificationSettings> = _classification.asStateFlow()

    override fun saveOllama(settings: OllamaSettings) {
        val before = _ollama.value
        val account = keyAccount(settings.url)
        // Save API key using secrets (Keychain in prod, file in dev)
        when {
            settings.apiKey.isEmpty() -> {
                if (before.apiKey.isNotEmpty() || keyAccount(before.url) != account) secrets.delete(account)
            }
            settings.apiKey != before.apiKey || keyAccount(before.url) != account -> {
                secrets.write(account, settings.apiKey)
            }
        }
        // One key at a time: the old URL's goes when the URL changes.
        if (keyAccount(before.url) != account && before.apiKey.isNotEmpty()) secrets.delete(keyAccount(before.url))
        prefs.put(OLLAMA_URL, settings.url)
        prefs.put(OCR_MODEL, settings.ocrModel)
        prefs.put(CLASSIFICATION_MODEL, settings.classificationModel)
        prefs.flush()
        _ollama.value = settings
    }

    override fun saveExtraction(settings: ExtractionSettings) {
        prefs.putBoolean(PDF_TEXT_LAYER, settings.pdfTextLayer)
        prefs.putBoolean(PDF_OCR, settings.pdfOcr)
        prefs.putBoolean(OFFICE_DOCUMENTS, settings.officeDocuments)
        prefs.putBoolean(PLAIN_TEXT, settings.plainText)
        prefs.putBoolean(IMAGE_OCR, settings.imageOcr)
        // The page limit is fixed now (first 5 and last 2 pages): the old setting is dropped.
        prefs.remove(MAX_OCR_PAGES)
        prefs.put(IMAGE_QUALITY, settings.imageQuality.name)
        prefs.flush()
        _extraction.value = settings
    }

    override fun saveClassification(settings: ClassificationSettings) {
        prefs.put(SORT_DESTINATION, settings.destination)
        prefs.put(SORT_MODE, settings.mode.name)
        for (type in DocumentType.entries) {
            val rule = settings.rule(type)
            prefs.putBoolean(SORT_TYPE + type.name, rule.sort)
            prefs.put(FOLDER + type.name, rule.folder)
            // Only an edited description is kept, so a better default in a later version reaches the rest.
            if (rule.description == type.defaultDescription) prefs.remove(DESCRIPTION + type.name) else prefs.put(DESCRIPTION + type.name, rule.description)
        }
        prefs.flush()
        _classification.value = settings
    }

    private fun readKey(url: String): String = try {
        secrets.read(keyAccount(url)).orEmpty()
    } catch (e: Exception) {
        log.warn { "Settings: couldn't read the API key: ${e.message}" }
        ""
    }

    private companion object {
        /** The Keychain account an API key is stored under: its URL without a trailing slash. */
        fun keyAccount(url: String) = url.trim().trimEnd('/')

        const val OLLAMA_URL = "ollamaUrl"
        const val OCR_MODEL = "ollamaOcrModel"
        const val CLASSIFICATION_MODEL = "ollamaClassificationModel"
        const val PDF_TEXT_LAYER = "extractPdfTextLayer"
        const val PDF_OCR = "extractPdfOcr"
        const val OFFICE_DOCUMENTS = "extractOfficeDocuments"
        const val PLAIN_TEXT = "extractPlainText"
        const val IMAGE_OCR = "extractImageOcr"
        /** No longer used; removed when the extraction settings are saved. */
        const val MAX_OCR_PAGES = "ocrMaxPagesPerPdf"
        const val IMAGE_QUALITY = "ocrImageQuality"
        const val SORT_DESTINATION = "sortDestination"
        const val SORT_MODE = "sortMode"

        /** Followed by the [DocumentType] name, e.g. "sortType.MEDICAL". */
        const val SORT_TYPE = "sortType."
        const val DESCRIPTION = "classifyDescription."
        const val FOLDER = "sortFolder."
    }
}
