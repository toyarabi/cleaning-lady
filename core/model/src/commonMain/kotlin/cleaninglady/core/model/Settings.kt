package cleaninglady.core.model

import kotlinx.coroutines.flow.StateFlow

/** Where the app finds Ollama and which models it uses there. */
data class OllamaSettings(
    /** "http://localhost:11434". */
    val url: String = DEFAULT_URL,
    /** Reads text from images and scanned pages. A name without tag uses any installed tag of it. */
    val ocrModel: String = DEFAULT_OCR_MODEL,
    /** Runs DocumentClassifier to sort documents by type. A name without tag uses any installed tag of it. */
    val classificationModel: String = DEFAULT_CLASSIFICATION_MODEL,
    /**
     * For a server that asks for one (e.g. Ollama behind an authenticating proxy); empty for a plain
     * Ollama. Belongs to [url]: kept with it in a [SecretStore], sent only there.
     */
    val apiKey: String = "",
) {
    /** Never prints the key: settings end up in logs. */
    override fun toString(): String =
        "OllamaSettings(url=$url, ocrModel=$ocrModel, classificationModel=$classificationModel, apiKey=${if (apiKey.isEmpty()) "none" else "set"})"

    companion object {
        const val DEFAULT_URL = "http://localhost:11434"
        const val DEFAULT_OCR_MODEL = "glm-ocr"
        const val DEFAULT_CLASSIFICATION_MODEL = "qwen3:4b-instruct-2507-q4_K_M"
    }
}

/**
 * Which extractors run and how much work OCR may do. Applies to files extracted from then on;
 * stored text stays.
 */
data class ExtractionSettings(
    val pdfTextLayer: Boolean = true,
    /** Runs only after the PDF text layer marked pages, so it is off while [pdfTextLayer] is. */
    val pdfOcr: Boolean = true,
    val officeDocuments: Boolean = true,
    val plainText: Boolean = true,
    val imageOcr: Boolean = true,
    val imageQuality: OcrImageQuality = OcrImageQuality.STANDARD,
) {
    /** Whether [method] runs. */
    fun isOn(method: ExtractionMethod): Boolean = when (method) {
        ExtractionMethod.PDF_TEXT_LAYER -> pdfTextLayer
        ExtractionMethod.PDF_OCR -> pdfTextLayer && pdfOcr
        ExtractionMethod.OFFICE_DOCUMENT -> officeDocuments
        ExtractionMethod.PLAIN_TEXT -> plainText
        ExtractionMethod.GLM_OCR -> imageOcr
    }

    /** Neither PDF pages nor images are read by OCR. */
    val ocrOff: Boolean get() = !isOn(ExtractionMethod.PDF_OCR) && !imageOcr
}

/**
 * How sharp the picture the OCR model reads is: PDF pages are rendered at up to [maxDpi], and
 * pages and images are sent at up to [maxSide] pixels on the longer side.
 */
enum class OcrImageQuality(val label: String, val maxDpi: Int, val maxSide: Int) {
    STANDARD("Standard", 200, 2048),
    /** Quicker, but can misread small print. */
    FAST("Fast", 150, 1536),
}

/**
 * Secrets kept outside the preference store, the database and the logs: on macOS the login
 * Keychain. [account] says what a secret is for, e.g. the Ollama URL an API key belongs to.
 */
interface SecretStore {
    /** Where the secrets are kept, for the log (never a secret itself): "keychain", "file", "memory". */
    val kind: String

    /** Null when none is stored for [account]. */
    fun read(account: String): String?

    /** Replaces what is stored for [account]. Throws when it can't be stored. */
    fun write(account: String, secret: String)

    /** Nothing to delete is fine. */
    fun delete(account: String)
}

/** The user's settings, kept between launches. App-scoped; readers see a saved change at once. */
interface SettingsStore {
    val ollama: StateFlow<OllamaSettings>
    val extraction: StateFlow<ExtractionSettings>
    val classification: StateFlow<ClassificationSettings>

    fun saveOllama(settings: OllamaSettings)

    fun saveExtraction(settings: ExtractionSettings)

    fun saveClassification(settings: ClassificationSettings)
}
