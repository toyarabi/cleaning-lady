package cleaninglady.feature.settings

import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionSettings
import cleaninglady.core.model.OcrImageQuality
import cleaninglady.core.model.OllamaSettings
import cleaninglady.core.model.SettingsStore
import cleaninglady.core.model.SortMode
import cleaninglady.core.model.defaultDescription
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.ollama.OllamaAccessDeniedException
import cleaninglady.core.ollama.OllamaClient
import cleaninglady.core.ollama.OllamaException
import cleaninglady.core.ollama.OllamaUnavailableException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private class FakeStore(initial: OllamaSettings = OllamaSettings(), extractionAtStart: ExtractionSettings = ExtractionSettings()) : SettingsStore {
        override val ollama = MutableStateFlow(initial)
        override val extraction = MutableStateFlow(extractionAtStart)
        override val classification = MutableStateFlow(ClassificationSettings())
        var saves = 0
        var extractionSaves = 0
        var classificationSaves = 0
        var fail = false

        override fun saveOllama(settings: OllamaSettings) {
            if (fail) throw IllegalStateException("preferences unavailable")
            saves++
            ollama.value = settings
        }

        override fun saveExtraction(settings: ExtractionSettings) {
            if (fail) throw IllegalStateException("preferences unavailable")
            extractionSaves++
            extraction.value = settings
        }

        override fun saveClassification(settings: ClassificationSettings) {
            if (fail) throw IllegalStateException("preferences unavailable")
            classificationSaves++
            classification.value = settings
        }
    }

    /** One Ollama per URL; a URL without an entry has nothing listening. */
    private class FakeServers(val servers: Map<String, FakeServer>) {
        val asked = mutableListOf<String>()
        val keys = mutableListOf<String?>()

        fun client(url: String, apiKey: String?): OllamaClient {
            asked += url
            keys += apiKey
            val server = servers[url] ?: return FakeServer(unavailable = true, url = url)
            return if (server.requiredKey != null && server.requiredKey != apiKey) FakeServer(deniedWith = if (apiKey == null) 401 else 403, url = url) else server
        }
    }

    private class FakeServer(
        val models: List<String> = emptyList(),
        val version: String = "0.33.3",
        val unavailable: Boolean = false,
        val notOllama: Boolean = false,
        val url: String = "",
        /** Answers only requests with this API key. */
        val requiredKey: String? = null,
        val deniedWith: Int? = null,
        /** When set, [version] waits for it. */
        val gate: CompletableDeferred<Unit>? = null,
    ) : OllamaClient {
        override val baseUrl: String get() = url

        override suspend fun models(): List<String> {
            if (unavailable) throw OllamaUnavailableException(url)
            deniedWith?.let { throw OllamaAccessDeniedException(url, it) }
            return models
        }

        override suspend fun version(): String {
            gate?.await()
            if (unavailable) throw OllamaUnavailableException(url)
            deniedWith?.let { throw OllamaAccessDeniedException(url, it) }
            if (notOllama) throw OllamaException("Ollama answered HTTP 404")
            return version
        }

        override fun chat(model: String, prompt: String, images: List<ByteArray>, maxTokens: Int?, contextTokens: Int?): Flow<String> = emptyFlow()

        override suspend fun chatJson(model: String, system: String, prompt: String, schema: String, maxTokens: Int, contextTokens: Int, topLogprobs: Int) =
            error("Settings never classifies")
    }

    private val local = "http://localhost:11434"
    private val remote = "http://192.0.2.10:11434"

    private fun viewModel(store: SettingsStore, servers: FakeServers) = SettingsViewModel(store, servers::client, exampleDocuments = { emptyMap() }, ioDispatcher = dispatcher)

    private val SettingsViewModel.now: SettingsState get() = state.value

    @Test
    fun opensWithTheSavedSettingsAndListsTheInstalledGlmOcrModels() = runTest(dispatcher) {
        val store = FakeStore(OllamaSettings(local, "glm-ocr", OllamaSettings.DEFAULT_CLASSIFICATION_MODEL))
        val vm = viewModel(store, FakeServers(mapOf(local to FakeServer(models = listOf("qwen3:8b", "glm-ocr:q8_0")))))

        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()

        assertEquals(OllamaSettings(local, "glm-ocr", OllamaSettings.DEFAULT_CLASSIFICATION_MODEL), vm.now.draft)
        assertFalse(vm.now.dirty)
        assertFalse(vm.now.canSave)
        assertEquals(listOf("glm-ocr", "glm-ocr:q8_0"), vm.now.ocrModels)
        // Opening doesn't claim a connection result.
        assertEquals(ConnectionStatus.NotTested, vm.now.connection)
    }

    @Test
    fun withoutOllamaTheModelListHasJustTheCurrentModel() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(), FakeServers(emptyMap()))

        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()

        assertEquals(listOf("glm-ocr"), vm.now.ocrModels)
        assertEquals(ConnectionStatus.NotTested, vm.now.connection)
    }

    @Test
    fun testingReportsTheVersionAndRefreshesTheModels() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val servers = FakeServers(mapOf(remote to FakeServer(models = listOf("glm-ocr:bf16"), version = "0.34.0", gate = gate)))
        val vm = viewModel(FakeStore(), servers)
        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()

        vm.onAction(SettingsAction.UrlChanged(" $remote "))
        vm.onAction(SettingsAction.TestConnection)
        runCurrent()
        assertEquals(ConnectionStatus.Testing, vm.now.connection)
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(ConnectionStatus.Connected("0.34.0"), vm.now.connection)
        assertEquals(listOf("glm-ocr", "glm-ocr:bf16"), vm.now.ocrModels)
        // The draft's URL was asked, trimmed; nothing was saved.
        assertEquals(remote, servers.asked.last())
        assertEquals(local, vm.now.saved.url)
    }

    @Test
    fun testingAnAddressWithNothingThereFails() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(), FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.TestConnection)
        advanceUntilIdle()

        assertEquals(ConnectionStatus.Failed("Can't reach server at this address"), vm.now.connection)
    }

    @Test
    fun testingSomethingThatIsNotOllamaSaysSo() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(), FakeServers(mapOf(local to FakeServer(notOllama = true))))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.TestConnection)
        advanceUntilIdle()

        assertEquals(ConnectionStatus.Failed("Something answered, but not Ollama"), vm.now.connection)
    }

    @Test
    fun editingTheUrlDropsTheResultOfATestStillRunning() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val vm = viewModel(FakeStore(), FakeServers(mapOf(local to FakeServer(models = listOf("glm-ocr:q8_0"), gate = gate))))
        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()
        vm.onAction(SettingsAction.TestConnection)
        runCurrent()

        vm.onAction(SettingsAction.UrlChanged("http://localhost:11435"))
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(ConnectionStatus.NotTested, vm.now.connection)
        // The models were those of the old address.
        assertEquals(listOf("glm-ocr"), vm.now.ocrModels)
    }

    @Test
    fun saveStoresTheTrimmedDraftAndShowsSavedForAMoment() = runTest(dispatcher) {
        val store = FakeStore()
        val vm = viewModel(store, FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.UrlChanged("  $remote/ "))
        assertTrue(vm.now.canSave)
        vm.onAction(SettingsAction.OcrModelChanged("glm-ocr:bf16"))
        vm.onAction(SettingsAction.Save)
        runCurrent()

        assertEquals(OllamaSettings("$remote/", "glm-ocr:bf16", OllamaSettings.DEFAULT_CLASSIFICATION_MODEL), store.ollama.value)
        assertEquals(store.ollama.value, vm.now.saved)
        assertEquals(store.ollama.value, vm.now.draft)
        assertFalse(vm.now.dirty)
        assertTrue(vm.now.justSaved)
        advanceTimeBy(2_000)
        assertFalse(vm.now.justSaved)

        // Nothing changed since: Save does nothing.
        vm.onAction(SettingsAction.Save)
        runCurrent()
        assertEquals(1, store.saves)
    }

    @Test
    fun anInvalidUrlCantBeSavedOrTested() = runTest(dispatcher) {
        val store = FakeStore()
        val servers = FakeServers(emptyMap())
        val vm = viewModel(store, servers)
        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()
        servers.asked.clear()

        for (url in listOf("", "localhost:11434", "ftp://localhost:11434", "http://", "http://local host:1", "http://localhost:99999")) {
            vm.onAction(SettingsAction.UrlChanged(url))
            assertNotNull(vm.now.urlError, url)
            assertFalse(vm.now.canSave, url)
            vm.onAction(SettingsAction.TestConnection)
            vm.onAction(SettingsAction.Save)
        }
        advanceUntilIdle()

        assertEquals(0, store.saves)
        assertEquals(emptyList(), servers.asked)
        assertEquals(ConnectionStatus.NotTested, vm.now.connection)
    }

    @Test
    fun validUrls() {
        for (url in listOf("http://localhost:11434", "https://ollama.example.com", "http://192.0.2.10:11434/", "http://[::1]:11434", " http://ollama-box:11434 ")) {
            assertNull(ollamaUrlError(url), url)
        }
    }

    @Test
    fun discardGoesBackToTheSavedSettings() = runTest(dispatcher) {
        val store = FakeStore(OllamaSettings(local, "glm-ocr", OllamaSettings.DEFAULT_CLASSIFICATION_MODEL))
        val vm = viewModel(store, FakeServers(mapOf(local to FakeServer(models = listOf("glm-ocr:q8_0")))))
        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()

        vm.onAction(SettingsAction.UrlChanged(remote))
        vm.onAction(SettingsAction.OcrModelChanged("glm-ocr:q8_0"))
        assertTrue(vm.now.dirty)
        vm.onAction(SettingsAction.DiscardChanges)
        advanceUntilIdle()

        assertEquals(store.ollama.value, vm.now.draft)
        assertFalse(vm.now.dirty)
        // The saved address's models are listed again.
        assertEquals(listOf("glm-ocr", "glm-ocr:q8_0"), vm.now.ocrModels)
        assertEquals(0, store.saves)
    }

    @Test
    fun reopeningDropsAnUnsavedDraft() = runTest(dispatcher) {
        val store = FakeStore()
        val vm = viewModel(store, FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())
        vm.onAction(SettingsAction.UrlChanged(remote))

        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()

        assertEquals(store.ollama.value, vm.now.draft)
    }

    @Test
    fun savingDoesNotBlockAndEditsMadeMeanwhileStay() = runTest(dispatcher) {
        // Bug: the Keychain's security (up to 10 s) and the preferences flush ran on the UI thread.
        val inner = FakeStore()
        val release = CountDownLatch(1)
        val slow = object : SettingsStore by inner {
            override fun saveOllama(settings: OllamaSettings) {
                release.await()
                inner.saveOllama(settings)
            }
        }
        val vm = SettingsViewModel(slow, FakeServers(emptyMap())::client, exampleDocuments = { emptyMap() }, ioDispatcher = Dispatchers.IO)
        vm.onAction(SettingsAction.Open())
        vm.onAction(SettingsAction.UrlChanged(remote))

        vm.onAction(SettingsAction.Save)
        runCurrent()
        assertTrue(vm.now.saving)
        assertFalse(vm.now.canSave)
        vm.onAction(SettingsAction.OcrModelChanged("glm-ocr:bf16"))
        release.countDown()

        assertEquals(SettingsEffect.SaveFinished(ok = true), vm.effects.first())
        runCurrent()
        assertFalse(vm.now.saving)
        assertEquals(remote, vm.now.saved.url)
        assertEquals("glm-ocr:bf16", vm.now.draft.ocrModel)
        assertTrue(vm.now.dirty)
    }

    @Test
    fun aFailedSaveKeepsTheDraftAndSaysSo() = runTest(dispatcher) {
        val store = FakeStore().apply { fail = true }
        val vm = viewModel(store, FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.UrlChanged(remote))
        vm.onAction(SettingsAction.Save)
        runCurrent()

        assertEquals("Couldn't save: preferences unavailable", vm.now.saveError)
        assertEquals(remote, vm.now.draft.url)
        assertTrue(vm.now.dirty)
        assertFalse(vm.now.justSaved)
        vm.onAction(SettingsAction.UrlChanged(local))
        assertNull(vm.now.saveError)
    }

    @Test
    fun extractionEditsAreSavedWithoutTouchingOllama() = runTest(dispatcher) {
        val store = FakeStore()
        val vm = viewModel(store, FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())
        vm.onAction(SettingsAction.SelectTab(SettingsTab.EXTRACTION))

        vm.onAction(SettingsAction.ExtractorToggled(ExtractionMethod.OFFICE_DOCUMENT))
        vm.onAction(SettingsAction.ImageQualityChanged(OcrImageQuality.FAST))
        assertTrue(vm.now.canSave)
        vm.onAction(SettingsAction.Save)
        runCurrent()

        assertEquals(ExtractionSettings(officeDocuments = false, imageQuality = OcrImageQuality.FAST), store.extraction.value)
        assertEquals(1, store.extractionSaves)
        assertEquals(0, store.saves)
        assertFalse(vm.now.dirty)
    }

    @Test
    fun pdfOcrCantBeTurnedOnWithoutTheTextLayer() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(), FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.ExtractorToggled(ExtractionMethod.PDF_TEXT_LAYER))
        assertTrue(vm.now.isBlocked(ExtractionMethod.PDF_OCR))
        assertFalse(vm.now.extractionDraft.isOn(ExtractionMethod.PDF_OCR))
        vm.onAction(SettingsAction.ExtractorToggled(ExtractionMethod.PDF_OCR))
        // Ignored: switching the text layer back on brings PDF OCR back as it was.
        assertTrue(vm.now.extractionDraft.pdfOcr)
        vm.onAction(SettingsAction.ExtractorToggled(ExtractionMethod.PDF_TEXT_LAYER))
        assertTrue(vm.now.extractionDraft.isOn(ExtractionMethod.PDF_OCR))
        assertFalse(vm.now.dirty)
    }

    @Test
    fun discardAlsoResetsTheExtractionTab() = runTest(dispatcher) {
        val saved = ExtractionSettings(imageOcr = false, imageQuality = OcrImageQuality.FAST)
        val vm = viewModel(FakeStore(extractionAtStart = saved), FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.ExtractorToggled(ExtractionMethod.GLM_OCR))
        vm.onAction(SettingsAction.ImageQualityChanged(OcrImageQuality.STANDARD))
        assertTrue(vm.now.dirty)
        vm.onAction(SettingsAction.DiscardChanges)

        assertEquals(saved, vm.now.extractionDraft)
        assertFalse(vm.now.dirty)
    }

    @Test
    fun classificationEditsAreSavedWithoutTouchingTheOtherTabs() = runTest(dispatcher) {
        val store = FakeStore()
        val vm = viewModel(store, FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.DestinationChanged(" ~/Sorted "))
        vm.onAction(SettingsAction.SortModeChanged(SortMode.COPY))
        vm.onAction(SettingsAction.TypeSortToggled(DocumentType("INSURANCE")))
        vm.onAction(SettingsAction.FolderChanged(DocumentType("MEDICAL"), "Zdrowie/{YYYY}"))
        assertTrue(vm.now.canSave)
        vm.onAction(SettingsAction.Save)
        runCurrent()

        val saved = store.classification.value
        assertEquals("~/Sorted", saved.destination)
        assertEquals(SortMode.COPY, saved.mode)
        assertFalse(saved.rule(DocumentType("INSURANCE")).sort)
        assertEquals("Zdrowie/{YYYY}", saved.rule(DocumentType("MEDICAL")).folder)
        assertEquals(1, store.classificationSaves)
        assertEquals(0, store.saves)
        assertEquals(0, store.extractionSaves)
        assertFalse(vm.now.dirty)
    }

    @Test
    fun aBadFolderBlocksSavingOnlyWhileItsTypeIsSorted() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(), FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.FolderChanged(DocumentType("OFFICIAL"), "Official/{YYYY-MM}/{institution}"))
        assertEquals("Unknown placeholder {institution}", vm.now.folderError(DocumentType("OFFICIAL")))
        assertFalse(vm.now.canSave)

        vm.onAction(SettingsAction.TypeSortToggled(DocumentType("OFFICIAL")))
        assertNull(vm.now.folderError(DocumentType("OFFICIAL")))
        assertTrue(vm.now.canSave)
    }

    @Test
    fun anEditedDescriptionCanBeResetAndDiscardDropsClassificationEdits() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(), FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.DescriptionChanged(DocumentType("INVOICE"), "only VAT invoices"))
        assertTrue(vm.now.descriptionEdited(DocumentType("INVOICE")))
        vm.onAction(SettingsAction.DescriptionReset(DocumentType("INVOICE")))
        assertEquals(DocumentType("INVOICE").defaultDescription, vm.now.rule(DocumentType("INVOICE")).description)
        assertFalse(vm.now.dirty)

        vm.onAction(SettingsAction.DestinationChanged("/tmp/sorted"))
        vm.onAction(SettingsAction.DiscardChanges)
        assertEquals(ClassificationSettings(), vm.now.classificationDraft)
    }

    @Test
    fun examplesUseTheFoldersDocumentsAndSamplesForTheRest() = runTest(dispatcher) {
        val real = ExampleDocument("badanie krwi.pdf", LocalDate(2026, 3, 4), FileHash("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"))
        val vm = SettingsViewModel(FakeStore(), FakeServers(emptyMap())::client, exampleDocuments = { mapOf(DocumentType("MEDICAL") to real) })
        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()

        assertEquals("badanie krwi.pdf → Medical/2026-03/badanie krwi__01234567.pdf", vm.now.example(DocumentType("MEDICAL")))
        assertFalse(vm.now.exampleIsSample(DocumentType("MEDICAL")))
        assertTrue(vm.now.exampleIsSample(DocumentType.UNCLASSIFIED))
        assertEquals("notatka.txt → Unclassified/notatka__a1b2c3d4.txt", vm.now.example(DocumentType.UNCLASSIFIED))
        // No destination yet: no example under the field.
        assertNull(vm.now.destinationExample)
        vm.onAction(SettingsAction.DestinationChanged("~/Sorted/"))
        assertEquals("~/Sorted/Medical/2026-03/badanie krwi__01234567.pdf", vm.now.destinationExample)
    }

    @Test
    fun aLongPathGetsAWarning() = runTest(dispatcher) {
        val vm = SettingsViewModel(FakeStore(), FakeServers(emptyMap())::client, exampleDocuments = { emptyMap() }, homeDir = "C:\\Users\\anna")
        vm.onAction(SettingsAction.Open())
        assertNull(vm.now.longPathWarning(DocumentType("MEDICAL")))

        vm.onAction(SettingsAction.FolderChanged(DocumentType("MEDICAL"), "Medical/{YYYY-MM}/" + "x".repeat(200)))
        assertNotNull(vm.now.longPathWarning(DocumentType("MEDICAL")))
    }

    @Test
    fun chooseAsksTheAppForAFolder() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(), FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.ChooseDestination)
        assertEquals(SettingsEffect.PickDestination, vm.effects.first())
        vm.onAction(SettingsAction.DestinationPicked("/Users/anna/Sorted"))
        assertEquals("/Users/anna/Sorted", vm.now.classificationDraft.destination)
    }

    @Test
    fun anEmptyDescriptionBlocksSavingEvenWhenTheTypeIsNotSorted() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(), FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())

        vm.onAction(SettingsAction.DescriptionChanged(DocumentType("MEDICAL"), "  \n "))
        assertEquals("Describe this type for the model", vm.now.descriptionError(DocumentType("MEDICAL")))
        assertEquals(1, vm.now.errorCount(DocumentType("MEDICAL")))
        assertFalse(vm.now.canSave)

        vm.onAction(SettingsAction.TypeSortToggled(DocumentType("MEDICAL")))
        assertFalse(vm.now.canSave)

        vm.onAction(SettingsAction.DescriptionReset(DocumentType("MEDICAL")))
        assertNull(vm.now.descriptionError(DocumentType("MEDICAL")))
        assertTrue(vm.now.canSave)
    }

    // --- API key ---

    @Test
    fun anApiKeyIsTestedAndSavedTrimmed() = runTest(dispatcher) {
        val store = FakeStore()
        val servers = FakeServers(mapOf(remote to FakeServer(version = "0.34.0", requiredKey = "sk-1")))
        val vm = viewModel(store, servers)
        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()

        vm.onAction(SettingsAction.UrlChanged(remote))
        vm.onAction(SettingsAction.ApiKeyChanged(" sk-1 "))
        vm.onAction(SettingsAction.TestConnection)
        advanceUntilIdle()

        assertEquals(ConnectionStatus.Connected("0.34.0"), vm.now.connection)
        assertEquals("sk-1", servers.keys.last())
        vm.onAction(SettingsAction.Save)
        runCurrent()
        assertEquals(OllamaSettings(remote, "glm-ocr", OllamaSettings.DEFAULT_CLASSIFICATION_MODEL, apiKey = "sk-1"), store.ollama.value)
    }

    @Test
    fun aMissingOrRefusedKeyIsSaidSo() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(), FakeServers(mapOf(remote to FakeServer(requiredKey = "sk-1"))))
        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()
        vm.onAction(SettingsAction.UrlChanged(remote))

        vm.onAction(SettingsAction.TestConnection)
        advanceUntilIdle()
        assertEquals(ConnectionStatus.Failed("The server asks for an API key"), vm.now.connection)

        vm.onAction(SettingsAction.ApiKeyChanged("wrong"))
        // A new key: the old result no longer applies.
        assertEquals(ConnectionStatus.NotTested, vm.now.connection)
        vm.onAction(SettingsAction.TestConnection)
        advanceUntilIdle()
        assertEquals(ConnectionStatus.Failed("The server refused this API key"), vm.now.connection)
    }

    @Test
    fun aKeyAHeaderCantCarryCantBeSaved() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(), FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()

        vm.onAction(SettingsAction.ApiKeyChanged("two words"))

        assertNotNull(vm.now.apiKeyError)
        assertFalse(vm.now.canSave)
        vm.onAction(SettingsAction.ApiKeyChanged("abc-DEF_1.2~3+4/5=="))
        assertNull(vm.now.apiKeyError)
        assertTrue(vm.now.canSave)
    }

    @Test
    fun theSavedKeyStaysWithItsUrl() = runTest(dispatcher) {
        val vm = viewModel(FakeStore(OllamaSettings(remote, "glm-ocr", OllamaSettings.DEFAULT_CLASSIFICATION_MODEL, apiKey = "sk-1")), FakeServers(emptyMap()))
        vm.onAction(SettingsAction.Open())
        advanceUntilIdle()
        assertEquals("sk-1", vm.now.draft.apiKey)

        // Another server doesn't get it.
        vm.onAction(SettingsAction.UrlChanged(local))
        assertEquals("", vm.now.draft.apiKey)
        // Back to its own (a trailing slash is the same server): it's back.
        vm.onAction(SettingsAction.UrlChanged("$remote/"))
        assertEquals("sk-1", vm.now.draft.apiKey)

        // A key typed for a new address stays while the address is being fixed.
        vm.onAction(SettingsAction.UrlChanged("http://other:1"))
        vm.onAction(SettingsAction.ApiKeyChanged("sk-2"))
        vm.onAction(SettingsAction.UrlChanged("http://other:11"))
        assertEquals("sk-2", vm.now.draft.apiKey)
    }

    @Test
    fun settingsNeverPrintTheKey() {
        val text = OllamaSettings(remote, "glm-ocr", OllamaSettings.DEFAULT_CLASSIFICATION_MODEL, apiKey = "sk-secret").toString()

        assertFalse("sk-secret" in text)
        assertTrue("apiKey=set" in text)
    }
}
