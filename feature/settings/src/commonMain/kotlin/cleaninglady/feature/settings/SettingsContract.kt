package cleaninglady.feature.settings

import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.DocumentTypes
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionSettings
import cleaninglady.core.model.FolderTemplate
import cleaninglady.core.model.OcrImageQuality
import cleaninglady.core.model.OllamaSettings
import cleaninglady.core.model.SortMode
import cleaninglady.core.model.TypeRule
import cleaninglady.core.model.defaultDescription
import cleaninglady.core.model.value.FileHash
import kotlinx.datetime.LocalDate

/**
 * Settings screen (design screen 5), opened with the gear at the right of the top bar. One tab
 * per area: Ollama, Extraction and Classification. Edits on all tabs are one draft until Save.
 */
data class SettingsState(
    val tab: SettingsTab = SettingsTab.OLLAMA,
    /** What the app uses now. */
    val saved: OllamaSettings = OllamaSettings(),
    /** What the form shows. */
    val draft: OllamaSettings = saved,
    /** What extraction uses now. */
    val savedExtraction: ExtractionSettings = ExtractionSettings(),
    /** What the Extraction tab shows. */
    val extractionDraft: ExtractionSettings = savedExtraction,
    /** What classification and sorting use now. */
    val savedClassification: ClassificationSettings = ClassificationSettings(),
    /** What the Classification tab shows. */
    val classificationDraft: ClassificationSettings = savedClassification,
    /** The type cards that are open; the first one at the start, as in the design. */
    val expandedTypes: Set<DocumentType> = setOf(DocumentType.entries.first()),
    /** A document of each type in the selected folder, for the examples; the rest use [SAMPLE_DOCUMENTS]. */
    val exampleDocuments: Map<DocumentType, ExampleDocument> = emptyMap(),
    /** What "~" in the destination stands for, to measure the full path. */
    val homeDir: String = "",
    /** The models installed at the draft's URL, once known. */
    val installedModels: List<String> = emptyList(),
    val connection: ConnectionStatus = ConnectionStatus.NotTested,
    /** "Saved" shows for a moment after saving, until the next edit. */
    val justSaved: Boolean = false,
    /** Being saved: the Keychain and the preferences file can take seconds, so it's done off the UI thread. */
    val saving: Boolean = false,
    /** Saving failed: "Couldn't save the settings". Cleared by the next edit or save. */
    val saveError: String? = null,
) {
    val dirty: Boolean
        get() = draft != saved || extractionDraft != savedExtraction || classificationDraft != savedClassification

    /**
     * Choices for the OCR model: the installed GLM-OCR tags plus the draft's own, even when not
     * installed. Other models get GLM-OCR's prompt and image sizes, which don't suit them.
     */
    val ocrModels: List<String> get() = (installedModels.filter(::isGlmOcr) + draft.ocrModel).distinct().sorted()

    /** Choices for the classification model: the installed models except GLM-OCR tags. */
    val classificationModels: List<String> get() = (installedModels.filterNot(::isGlmOcr) + draft.classificationModel).distinct().sorted()

    /** Why the draft's URL can't be used, null when it can. */
    val urlError: String? get() = ollamaUrlError(draft.url)

    /** Why the draft's API key can't be used, null when it can (or there is none). */
    val apiKeyError: String? get() = apiKeyError(draft.apiKey)

    val canSave: Boolean
        get() = dirty && !saving && urlError == null && apiKeyError == null &&
            DocumentType.entries.none { folderError(it) != null || descriptionError(it) != null }

    fun rule(type: DocumentType): TypeRule = classificationDraft.rule(type)

    /** Why [type]'s folder can't be used, null when it can or the type isn't sorted. */
    fun folderError(type: DocumentType): String? = rule(type).takeIf { it.sort }?.let { FolderTemplate.error(it.folder) }

    /**
     * Why [type]'s description can't be used, null when it can. The model reads exactly what the box
     * shows, so an empty one isn't quietly replaced by the default: it can't be saved. Checked even
     * while the type isn't sorted, since classification still reads it.
     */
    fun descriptionError(type: DocumentType): String? =
        if (rule(type).description.isBlank()) "Describe this type for the model" else null

    /** Errors on [type]'s card, counted on it while it is closed. */
    fun errorCount(type: DocumentType): Int = listOfNotNull(folderError(type), descriptionError(type)).size

    fun descriptionEdited(type: DocumentType): Boolean = rule(type).description != type.defaultDescription

    /** The document [type]'s example is made from, and whether it's made up. */
    private fun exampleOf(type: DocumentType): Pair<ExampleDocument, Boolean> =
        exampleDocuments[type]?.let { it to false } ?: (sampleDocument(type) to true)

    fun exampleIsSample(type: DocumentType): Boolean = exampleOf(type).second

    /** Where [type]'s example document would go, inside the destination: "Medical/2026-03/wyniki__a1b2c3d4.pdf". */
    fun exampleTarget(type: DocumentType): String {
        val doc = exampleOf(type).first
        return FolderTemplate.render(rule(type).folder, doc.date) + "/" + FolderTemplate.fileName(doc.name, doc.fileHash)
    }

    /** "wyniki_krwi.pdf → Medical/2026-03/wyniki_krwi__a1b2c3d4.pdf". */
    fun example(type: DocumentType): String = "${exampleOf(type).first.name} → ${exampleTarget(type)}"

    /** The first type's example in the destination, under the destination field; null while there is none. */
    val destinationExample: String?
        get() = classificationDraft.destination.trim().trimEnd('/', '\\').takeIf { it.isNotEmpty() }
            ?.let { "$it/${exampleTarget(DocumentType.entries.first())}" }

    /** A warning when [type]'s example path gets close to Windows' 260-character limit. */
    fun longPathWarning(type: DocumentType): String? {
        if (!rule(type).sort || folderError(type) != null) return null
        val destination = classificationDraft.destination.trim().trimEnd('/', '\\').ifEmpty { DEFAULT_DESTINATION }
        val full = destination.replaceFirst(Regex("^~"), homeDir.trimEnd('/', '\\')) + "/" + exampleTarget(type)
        return if (full.length >= FolderTemplate.LONG_PATH) {
            "Full path is ${full.length} characters, close to Windows’ 260-character limit. Some programs can't open longer paths."
        } else {
            null
        }
    }

    /** PDF OCR can't be switched on while the PDF text layer is off. */
    fun isBlocked(method: ExtractionMethod): Boolean = method == ExtractionMethod.PDF_OCR && !extractionDraft.pdfTextLayer
}

