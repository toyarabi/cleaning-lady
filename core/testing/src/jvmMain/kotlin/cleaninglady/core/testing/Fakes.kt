package cleaninglady.core.testing

import cleaninglady.core.database.AppDatabase
import cleaninglady.core.filesystem.FileTrash
import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentClassification
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.ExtractionSettings
import cleaninglady.core.model.OllamaSettings
import cleaninglady.core.model.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.datetime.LocalDate
import java.nio.file.Files
import java.nio.file.Path

/** Stands in for the system Trash: deletes the file and remembers its path relative to the root. */
class DeletingTrash : FileTrash {
    val trashed: MutableList<String> = mutableListOf()
    override val isAvailable = true

    override fun moveToTrash(root: String, relPath: String) {
        Files.delete(Path.of(root).resolve(relPath))
        synchronized(trashed) { trashed += relPath }
    }
}

/** Settings kept in memory; a save is seen at once, as in the app. */
class InMemorySettings(classification: ClassificationSettings = ClassificationSettings()) : SettingsStore {
    override val ollama = MutableStateFlow(OllamaSettings())
    override val extraction = MutableStateFlow(ExtractionSettings())
    override val classification = MutableStateFlow(classification)
    override fun saveOllama(settings: OllamaSettings) { ollama.value = settings }
    override fun saveExtraction(settings: ExtractionSettings) { extraction.value = settings }
    override fun saveClassification(settings: ClassificationSettings) { classification.value = settings }
}

/** Stores the model's answer for the file holding [text], and the user's confirmation when [confirmed]. */
fun AppDatabase.classify(text: String, type: DocumentType, date: LocalDate?, confirmed: Boolean = true) {
    classifications.saveResult(
        DocumentClassification(
            fileHash = hashOfText(text), type = type, confidence = 0.9, reason = "", date = date, dates = emptyList(), model = "m",
            sourceMethod = ExtractionMethod.PLAIN_TEXT, trimmed = false, overflow = false, classifiedAt = 1,
        ),
    )
    if (confirmed) classifications.confirm(hashOfText(text))
}
