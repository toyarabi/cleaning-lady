package cleaninglady.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractionSettings
import cleaninglady.core.model.OllamaSettings
import cleaninglady.core.model.SettingsStore
import cleaninglady.core.model.defaultDescription
import cleaninglady.core.ollama.OllamaAccessDeniedException
import cleaninglady.core.ollama.OllamaClient
import cleaninglady.core.ollama.OllamaUnavailableException
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val log = KotlinLogging.logger {}

/**
 * The Settings screen's draft of the [SettingsStore]'s values. Nothing applies until Save; "Test
 * connection" and the model list talk to the draft's URL, with the draft's API key, through a
 * client from [ollamaAt].
 *
 * The saved API key belongs to the saved URL: moving the URL away from it clears the key field,
 * so the key is never sent to another server; moving back brings it back.
 */
class SettingsViewModel(
    private val store: SettingsStore,
    /** An Ollama client for the given URL and API key (null: none). */
    private val ollamaAt: (url: String, apiKey: String?) -> OllamaClient,
    /** A classified document of each type in the selected folder, for the Classification tab's examples. */
    private val exampleDocuments: suspend () -> Map<DocumentType, ExampleDocument>,
    /** What "~" in a path stands for. */
    private val homeDir: String = "",
    /** How long "Saved" shows. */
    private val savedNoticeMillis: Long = 1_800,
    /** Where saving runs: the Keychain's `security` and the preferences flush block. */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val _state = MutableStateFlow(initialState(SettingsTab.OLLAMA))
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    private val _effects = Channel<SettingsEffect>(Channel.BUFFERED)
    val effects: Flow<SettingsEffect> = _effects.receiveAsFlow()

    /** The connection test or model list lookup for the draft's URL; replaced when the URL changes. */
    private var lookup: Job? = null
    private var savedNotice: Job? = null

    fun onAction(action: SettingsAction) {
        when (action) {
            is SettingsAction.Open -> open(action.tab)
            is SettingsAction.SelectTab -> _state.update { it.copy(tab = action.tab) }
            is SettingsAction.UrlChanged -> {
                lookup?.cancel()
                savedNotice?.cancel()
                // The models and the test result belonged to the previous address.
                _state.update {
                    val apiKey = when {
                        sameUrl(action.url, it.saved.url) -> it.saved.apiKey
                        // Leaving the saved server: its key stays behind.
                        sameUrl(it.draft.url, it.saved.url) -> ""
                        // A key typed for a new address stays while the address is fixed.
                        else -> it.draft.apiKey
                    }
                    it.copy(
                        draft = it.draft.copy(url = action.url, apiKey = apiKey),
                        installedModels = emptyList(),
                        connection = ConnectionStatus.NotTested,
                        justSaved = false,
                        saveError = null,
                    )
                }
            }
            is SettingsAction.ApiKeyChanged -> {
                lookup?.cancel()
                savedNotice?.cancel()
                _state.update {
                    it.copy(
                        draft = it.draft.copy(apiKey = action.key),
                        connection = ConnectionStatus.NotTested,
                        justSaved = false,
                        saveError = null,
                    )
                }
            }
            SettingsAction.TestConnection -> testConnection()
            is SettingsAction.OcrModelChanged -> {
                savedNotice?.cancel()
                _state.update { it.copy(draft = it.draft.copy(ocrModel = action.model), justSaved = false, saveError = null) }
            }
            is SettingsAction.ClassificationModelChanged -> {
                savedNotice?.cancel()
                _state.update { it.copy(draft = it.draft.copy(classificationModel = action.model), justSaved = false, saveError = null) }
            }
            is SettingsAction.ExtractorToggled -> {
                if (_state.value.isBlocked(action.method)) return
                editExtraction { it.copy(extractionDraft = it.extractionDraft.toggled(action.method)) }
            }
            is SettingsAction.ImageQualityChanged -> editExtraction { it.copy(extractionDraft = it.extractionDraft.copy(imageQuality = action.quality)) }
            is SettingsAction.DestinationChanged -> editClassification { it.copy(destination = action.path) }
            SettingsAction.ChooseDestination -> _effects.trySend(SettingsEffect.PickDestination)
            is SettingsAction.DestinationPicked -> {
                log.info { "Settings: destination folder picked: ${action.path}" }
                editClassification { it.copy(destination = action.path) }
            }
            is SettingsAction.SortModeChanged -> editClassification { it.copy(mode = action.mode) }
            is SettingsAction.TypeExpandToggled -> _state.update {
                val open = it.expandedTypes
                it.copy(expandedTypes = if (action.type in open) open - action.type else open + action.type)
            }
            is SettingsAction.TypeSortToggled -> editClassification { c -> c.withRule(action.type) { it.copy(sort = !it.sort) } }
            is SettingsAction.DescriptionChanged -> editClassification { c -> c.withRule(action.type) { it.copy(description = action.text) } }
            is SettingsAction.DescriptionReset -> editClassification { c ->
                c.withRule(action.type) { it.copy(description = action.type.defaultDescription) }
            }
            is SettingsAction.FolderChanged -> editClassification { c -> c.withRule(action.type) { it.copy(folder = action.template) } }
            SettingsAction.Save -> save()
            SettingsAction.DiscardChanges -> {
                log.info { "Settings: changes discarded" }
                val urlChanged = _state.value.draft.url != _state.value.saved.url
                _state.update {
                    it.copy(
                        draft = it.saved,
                        extractionDraft = it.savedExtraction,
                        classificationDraft = it.savedClassification,
                        connection = ConnectionStatus.NotTested,
                        saveError = null,
                    )
                }
                if (urlChanged) loadModels()
            }
        }
    }

    private fun editExtraction(edit: (SettingsState) -> SettingsState) {
        savedNotice?.cancel()
        _state.update { edit(it).copy(justSaved = false, saveError = null) }
    }

    private fun editClassification(edit: (ClassificationSettings) -> ClassificationSettings) {
        savedNotice?.cancel()
        _state.update { it.copy(classificationDraft = edit(it.classificationDraft), justSaved = false, saveError = null) }
    }

    private fun initialState(tab: SettingsTab) = SettingsState(
        tab = tab,
        saved = store.ollama.value,
        savedExtraction = store.extraction.value,
        savedClassification = store.classification.value,
        homeDir = homeDir,
    )

    /**
     * Starts from the saved settings, and quietly lists the models installed there and the
     * selected folder's documents for the examples.
     */
    private fun open(tab: SettingsTab?) {
        lookup?.cancel()
        savedNotice?.cancel()
        _state.value = initialState(tab ?: _state.value.tab).copy(expandedTypes = _state.value.expandedTypes)
        loadModels()
        viewModelScope.launch {
            val examples = try {
                exampleDocuments()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn(e) { "Settings: couldn't read documents for the examples" }
                return@launch
            }
            _state.update { it.copy(exampleDocuments = examples) }
        }
    }

    /** A client for the draft's URL and API key. */
    private fun draftClient(): OllamaClient {
        val draft = _state.value.draft
        return ollamaAt(draft.url.trim(), draft.apiKey.trim().ifEmpty { null })
    }

    private fun loadModels() {
        val url = _state.value.draft.url
        if (ollamaUrlError(url) != null || _state.value.apiKeyError != null) return
        lookup?.cancel()
        val client = draftClient()
        lookup = viewModelScope.launch {
            val models = try {
                client.models()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The dropdown keeps just the current model; Test connection says what's wrong.
                log.info { "Settings: no model list from $url: ${e.message}" }
                return@launch
            }
            _state.update { if (it.draft.url == url) it.copy(installedModels = models) else it }
        }
    }

    private fun testConnection() {
        val url = _state.value.draft.url
        if (ollamaUrlError(url) != null || _state.value.apiKeyError != null) return
        val withKey = _state.value.draft.apiKey.isNotBlank()
        lookup?.cancel()
        _state.update { it.copy(connection = ConnectionStatus.Testing) }
        val client = draftClient()
        lookup = viewModelScope.launch {
            val status = try {
                val version = client.version()
                val models = client.models()
                _state.update { it.copy(installedModels = models) }
                log.info { "Settings: connected to Ollama $version at $url, ${models.size} models" }
                ConnectionStatus.Connected(version)
            } catch (e: CancellationException) {
                throw e
            } catch (e: OllamaAccessDeniedException) {
                log.info { "Settings: $url refused access (HTTP ${e.status}), ${if (withKey) "with" else "without"} an API key" }
                ConnectionStatus.Failed(if (withKey) "The server refused this API key" else "The server asks for an API key")
            } catch (e: OllamaUnavailableException) {
                log.info { "Settings: can't reach $url: ${e.cause?.message ?: e.message}" }
                ConnectionStatus.Failed("Can't reach server at this address")
            } catch (e: Exception) {
                log.info(e) { "Settings: $url answered, but not like Ollama" }
                ConnectionStatus.Failed("Something answered, but not Ollama")
            }
            _state.update { it.copy(connection = status) }
        }
    }

    /** Saves the drafts off the UI thread (bug: up to 10 s of Keychain on Main); [SettingsEffect.SaveFinished] says when. */
    private fun save() {
        val current = _state.value
        if (!current.canSave) return
        val settings = current.draft.copy(url = current.draft.url.trim(), apiKey = current.draft.apiKey.trim())
        val extraction = current.extractionDraft
        val classification = current.classificationDraft.copy(destination = current.classificationDraft.destination.trim())
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    if (settings != current.saved) store.saveOllama(settings)
                    if (extraction != current.savedExtraction) store.saveExtraction(extraction)
                    if (classification != current.savedClassification) store.saveClassification(classification)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.error(e) { "Settings: could not save" }
                val message = if (e.message != null) "Couldn't save: ${e.message}" else "Couldn't save the settings"
                _state.update { it.copy(saving = false, saveError = message) }
                _effects.send(SettingsEffect.SaveFinished(ok = false))
                return@launch
            }
            saved(current, settings, extraction, classification)
            _effects.send(SettingsEffect.SaveFinished(ok = true))
        }
    }

    private fun saved(current: SettingsState, settings: OllamaSettings, extraction: ExtractionSettings, classification: ClassificationSettings) {
        log.info { "Settings saved: $settings; $extraction" }
        if (classification != current.savedClassification) {
            val edited = DocumentType.entries.filter { classification.rule(it).description != it.defaultDescription }
            log.info {
                "Settings saved: sorting to '${classification.destination}', ${classification.mode}, " +
                    "folders ${classification.rules.map { (t, r) -> "$t=${if (r.sort) r.folder else "off"}" }}, edited descriptions $edited"
            }
        }
        _state.update {
            // A draft edited while saving stays as the user left it.
            it.copy(
                saved = settings,
                draft = if (it.draft == current.draft) settings else it.draft,
                savedExtraction = extraction,
                extractionDraft = if (it.extractionDraft == current.extractionDraft) extraction else it.extractionDraft,
                savedClassification = classification,
                classificationDraft = if (it.classificationDraft == current.classificationDraft) classification else it.classificationDraft,
                justSaved = true,
                saving = false,
                saveError = null,
            )
        }
        savedNotice?.cancel()
        savedNotice = viewModelScope.launch {
            delay(savedNoticeMillis)
            _state.update { it.copy(justSaved = false) }
        }
    }
}