private fun isGlmOcr(model: String) = model == "glm-ocr" || model.startsWith("glm-ocr:")

enum class SettingsTab(val label: String) { OLLAMA("Ollama"), EXTRACTION("Extraction"), CLASSIFICATION("Classification") }

/** A classified document shown in a type's example: its file name, date and content hash. */
data class ExampleDocument(val name: String, val date: LocalDate?, val fileHash: FileHash)

/**
 * A made-up document for a type the selected folder has none of: the document types file's example
 * name, dated [SAMPLE_DATE].
 */
fun sampleDocument(type: DocumentType): ExampleDocument =
    ExampleDocument(DocumentTypes.current.definition(type)?.example ?: "document.pdf", SAMPLE_DATE, FileHash(SAMPLE_HASH))

private val SAMPLE_DATE = LocalDate(2026, 3, 4)

private const val SAMPLE_HASH = "a1b2c3d4" + "e5f67890" + "abcdef01" + "23456789" + "abcdef01" + "23456789" + "abcdef01" + "23456789"

/** Measures the long-path warning while no destination is chosen. */
private const val DEFAULT_DESTINATION = "~/Documents/Sorted"

/** One-off requests the app handles. */
sealed interface SettingsEffect {
    /** Show the folder picker; answer with [SettingsAction.DestinationPicked]. */
    data object PickDestination : SettingsEffect

    /** A [SettingsAction.Save] finished: [ok] false when it failed (the reason is in [SettingsState.saveError]). */
    data class SaveFinished(val ok: Boolean) : SettingsEffect
}

/** Result of "Test connection" for the draft's URL. */
sealed interface ConnectionStatus {
    data object NotTested : ConnectionStatus
    data object Testing : ConnectionStatus
    data class Connected(val version: String) : ConnectionStatus

    /** "Can't reach server at this address". */
    data class Failed(val message: String) : ConnectionStatus
}

sealed interface SettingsAction {
    /** The screen was opened (on [tab], or the last one): the form starts from the saved settings. */
    data class Open(val tab: SettingsTab? = null) : SettingsAction
    data class SelectTab(val tab: SettingsTab) : SettingsAction
    data class UrlChanged(val url: String) : SettingsAction
    data class ApiKeyChanged(val key: String) : SettingsAction
    data object TestConnection : SettingsAction
    data class OcrModelChanged(val model: String) : SettingsAction
    data class ClassificationModelChanged(val model: String) : SettingsAction
    data class ExtractorToggled(val method: ExtractionMethod) : SettingsAction
    data class ImageQualityChanged(val quality: OcrImageQuality) : SettingsAction
    data class DestinationChanged(val path: String) : SettingsAction
    data object ChooseDestination : SettingsAction
    data class DestinationPicked(val path: String) : SettingsAction
    data class SortModeChanged(val mode: SortMode) : SettingsAction
    data class TypeExpandToggled(val type: DocumentType) : SettingsAction
    data class TypeSortToggled(val type: DocumentType) : SettingsAction
    data class DescriptionChanged(val type: DocumentType, val text: String) : SettingsAction
    data class DescriptionReset(val type: DocumentType) : SettingsAction
    data class FolderChanged(val type: DocumentType, val template: String) : SettingsAction
    data object Save : SettingsAction
    data object DiscardChanges : SettingsAction
}

/** "http://host:port": http or https with a host. Null when fine, else what to fix. */
internal fun ollamaUrlError(url: String): String? {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return "Enter the address Ollama listens on, like ${OllamaSettings.DEFAULT_URL}"
    val match = Regex("""^(https?)://(\[[0-9a-f:.]+]|[^\s/:?#\[\]]+)(:\d{1,5})?/?$""", RegexOption.IGNORE_CASE).matchEntire(trimmed)
        ?: return "Use an address like ${OllamaSettings.DEFAULT_URL}"
    val port = match.groupValues[3].drop(1).toIntOrNull()
    if (port != null && port !in 1..65535) return "The port must be between 1 and 65535"
    return null
}

/**
 * An API key as an `Authorization: Bearer` header can carry it (RFC 6750's token: letters, digits
 * and `-._~+/`, then `=` padding). Empty is fine: no key. Null when fine, else what to fix.
 */
internal fun apiKeyError(key: String): String? {
    val trimmed = key.trim()
    if (trimmed.isEmpty() || Regex("""^[A-Za-z0-9._~+/-]+=*$""").matches(trimmed)) return null
    return "An API key has only letters, digits and - . _ ~ + / ="
}

/** Two Ollama URLs name the same server: spaces and a trailing slash don't count. */
internal fun sameUrl(a: String, b: String): Boolean = a.trim().trimEnd('/') == b.trim().trimEnd('/')

/** [this] with [method] switched. */
internal fun ExtractionSettings.toggled(method: ExtractionMethod): ExtractionSettings = when (method) {
    ExtractionMethod.PDF_TEXT_LAYER -> copy(pdfTextLayer = !pdfTextLayer)
    ExtractionMethod.PDF_OCR -> copy(pdfOcr = !pdfOcr)
    ExtractionMethod.OFFICE_DOCUMENT -> copy(officeDocuments = !officeDocuments)
    ExtractionMethod.PLAIN_TEXT -> copy(plainText = !plainText)
    ExtractionMethod.GLM_OCR -> copy(imageOcr = !imageOcr)
}

/** [this] with [type]'s rule changed by [change]. */
internal fun ClassificationSettings.withRule(type: DocumentType, change: (TypeRule) -> TypeRule): ClassificationSettings =
    copy(rules = rules + (type to change(rule(type))))
